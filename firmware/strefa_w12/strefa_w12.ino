/*
 * strefa_w12.ino – W1 (szafa) i W2 (łóżko), węzły stref
 *
 * Płytka: ESP32 (ESP32 Dev Module), rdzeń Arduino esp32 3.x.
 * Zastępczo działa też na ESP32-C3 Super Mini (ESP32C3 Dev Module, USB CDC On Boot: Enabled),
 * piny taśmy dobierają się same w ustawienia.h.
 * Ten sam program na obu płytkach – przed wgraniem ustaw STREFA w ustawienia.h.
 *
 * Co robi:
 *  - łączy się z domowym Wi-Fi (OTA + ten sam kanał co W0), ESP-NOW działa równolegle,
 *  - zgłasza się do W0 (HELLO broadcast), zapamiętuje jego MAC,
 *  - wykonuje SET od W0 (płynne przejście liczone lokalnie) i odsyła ACK ze stanem,
 *  - co 10 s wysyła STATE (heartbeat); gdy W0 nie odbiera, zgłasza się od nowa,
 *  - przy utracie Wi-Fi albo W0 trzyma ostatni stan; po zaniku prądu wraca ostatni stan.
 *
 * Biblioteka: Swiatlo (firmware/libraries).
 * Monitor portu 115200, „Nowa linia”. Komendy: status, mac, help.
 */

#include <Arduino.h>
#include <WiFi.h>
#include <ArduinoOTA.h>
#include <Preferences.h>
#include <Swiatlo.h>

#include "ustawienia.h"

// ESP32-C3 Super Mini: domyślnie mniejsza moc nadawania (przy pełnej często nie łączy się z Wi-Fi).
// Można nadpisać w ustawienia.h (MOC_NADAWANIA).
#if defined(CONFIG_IDF_TARGET_ESP32C3) && !defined(MOC_NADAWANIA)
#define MOC_NADAWANIA WIFI_POWER_8_5dBm
#endif

#if STREFA != 1 && STREFA != 2
#error "STREFA w ustawienia.h musi być 1 (szafa) albo 2 (łóżko)"
#endif

static const char *FW_VERSION = "1.0.1";
static const uint8_t PINS[5] = PINY_TASMY;
static const uint32_t HEARTBEAT_MS = 10000;
static const uint32_t HELLO_EVERY_MS = 2000;
static const uint32_t SAVE_DELAY_MS = 5000;

#if STREFA == 1
#define NODE_TAG "[W1]"
#define HOSTNAME "swiatlo-szafa"
#else
#define NODE_TAG "[W2]"
#define HOSTNAME "swiatlo-lozko"
#endif
#define LOG(fmt, ...) Serial.printf(NODE_TAG " " fmt "\n", ##__VA_ARGS__)

static swiatlo::ZoneOutput out;
static Preferences prefs;
static uint8_t w0Mac[6];
static bool w0Known = false;     // znamy MAC W0 (z pamięci albo z HELLO_ACK)
static bool registered = false;  // W0 potwierdził HELLO od czasu startu / utraty łączności
static uint16_t lastSeq = 0;
static bool haveSeq = false;
static uint8_t hbFails = 0;
static int8_t lastRssi = 0;
static uint32_t lastFromW0 = 0;
static uint32_t saveAt = 0;
static const bool useWifi = sizeof(WIFI_SSID) > 1;
static const uint32_t WIFI_RETRY_MS = 30000;   // bez Wi-Fi: nowa próba połączenia co 30 s
static uint8_t apChannel = 0;    // kanał sieci Wi-Fi (= kanał W0), 0 = nieznany
static uint32_t wifiTryUntil = 0;  // trwa łączenie z Wi-Fi do tej chwili (0 = nie)
static uint32_t wifiNextTry = 0;   // następna próba połączenia (0 = brak)

// ---------------------------------------------------------------- radio
static void sendHello() {
  MsgHello m = {};
  protoHeader(m.h, MSG_HELLO, STREFA, 0);
  m.node_type = NODE_ZONE;
  m.channel = radio::channel();
  strncpy(m.fw, FW_VERSION, sizeof(m.fw) - 1);
  radio::send(radio::BROADCAST, &m, sizeof(m));
}

static void sendState(uint8_t type, uint16_t seq) {
  if (!w0Known) return;
  MsgState m;
  protoHeader(m.h, type, STREFA, seq);
  m.s = out.target();
  m.rssi = lastRssi;
  if (type == MSG_STATE) {
    if (radio::sendWait(w0Mac, &m, sizeof(m), 50)) {
      hbFails = 0;
    } else if (++hbFails >= 3) {
      LOG("W0 nie odbiera – zgłaszam się od nowa");
      registered = false;
      hbFails = 0;
    }
  } else {
    radio::send(w0Mac, &m, sizeof(m));
  }
}

static void setW0(const uint8_t mac[6]) {
  if (w0Known && memcmp(w0Mac, mac, 6) == 0) return;
  if (w0Known) radio::removePeer(w0Mac);
  memcpy(w0Mac, mac, 6);
  w0Known = true;
  radio::addPeer(w0Mac);
  prefs.putBytes("w0mac", w0Mac, 6);
  LOG("W0 = %s", radio::macToString(w0Mac).c_str());
}

static void handleRadio(const radio::Packet &p) {
  if (!protoValid(p.data, p.len)) return;
  const MsgHeader &h = *(const MsgHeader *)p.data;
  if (h.type == MSG_HELLO_ACK) {
    setW0(p.mac);
    if (!registered) LOG("zarejestrowany w W0 (kanał %u)", ((const MsgHelloAck *)p.data)->channel);
    registered = true;
    lastFromW0 = millis();
    return;
  }
  if (h.type != MSG_SET || h.zone != STREFA) return;
  // SET przyjmujemy tylko od W0 (albo od pierwszego nadawcy, gdy W0 jeszcze nieznany)
  if (w0Known && memcmp(p.mac, w0Mac, 6) != 0) return;
  if (!w0Known) setW0(p.mac);
  lastRssi = p.rssi;
  lastFromW0 = millis();
  registered = true;
  const MsgSet &m = *(const MsgSet *)p.data;
  // ten sam seq i stan = ponowienie od W0 (zgubiony ACK), tylko potwierdź
  if (!(haveSeq && h.seq == lastSeq && swiatlo::sameState(m.s, out.target()))) {
    out.set(m.s, m.fade_ms);
    lastSeq = h.seq;
    haveSeq = true;
    const ZoneState &s = out.target();
    LOG("SET seq %u: on=%u bri=%u rgb=%u,%u,%u white=%u cct=%u fade=%u", h.seq, s.on, s.bri, s.r, s.g, s.b,
        s.white, s.cct, m.fade_ms);
    saveAt = millis() + SAVE_DELAY_MS;
    if (!saveAt) saveAt = 1;
  }
  sendState(MSG_ACK, h.seq);
}

// ---------------------------------------------------------------- Wi-Fi
static void onWifiUp() {
  static bool otaStarted = false;
  LOG("Wi-Fi: IP %s, kanał %u, sygnał %d dBm", WiFi.localIP().toString().c_str(), radio::channel(), WiFi.RSSI());
  registered = false;   // kanał mógł się zmienić – zgłoś się do W0 od razu
  if (otaStarted) return;
  ArduinoOTA.setHostname(HOSTNAME);
  ArduinoOTA.setPassword(OTA_PASS);
  ArduinoOTA.onStart([]() { LOG("OTA: start"); });
  ArduinoOTA.onError([](ota_error_t e) { LOG("OTA: błąd %u", e); });
  ArduinoOTA.begin();
  otaStarted = true;
}

// Bez połączenia Wi-Fi rdzeń sam ponawia łączenie i skacze po kanałach, a wtedy ESP-NOW
// tylko czasem trafia na kanał W0 (komendy dochodzą, ale W0 widzi strefę jako offline).
// Dlatego po nieudanej próbie: wyłącz samoczynne ponawianie, znajdź kanał sieci i trzymaj się go.
static void wifiHoldChannel() {
  WiFi.setAutoReconnect(false);
  WiFi.disconnect();
  int n = WiFi.scanNetworks();
  for (int i = 0; i < n; i++) {
    if (WiFi.SSID(i) == WIFI_SSID) {
      apChannel = WiFi.channel(i);
      break;
    }
  }
  WiFi.scanDelete();
  if (apChannel) {
    radio::setChannel(apChannel);
    LOG("brak Wi-Fi – ESP-NOW trzyma kanał %u sieci \"%s\", nowa próba za %lu s", apChannel, WIFI_SSID,
        (unsigned long)(WIFI_RETRY_MS / 1000));
  } else {
    LOG("brak Wi-Fi – nie widzę sieci \"%s\", nowa próba za %lu s", WIFI_SSID, (unsigned long)(WIFI_RETRY_MS / 1000));
  }
  registered = false;   // zgłoś się do W0 na tym kanale
  wifiTryUntil = 0;
  wifiNextTry = millis() + WIFI_RETRY_MS;
  if (!wifiNextTry) wifiNextTry = 1;
}

static void wifiLoop(bool up, bool wasUp) {
  uint32_t now = millis();
  if (up) {
    if (!wasUp) WiFi.setAutoReconnect(true);
    wifiTryUntil = wifiNextTry = 0;
    return;
  }
  if (wasUp) {   // właśnie utracone – daj rdzeniowi 15 s na samodzielny powrót
    wifiTryUntil = now + 15000;
    if (!wifiTryUntil) wifiTryUntil = 1;
    return;
  }
  if (wifiTryUntil && (int32_t)(now - wifiTryUntil) >= 0) {
    wifiHoldChannel();
  } else if (!wifiTryUntil && wifiNextTry && (int32_t)(now - wifiNextTry) >= 0) {
    wifiNextTry = 0;
    WiFi.begin(WIFI_SSID, WIFI_PASS, apChannel);
    wifiTryUntil = now + 10000;
    if (!wifiTryUntil) wifiTryUntil = 1;
  }
}

static void setupWifi() {
  if (useWifi) WiFi.setHostname(HOSTNAME);
  WiFi.mode(WIFI_STA);
  WiFi.setSleep(false);   // ciągły odbiór ESP-NOW
#ifdef MOC_NADAWANIA
  WiFi.setTxPower(MOC_NADAWANIA);   // ESP32-C3 Super Mini: mniejsza moc = pewne łączenie
#endif
  if (!useWifi) {
    radio::setChannel(KANAL_BEZ_WIFI);
    LOG("bez Wi-Fi, ESP-NOW na kanale %d", KANAL_BEZ_WIFI);
    return;
  }
  WiFi.setAutoReconnect(true);
  WiFi.begin(WIFI_SSID, WIFI_PASS);
#ifdef MOC_NADAWANIA
  WiFi.setTxPower(MOC_NADAWANIA);   // jeszcze raz po begin(), na wypadek gdyby rdzeń ją przywrócił
#endif
  LOG("łączę z \"%s\"…", WIFI_SSID);
  uint32_t t0 = millis();
  while (WiFi.status() != WL_CONNECTED && millis() - t0 < 15000) {
    out.update();
    delay(5);
  }
  if (WiFi.status() != WL_CONNECTED) wifiHoldChannel();   // strefa trzyma stan, próbuje dalej co 30 s
}

// ---------------------------------------------------------------- Serial
static void handleSerial() {
  static String line;
  while (Serial.available()) {
    char ch = Serial.read();
    if (ch == '\r') continue;
    if (ch != '\n') {
      if (line.length() < 64) line += ch;
      continue;
    }
    line.trim();
    line.toLowerCase();
    if (line == "status") {
      const ZoneState &s = out.target();
      const uint32_t *d = out.duty();
      LOG("strefa %s, fw %s, Wi-Fi %s, kanał %u", ZONE_KEYS[STREFA], FW_VERSION,
          WiFi.status() == WL_CONNECTED ? "OK" : "brak", radio::channel());
      LOG("W0 %s, %s, ostatnio %lu s temu", w0Known ? radio::macToString(w0Mac).c_str() : "nieznany",
          registered ? "zarejestrowany" : "szukam", lastFromW0 ? (unsigned long)((millis() - lastFromW0) / 1000) : 0UL);
      LOG("stan: on=%u bri=%u rgb=%u,%u,%u white=%u cct=%u", s.on, s.bri, s.r, s.g, s.b, s.white, s.cct);
      LOG("PWM: R=%lu G=%lu B=%lu WW=%lu CW=%lu", (unsigned long)d[0], (unsigned long)d[1], (unsigned long)d[2],
          (unsigned long)d[3], (unsigned long)d[4]);
    } else if (line == "mac") {
      LOG("mój MAC: %s", WiFi.macAddress().c_str());
    } else if (line.length()) {
      Serial.println("Komendy: status, mac");
    }
    line = "";
  }
}

// ---------------------------------------------------------------- start
void setup() {
  Serial.begin(115200);
  delay(200);
  LOG("=== strefa %s fw %s ===", ZONE_KEYS[STREFA], FW_VERSION);

  out.begin(PINS);
  prefs.begin("strefa", false);
  ZoneState s = swiatlo::defaultState();
  if (prefs.getBytesLength("stan") == sizeof(s)) prefs.getBytes("stan", &s, sizeof(s));
  out.set(s, 800);   // ostatni stan po zaniku prądu (W0 i tak przyśle swój)
  w0Known = prefs.getBytes("w0mac", w0Mac, 6) == 6 && radio::macValid(w0Mac);

  setupWifi();   // Wi-Fi startuje przed ESP-NOW
  if (!radio::begin()) LOG("ESP-NOW nie wystartował!");
  if (w0Known) radio::addPeer(w0Mac);
  if (WiFi.status() == WL_CONNECTED) onWifiUp();
  LOG("MAC %s, czekam na W0", WiFi.macAddress().c_str());
}

void loop() {
  radio::Packet p;
  while (radio::receive(p)) handleRadio(p);
  out.update();

  uint32_t now = millis();
  static uint32_t lastHello = 0;
  if (!registered && now - lastHello >= HELLO_EVERY_MS) {
    lastHello = now;
    sendHello();
  }
  static uint32_t lastHb = 0;
  if (registered && now - lastHb >= HEARTBEAT_MS) {
    lastHb = now;
    sendState(MSG_STATE, 0);
  }
  if (saveAt && (int32_t)(now - saveAt) >= 0) {
    saveAt = 0;
    ZoneState s = out.target();
    prefs.putBytes("stan", &s, sizeof(s));
  }

  if (useWifi) {
    static bool wasUp = WiFi.status() == WL_CONNECTED;
    bool up = WiFi.status() == WL_CONNECTED;
    if (up && !wasUp) onWifiUp();
    if (!up && wasUp) LOG("Wi-Fi utracone – strefa trzyma stan");
    wifiLoop(up, wasUp);
    wasUp = up;
    ArduinoOTA.handle();
  }
  handleSerial();
}
