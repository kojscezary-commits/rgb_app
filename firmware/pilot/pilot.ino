/*
 * pilot.ino – pilot na ESP32-C3 (Super Mini) z OLED 0,96" i 2 przyciskami
 *
 * Płytka: ESP32C3 Dev Module, rdzeń Arduino esp32 4.x (kompiluje się też na 3.3),
 * Narzędzia -> USB CDC On Boot: Enabled (żeby działał monitor portu przez USB).
 *
 * Działanie:
 *  - śpi w deep sleep, budzi się przyciskiem,
 *  - przycisk 1 krótko: przełącz całość, długo: scena „Sen”,
 *    przycisk 2 krótko: następna scena (o znaczeniu decyduje W0),
 *  - przycisk 2 długo: menu (sceny, strefy z jasnością, wszystko wł./wył., info),
 *    w menu: 1 krótko = w górę, 2 krótko = w dół, 2 długo = wybierz, 1 długo = wstecz,
 *  - wysyła ramkę do W0 przez ESP-NOW na zapamiętanym kanale; gdy W0 nie odpowiada,
 *    raz przechodzi kanały 1–13 i zapamiętuje nowy (pamięć RTC + NVS),
 *  - pokazuje wynik i stan baterii, gasi ekran i wraca do snu.
 *
 * Biblioteki: Swiatlo (firmware/libraries), „U8g2” (olikraus).
 * Pierwsze uruchomienie (po wgraniu lub włożeniu baterii) od razu szuka W0.
 */

#include <Arduino.h>
#include <WiFi.h>
#include <Preferences.h>
#include <U8g2lib.h>
#include <Wire.h>
#include <esp_sleep.h>
#include <esp_idf_version.h>
#include <driver/gpio.h>
#include <Swiatlo.h>

#include "ustawienia.h"

static const char *FW_VERSION = "1.0.0";

// Typy na górze pliku (Arduino IDE wstawia prototypy funkcji przed pierwszą funkcją).
struct Button {
  int pin;
  uint32_t downAt;
  bool down;
  bool longFired;
  bool ignore;   // trzymany od startu menu – czekamy na puszczenie
};
enum Screen { S_ROOT, S_SCENES, S_ZONES, S_ZONE, S_BRI, S_INFO };
#define LOG(fmt, ...) Serial.printf("[P] " fmt "\n", ##__VA_ARGS__)

static U8G2_SSD1306_128X64_NONAME_F_HW_I2C oled(OLED_OBROT, U8X8_PIN_NONE, PIN_SCL, PIN_SDA);
static Preferences prefs;

// Przetrwa deep sleep (nie przetrwa wyjęcia baterii – wtedy NVS).
RTC_DATA_ATTR static bool rtcValid = false;
RTC_DATA_ATTR static uint8_t rtcChannel = 1;
RTC_DATA_ATTR static uint8_t rtcW0[6];
RTC_DATA_ATTR static uint16_t rtcSeq = 0;

static uint16_t batteryMv = 0;
static bool radioUp = false;
static bool w0Known = false;

// Ostatni stan od W0
static MsgInfo info = {};
static bool haveInfo = false;
static char sceneNames[32][SCENE_NAME_LEN];
static int sceneTotal = -1;   // -1 = jeszcze nie pobrane

// ---------------------------------------------------------------- bateria i dioda
static uint16_t readBattery() {
  analogReadMilliVolts(PIN_BATERIA);   // pierwszy odczyt po starcie bywa zaniżony
  uint32_t sum = 0;
  for (int i = 0; i < 8; i++) sum += analogReadMilliVolts(PIN_BATERIA);
  return (uint16_t)(sum / 8 * DZIELNIK_BATERII);
}

static int batteryPercent(uint16_t mv) {
  // Li-Po 1S, w przybliżeniu (pod małym obciążeniem)
  static const uint16_t pts[][2] = {{4150, 100}, {4000, 85}, {3870, 65}, {3780, 50},
                                    {3720, 35}, {3650, 20}, {3550, 8}, {3400, 0}};
  if (mv >= pts[0][0]) return 100;
  for (int i = 1; i < 8; i++)
    if (mv >= pts[i][0])
      return pts[i][1] + (int)(mv - pts[i][0]) * (pts[i - 1][1] - pts[i][1]) / (pts[i - 1][0] - pts[i][0]);
  return 0;
}

static void blink(int times) {
#if PIN_LED >= 0
  pinMode(PIN_LED, OUTPUT);
  for (int i = 0; i < times; i++) {
    digitalWrite(PIN_LED, LOW);
    delay(40);
    digitalWrite(PIN_LED, HIGH);
    if (i + 1 < times) delay(120);
  }
#else
  (void)times;
#endif
}

// ---------------------------------------------------------------- ekran
static void drawBattery() {
  char buf[12];
  snprintf(buf, sizeof(buf), "%d%%", batteryPercent(batteryMv));
  oled.setFont(u8g2_font_6x13_te);
  int w = oled.getUTF8Width(buf);
  oled.drawUTF8(128 - w, 10, buf);
}

static void showMessage(const char *title, const char *line1 = "", const char *line2 = "") {
  oled.clearBuffer();
  oled.setFont(u8g2_font_helvB10_te);
  oled.drawUTF8(0, 10, title);
  drawBattery();
  oled.drawHLine(0, 13, 128);
  oled.setFont(u8g2_font_helvB12_te);
  oled.drawUTF8(0, 36, line1);
  oled.setFont(u8g2_font_6x13_te);
  oled.drawUTF8(0, 58, line2);
  oled.sendBuffer();
}

// ---------------------------------------------------------------- radio
static void saveW0(const uint8_t mac[6], uint8_t ch) {
  bool changed = !rtcValid || memcmp(rtcW0, mac, 6) != 0 || rtcChannel != ch;
  memcpy(rtcW0, mac, 6);
  rtcChannel = ch;
  rtcValid = true;
  w0Known = true;
  if (changed) {
    prefs.putBytes("w0", rtcW0, 6);
    prefs.putUChar("ch", rtcChannel);
    LOG("W0 %s na kanale %u", radio::macToString(rtcW0).c_str(), ch);
  }
}

static void loadW0() {
  if (!rtcValid) {
    if (prefs.getBytes("w0", rtcW0, 6) == 6 && radio::macValid(rtcW0)) {
      rtcChannel = prefs.getUChar("ch", 1);
      rtcValid = true;
    }
  }
  w0Known = rtcValid;
}

static void radioStart() {
  if (radioUp) return;
  WiFi.mode(WIFI_STA);
  WiFi.disconnect();
  WiFi.setTxPower(MOC_NADAWANIA);
  radio::setChannel(rtcChannel >= 1 && rtcChannel <= 13 ? rtcChannel : 1);
  radio::begin(8);
  if (w0Known) radio::addPeer(rtcW0);
  radioUp = true;
}

static void radioStop() {
  if (!radioUp) return;
  radio::end();
  WiFi.mode(WIFI_OFF);
  radioUp = false;
}

// Czeka na ramkę od W0 danego typu i seq. Inne ramki (np. spóźnione) obsługuje po drodze.
static bool waitFor(uint8_t type, uint16_t seq, uint32_t timeoutMs, radio::Packet &out) {
  uint32_t t0 = millis();
  while (millis() - t0 < timeoutMs) {
    while (radio::receive(out)) {
      if (!protoValid(out.data, out.len)) continue;
      const MsgHeader &h = *(const MsgHeader *)out.data;
      if (h.type == MSG_INFO) {   // każde INFO odświeża stan
        memcpy(&info, out.data, sizeof(info));
        info.text[sizeof(info.text) - 1] = 0;
        haveInfo = true;
      }
      if (h.type == type && (seq == 0 || h.seq == seq)) return true;
    }
    delay(2);
  }
  return false;
}

// HELLO broadcast na kanałach: najpierw zapamiętany, potem 1–13.
static bool discover() {
  radioStart();
  MsgHello m = {};
  protoHeader(m.h, MSG_HELLO, ZONE_ALL, ++rtcSeq);
  m.node_type = NODE_REMOTE;
  strncpy(m.fw, FW_VERSION, sizeof(m.fw) - 1);
  for (int i = 0; i <= 13; i++) {
    uint8_t ch = i == 0 ? rtcChannel : i;
    if (i > 0 && ch == rtcChannel) continue;
    if (ch < 1 || ch > 13) continue;
    radio::setChannel(ch);
    m.channel = ch;
    radio::sendWait(radio::BROADCAST, &m, sizeof(m), 20);
    radio::Packet p;
    if (waitFor(MSG_HELLO_ACK, m.h.seq, 50, p)) {
      if (w0Known && memcmp(rtcW0, p.mac, 6) != 0) radio::removePeer(rtcW0);
      saveW0(p.mac, ch);
      radio::addPeer(rtcW0);
      return true;
    }
  }
  radio::setChannel(rtcChannel >= 1 && rtcChannel <= 13 ? rtcChannel : 1);
  LOG("nie znaleziono W0 na kanałach 1–13");
  return false;
}

// Wysyła ramkę do W0 (unicast, potwierdzenie MAC). Brak potwierdzenia = jedno szukanie kanału.
static bool sendToW0(void *msg, size_t len) {
  radioStart();
  if (!w0Known && !discover()) return false;
  if (radio::sendWait(rtcW0, msg, len, 60)) return true;
  if (radio::sendWait(rtcW0, msg, len, 60)) return true;
  LOG("brak potwierdzenia na kanale %u – szukam W0", rtcChannel);
  if (!discover()) return false;
  return radio::sendWait(rtcW0, msg, len, 60);
}

// Wysyła i czeka na INFO z tym samym seq. Zwraca: 2 = jest INFO, 1 = tylko potwierdzenie MAC, 0 = błąd.
static int request(void *msg, size_t len, uint16_t seq) {
  if (!sendToW0(msg, len)) return 0;
  radio::Packet p;
  return waitFor(MSG_INFO, seq, 400, p) ? 2 : 1;
}

static int sendRemote(uint8_t button, uint8_t press) {
  MsgRemote m;
  protoHeader(m.h, MSG_REMOTE, ZONE_ALL, ++rtcSeq);
  m.button = button;
  m.press = press;
  m.battery_mv = batteryMv;
  return request(&m, sizeof(m), m.h.seq);
}

static int sendAction(uint8_t action, uint8_t arg = 0, int16_t value = 0) {
  MsgAction m;
  protoHeader(m.h, MSG_ACTION, ZONE_ALL, ++rtcSeq);
  m.action = action;
  m.arg = arg;
  m.value = value;
  m.battery_mv = batteryMv;
  return request(&m, sizeof(m), m.h.seq);
}

static bool queryInfo() {
  MsgQuery m;
  protoHeader(m.h, MSG_QUERY, ZONE_ALL, ++rtcSeq);
  m.what = QUERY_INFO;
  m.offset = 0;
  m.battery_mv = batteryMv;
  return request(&m, sizeof(m), m.h.seq) == 2;
}

static bool loadScenes() {
  sceneTotal = -1;
  int offset = 0;
  for (int page = 0; page < 4; page++) {
    MsgQuery m;
    protoHeader(m.h, MSG_QUERY, ZONE_ALL, ++rtcSeq);
    m.what = QUERY_SCENES;
    m.offset = offset;
    m.battery_mv = batteryMv;
    if (!sendToW0(&m, sizeof(m))) return false;
    radio::Packet p;
    if (!waitFor(MSG_SCENES, m.h.seq, 400, p)) return false;
    const MsgScenes &s = *(const MsgScenes *)p.data;
    for (int i = 0; i < s.count && s.offset + i < 32; i++) {
      memcpy(sceneNames[s.offset + i], s.names[i], SCENE_NAME_LEN);
      sceneNames[s.offset + i][SCENE_NAME_LEN - 1] = 0;
    }
    sceneTotal = s.total > 32 ? 32 : s.total;
    offset = s.offset + s.count;
    if (s.count == 0 || offset >= sceneTotal) break;
  }
  return sceneTotal >= 0;
}

// ---------------------------------------------------------------- przyciski
static bool pressed(int pin) { return digitalRead(pin) == LOW; }

static Button buttons[2] = {{PIN_PRZYCISK_1, 0, false, false, false}, {PIN_PRZYCISK_2, 0, false, false, false}};

// Zwraca rodzaj zdarzenia (PRESS_SHORT / PRESS_LONG) albo 0.
static uint8_t pollButton(Button &b) {
  bool p = pressed(b.pin);
  uint32_t now = millis();
  if (p && !b.down) {
    b.down = true;
    b.downAt = now;
    b.longFired = false;
  } else if (p && b.down) {
    if (!b.ignore && !b.longFired && now - b.downAt >= CZAS_DLUGIEGO) {
      b.longFired = true;
      return PRESS_LONG;
    }
  } else if (!p && b.down) {
    b.down = false;
    if (b.ignore) {
      b.ignore = false;
      return 0;
    }
    if (!b.longFired && now - b.downAt >= 30) return PRESS_SHORT;
  }
  return 0;
}

// ---------------------------------------------------------------- menu
static Screen screen = S_ROOT;
static int sel = 0;
static int zoneSel = 0;
static int rootSel = 0, zonesSel = 0;

static const char *const ROOT_ITEMS[] = {"Sceny", "Strefy", "Wszystko wł.", "Wszystko wył.", "Info", "Zamknij"};
static const int ROOT_COUNT = 6;

static int itemCount() {
  switch (screen) {
    case S_ROOT: return ROOT_COUNT;
    case S_SCENES: return (sceneTotal > 0 ? sceneTotal : 0) + 1;
    case S_ZONES: return ZONE_COUNT + 1;
    case S_ZONE: return 3;
    default: return 1;
  }
}

static String itemText(int i) {
  switch (screen) {
    case S_ROOT: return ROOT_ITEMS[i];
    case S_SCENES:
      if (i < sceneTotal) {
        String s = sceneNames[i];
        if (haveInfo && info.scene_active == i) s = "> " + s;
        return s;
      }
      return "« Wstecz";
    case S_ZONES:
      if (i < ZONE_COUNT) {
        String s = ZONE_NAMES[i];
        if (haveInfo) {
          if (!(info.online_mask & (1 << i))) s += "  offline";
          else if (info.on_mask & (1 << i)) s += "  " + String(info.bri[i] / 10) + "%";
          else s += "  wył.";
        }
        return s;
      }
      return "« Wstecz";
    case S_ZONE: {
      static const char *const items[] = {"Włącz / wyłącz", "Jasność", "« Wstecz"};
      return items[i];
    }
    default: return "";
  }
}

static const char *screenTitle() {
  switch (screen) {
    case S_ROOT: return "Menu";
    case S_SCENES: return "Sceny";
    case S_ZONES: return "Strefy";
    case S_ZONE:
    case S_BRI: return ZONE_NAMES[zoneSel];
    case S_INFO: return "Info";
  }
  return "";
}

static void drawMenu() {
  oled.clearBuffer();
  oled.setFont(u8g2_font_helvB10_te);
  oled.drawUTF8(0, 10, screenTitle());
  drawBattery();
  oled.drawHLine(0, 13, 128);
  oled.setFont(u8g2_font_6x13_te);

  if (screen == S_BRI) {
    int bri = haveInfo ? ((info.on_mask & (1 << zoneSel)) ? info.bri[zoneSel] : 0) : 0;
    char buf[16];
    snprintf(buf, sizeof(buf), "%d%%", bri / 10);
    oled.setFont(u8g2_font_helvB12_te);
    oled.drawUTF8(0, 34, buf);
    oled.drawFrame(0, 40, 128, 10);
    oled.drawBox(2, 42, (int)(124L * bri / 1000), 6);
    oled.setFont(u8g2_font_6x13_te);
    oled.drawUTF8(0, 63, "1: ciemniej  2: jaśniej");
  } else if (screen == S_INFO) {
    char l[40];
    snprintf(l, sizeof(l), "Bateria %u mV (%d%%)", batteryMv, batteryPercent(batteryMv));
    oled.drawUTF8(0, 26, l);
    snprintf(l, sizeof(l), "Kanał %u, fw %s", rtcChannel, FW_VERSION);
    oled.drawUTF8(0, 39, l);
    String z = "Online: ";
    for (int i = 0; i < ZONE_COUNT; i++)
      if (haveInfo && (info.online_mask & (1 << i))) z += String(ZONE_NAMES[i]).substring(0, 3) + " ";
    oled.drawUTF8(0, 52, z.c_str());
    oled.drawUTF8(0, 64, w0Known ? radio::macToString(rtcW0).c_str() : "W0 nieznany");
  } else {
    int n = itemCount();
    int first = sel < 2 ? 0 : sel - 1;   // zaznaczenie trzyma się 2. wiersza
    if (first > n - 4) first = n - 4 < 0 ? 0 : n - 4;
    for (int row = 0; row < 4 && first + row < n; row++) {
      int i = first + row;
      int y = 26 + row * 13;
      if (i == sel) {
        oled.drawBox(0, y - 11, 128, 13);
        oled.setDrawColor(0);
      }
      oled.drawUTF8(3, y, itemText(i).c_str());
      oled.setDrawColor(1);
    }
    if (screen == S_SCENES && sceneTotal == 0) oled.drawUTF8(3, 52, "(brak scen w W0)");
  }
  oled.sendBuffer();
}

static void toast(const char *title, const char *text) {
  showMessage(title, text);
  delay(900);
}

static void enter(Screen s) {
  screen = s;
  sel = 0;
  if (s == S_SCENES) {
    showMessage("Sceny", "Pobieram…");
    if (!loadScenes()) toast("Błąd", "Brak W0");
    if (haveInfo && info.scene_active < sceneTotal) sel = info.scene_active;
  } else if (s == S_ZONES) {
    sel = zonesSel;
    queryInfo();
  } else if (s == S_ROOT) {
    sel = rootSel;
  } else if (s == S_INFO || s == S_BRI) {
    queryInfo();
  }
}

static void actionResult(int r) {
  if (r == 2 && info.text[0]) toast("OK", info.text);
  else if (r == 0) toast("Błąd", "Brak W0");
}

// Zwraca false, gdy menu ma się zamknąć.
static bool menuEvent(int button, uint8_t press) {
  int n = itemCount();
  if (screen == S_BRI) {
    if (press == PRESS_LONG) {
      enter(S_ZONE);
      sel = 1;
    } else {
      int r = sendAction(ACT_ZONE_BRI, zoneSel, button == BTN_2 ? 100 : -100);
      if (r == 0) toast("Błąd", "Brak W0");
    }
    return true;
  }
  if (screen == S_INFO) {
    enter(S_ROOT);
    return true;
  }
  if (press == PRESS_SHORT) {
    sel = button == BTN_1 ? (sel + n - 1) % n : (sel + 1) % n;
    return true;
  }
  if (button == BTN_1) {   // długo = wstecz
    if (screen == S_ROOT) return false;
    if (screen == S_ZONE) enter(S_ZONES);
    else enter(S_ROOT);
    return true;
  }
  // przycisk 2 długo = wybierz
  switch (screen) {
    case S_ROOT:
      rootSel = sel;
      switch (sel) {
        case 0: enter(S_SCENES); break;
        case 1: enter(S_ZONES); break;
        case 2: actionResult(sendAction(ACT_ALL_ON)); break;
        case 3: actionResult(sendAction(ACT_ALL_OFF)); break;
        case 4: enter(S_INFO); break;
        default: return false;
      }
      break;
    case S_SCENES:
      if (sel >= sceneTotal) enter(S_ROOT);
      else actionResult(sendAction(ACT_SCENE, sel));
      break;
    case S_ZONES:
      if (sel >= ZONE_COUNT) {
        enter(S_ROOT);
      } else {
        zonesSel = sel;
        zoneSel = sel;
        enter(S_ZONE);
      }
      break;
    case S_ZONE:
      if (sel == 0) actionResult(sendAction(ACT_ZONE_TOGGLE, zoneSel));
      else if (sel == 1) enter(S_BRI);
      else enter(S_ZONES);
      break;
    default: break;
  }
  return true;
}

static void runMenu() {
  radioStart();
  if (!w0Known) {
    showMessage("Menu", "Szukam W0…");
    discover();
  }
  queryInfo();
  enter(S_ROOT);
  // przycisk 2 jest jeszcze trzymany po długim naciśnięciu, które otworzyło menu
  for (auto &b : buttons) {
    b.down = pressed(b.pin);
    b.downAt = millis();
    b.ignore = b.down;
    b.longFired = false;
  }
  uint32_t lastInput = millis();
  drawMenu();
  while (millis() - lastInput < CZAS_MENU) {
    for (int i = 0; i < 2; i++) {
      uint8_t ev = pollButton(buttons[i]);
      if (!ev) continue;
      lastInput = millis();
      if (!menuEvent(i + 1, ev)) return;
      drawMenu();
    }
    radio::Packet p;
    while (radio::receive(p)) {
      if (protoValid(p.data, p.len) && ((const MsgHeader *)p.data)->type == MSG_INFO) {
        memcpy(&info, p.data, sizeof(info));
        info.text[sizeof(info.text) - 1] = 0;
        haveInfo = true;
        drawMenu();
      }
    }
    delay(10);
  }
}

// ---------------------------------------------------------------- sen
static void goToSleep() {
  oled.setPowerSave(1);   // SSD1306 w uśpieniu pobiera ok. 5–10 µA
  radioStop();
  // Uśpienie z wciśniętym przyciskiem obudziłoby pilota od razu – czekamy na puszczenie (maks. 10 s).
  uint32_t t0 = millis();
  while ((pressed(PIN_PRZYCISK_1) || pressed(PIN_PRZYCISK_2)) && millis() - t0 < 10000) delay(10);
  uint64_t mask = 0;
  if (!pressed(PIN_PRZYCISK_1)) mask |= 1ULL << PIN_PRZYCISK_1;
  if (!pressed(PIN_PRZYCISK_2)) mask |= 1ULL << PIN_PRZYCISK_2;
  // przycisk zablokowany na stałe nie budzi (inaczej rozładowałby baterię)
  if (!mask) mask = 1ULL << PIN_PRZYCISK_1;
  for (int pin : {PIN_PRZYCISK_1, PIN_PRZYCISK_2}) {
    gpio_pullup_en((gpio_num_t)pin);
    gpio_pulldown_dis((gpio_num_t)pin);
  }
#if ESP_IDF_VERSION_MAJOR >= 6   // rdzeń Arduino esp32 4.x (ESP-IDF 6): nowa nazwa funkcji
  esp_sleep_enable_gpio_wakeup_on_hp_periph_powerdown(mask, ESP_GPIO_WAKEUP_GPIO_LOW);
#else
  esp_deep_sleep_enable_gpio_wakeup(mask, ESP_GPIO_WAKEUP_GPIO_LOW);
#endif
  LOG("śpię");
  Serial.flush();
  esp_deep_sleep_start();
}

// ---------------------------------------------------------------- start
void setup() {
  pinMode(PIN_PRZYCISK_1, INPUT_PULLUP);
  pinMode(PIN_PRZYCISK_2, INPUT_PULLUP);
  uint32_t t0 = millis();

  // Który przycisk obudził pilota
  int button = 0;
#if ESP_IDF_VERSION_MAJOR >= 6
  bool gpioWake = esp_sleep_get_wakeup_causes() & (1UL << ESP_SLEEP_WAKEUP_GPIO);
#else
  bool gpioWake = esp_sleep_get_wakeup_cause() == ESP_SLEEP_WAKEUP_GPIO;
#endif
  if (gpioWake) {
    uint64_t st = esp_sleep_get_gpio_wakeup_status();
    if (st & (1ULL << PIN_PRZYCISK_1)) button = BTN_1;
    else if (st & (1ULL << PIN_PRZYCISK_2)) button = BTN_2;
  }
  // Krótko czy długo: czekamy na puszczenie albo na próg długiego naciśnięcia
  uint8_t press = PRESS_SHORT;
  if (button) {
    int pin = button == BTN_1 ? PIN_PRZYCISK_1 : PIN_PRZYCISK_2;
    while (pressed(pin)) {
      if (millis() - t0 >= CZAS_DLUGIEGO) {
        press = PRESS_LONG;
        break;
      }
      delay(5);
    }
  }

  Serial.begin(115200);
  prefs.begin("pilot", false);
  loadW0();
  batteryMv = readBattery();
  oled.begin();
  oled.enableUTF8Print();
  LOG("start, przycisk %d %s, bateria %u mV", button, press == PRESS_LONG ? "długo" : "krótko", batteryMv);

  if (!button) {   // włożenie baterii / wgranie programu / reset
    showMessage("Pilot", "Szukam W0…", FW_VERSION);
    radioStart();
    if (discover()) {
      char l[24];
      snprintf(l, sizeof(l), "kanał %u", rtcChannel);
      showMessage("Pilot", "Połączono", l);
      blink(1);
    } else {
      showMessage("Pilot", "Brak W0", "sprawdź zasilanie W0");
      blink(3);
    }
    delay(CZAS_KOMUNIKATU);
    goToSleep();
  }

  if (button == BTN_2 && press == PRESS_LONG) {
    runMenu();
    goToSleep();
  }

  int r = sendRemote(button, press);
  if (r == 2) {
    showMessage("Pilot", info.text[0] ? info.text : "OK");
    blink(1);
  } else if (r == 1) {
    showMessage("Wysłano", "", "brak odpowiedzi W0");
    blink(1);
  } else {
    showMessage("Błąd", "Brak W0", "W0 wyłączony?");
    blink(3);
  }
  LOG("wynik %d w %lu ms", r, (unsigned long)(millis() - t0));
  delay(CZAS_KOMUNIKATU);
  goToSleep();
}

void loop() {}
