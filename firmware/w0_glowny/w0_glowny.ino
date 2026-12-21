/*
 * w0_glowny.ino – W0, węzeł główny (strefa biurko)
 *
 * Płytka: ESP32-S3 (ESP32S3 Dev Module), rdzeń Arduino esp32 3.x.
 * Działa też na zwykłym ESP32 (ESP32 Dev Module) – piny taśmy wybierają się same
 * (ustawienia.h), co przydaje się do testu na stole.
 *
 * Co robi:
 *  - łączy się z domowym Wi-Fi, http://swiatlo.local, OTA z hasłem z ustawienia.h,
 *  - API aplikacji: WebSocket /ws, REST GET /api/state i POST /api/set (docs/API.md),
 *    plus prosta strona sterowania pod adresem W0 (do testów bez aplikacji),
 *  - steruje swoją strefą (biurko) bezpośrednio, a szafą (W1) i łóżkiem (W2) przez ESP-NOW:
 *    SET z numerem seq, ACK w ok. 100 ms, maks. 3 ponowienia, potem strefa offline,
 *    heartbeat W1/W2 co 10 s, 3 brakujące = offline,
 *  - W1, W2 i pilota znajduje sam (HELLO), adresy MAC zapisuje w pamięci,
 *  - pilot: przycisk 1 krótko = przełącz całość, długo = scena „Sen”,
 *    przycisk 2 krótko = następna scena, menu pilota (sceny, strefy, info),
 *  - sceny z aplikacji (scene_save/delete/order) w pliku /sceny.json (LittleFS),
 *  - stan stref zapisuje w NVS 5 s po ostatniej zmianie; po zaniku prądu wraca ostatni stan.
 *
 * Biblioteki: Swiatlo (firmware/libraries), „ESP Async WebServer” + „Async TCP” (ESP32Async),
 * „ArduinoJson” 7 (Benoit Blanchon).
 *
 * Monitor portu 115200, „Nowa linia”. Komendy: status, wezly, help,
 * albo komenda JSON jak z aplikacji, np. {"cmd":"set","zone":"szafa","on":true,"bri":600}
 */

#include <Arduino.h>
#include <WiFi.h>
#include <ESPmDNS.h>
#include <ArduinoOTA.h>
#include <Preferences.h>
#include <LittleFS.h>
#include <AsyncTCP.h>
#include <ESPAsyncWebServer.h>
#include <ArduinoJson.h>
#include <Swiatlo.h>

#include "ustawienia.h"
#include "strona.h"

static const char *FW_VERSION = "1.0.0";
static const uint8_t PINS[5] = PINY_TASMY;
static const uint32_t ACK_TIMEOUT_MS = 100;
static const uint8_t MAX_RETRIES = 3;
static const uint32_t OFFLINE_AFTER_MS = 35000;  // 3 brakujące heartbeaty po 10 s (+ zapas)
static const uint32_t SAVE_DELAY_MS = 5000;

#define LOG(fmt, ...) Serial.printf("[W0] " fmt "\n", ##__VA_ARGS__)

// ---------------------------------------------------------------- stan
struct Node {           // W1 / W2 (indeks = numer strefy; strefa 0 to sam W0)
  uint8_t mac[6];
  bool known;
  bool online;
  uint32_t lastSeen;
  int8_t rssi;
  char fw[12];
  uint32_t retries;     // licznik ponowień od startu (do diagnostyki)
  bool pending;         // czeka na ACK
  uint16_t seq;
  uint16_t fade;
  uint8_t tries;
  uint32_t sentAt;
};

struct Remote {
  uint8_t mac[6];
  bool known;
  uint16_t batteryMv;
  uint32_t lastSeen;
};

static ZoneState target[ZONE_COUNT];   // stan docelowy wszystkich stref (W0 jest źródłem prawdy)
static Node nodes[ZONE_COUNT];
static Remote remote;
static swiatlo::ZoneOutput out;
static uint8_t lastOnMask = 0;         // które strefy świeciły przed „wyłącz wszystko”
static int lastSceneIdx = -1;
static String activeScene;             // id aktywnej sceny albo ""
static uint16_t seqCounter = 0;

static AsyncWebServer server(80);
static AsyncWebSocket ws("/ws");
static Preferences prefs;
static JsonDocument scenes;            // [{id,name,zones:{...}}]

static QueueHandle_t cmdQueue;         // komendy JSON z sieci -> loop()
static SemaphoreHandle_t stateMutex;
static String stateJson = "{}";
static bool stateDirty = true, scenesDirty = false;
static uint32_t saveAt = 0;            // 0 = nic do zapisu

// ---------------------------------------------------------------- pomocnicze
static int zoneIndex(const char *key) {
  for (int i = 0; i < ZONE_COUNT; i++)
    if (strcmp(key, ZONE_KEYS[i]) == 0) return i;
  return -1;
}

// Kopiuje tekst UTF-8, ucinając go na granicy znaku.
static void copyUtf8(char *dst, const char *src, size_t size) {
  size_t n = strlen(src);
  if (n >= size) {
    n = size - 1;
    while (n > 0 && ((uint8_t)src[n] & 0xC0) == 0x80) n--;
  }
  memcpy(dst, src, n);
  dst[n] = 0;
}

static uint8_t onMask() {
  uint8_t m = 0;
  for (int i = 0; i < ZONE_COUNT; i++)
    if (target[i].on) m |= 1 << i;
  return m;
}

static bool zoneOnline(int zi) { return zi == ZONE_BIURKO || nodes[zi].online; }

static void markChanged() {
  stateDirty = true;
  saveAt = millis() + SAVE_DELAY_MS;
  if (!saveAt) saveAt = 1;
}

static void sendError(const String &msg) {
  JsonDocument d;
  d["evt"] = "error";
  d["msg"] = msg;
  String s;
  serializeJson(d, s);
  ws.textAll(s);
  LOG("błąd: %s", msg.c_str());
}

// ---------------------------------------------------------------- pamięć
static void loadState() {
  for (int i = 0; i < ZONE_COUNT; i++) target[i] = swiatlo::defaultState();
  if (prefs.getBytesLength("stan") == sizeof(target)) prefs.getBytes("stan", target, sizeof(target));
  for (int i = 0; i < ZONE_COUNT; i++) swiatlo::clampState(target[i]);
  lastOnMask = prefs.getUChar("onmask", 0);
  for (int i = 1; i < ZONE_COUNT; i++) {
    char key[6];
    snprintf(key, sizeof(key), "mac%d", i);
    nodes[i].known = prefs.getBytes(key, nodes[i].mac, 6) == 6 && radio::macValid(nodes[i].mac);
  }
}

static void saveState() {
  prefs.putBytes("stan", target, sizeof(target));
  prefs.putUChar("onmask", lastOnMask);
  LOG("stan zapisany");
}

static void saveNodeMac(int zi) {
  char key[6];
  snprintf(key, sizeof(key), "mac%d", zi);
  prefs.putBytes(key, nodes[zi].mac, 6);
}

static void loadScenes() {
  scenes.clear();
  File f = LittleFS.open("/sceny.json", "r");
  if (!f || deserializeJson(scenes, f) || !scenes.is<JsonArray>()) scenes.to<JsonArray>();
  if (f) f.close();
  LOG("sceny w pamięci: %u", (unsigned)scenes.as<JsonArray>().size());
}

static void saveScenes() {
  File f = LittleFS.open("/sceny.json", "w");
  if (!f) {
    sendError("nie udało się zapisać scen");
    return;
  }
  serializeJson(scenes, f);
  f.close();
}

// ---------------------------------------------------------------- ESP-NOW do stref
static void transmitSet(int zi) {
  Node &n = nodes[zi];
  MsgSet m;
  protoHeader(m.h, MSG_SET, zi, n.seq);
  m.s = target[zi];
  m.fade_ms = n.fade;
  radio::send(n.mac, &m, sizeof(m));
  n.tries++;
  n.sentAt = millis();
}

static void setOnline(int zi, bool on) {
  if (nodes[zi].online == on) return;
  nodes[zi].online = on;
  LOG("strefa %s %s", ZONE_KEYS[zi], on ? "online" : "OFFLINE");
  if (!on) sendError(String("strefa ") + ZONE_KEYS[zi] + " offline");
  stateDirty = true;
}

static void sendSet(int zi, uint16_t fade) {
  Node &n = nodes[zi];
  if (!n.known) {   // węzeł jeszcze się nie zgłosił – stan wyślemy po jego HELLO
    n.pending = false;
    return;
  }
  n.seq = ++seqCounter;
  n.fade = fade;
  n.tries = 0;
  n.pending = true;
  transmitSet(zi);
}

static void serviceNodes() {
  uint32_t now = millis();
  for (int zi = 1; zi < ZONE_COUNT; zi++) {
    Node &n = nodes[zi];
    if (n.pending && now - n.sentAt >= ACK_TIMEOUT_MS) {
      if (n.tries <= MAX_RETRIES) {
        n.retries++;
        stateDirty = true;
        transmitSet(zi);
      } else {
        n.pending = false;
        setOnline(zi, false);
      }
    }
    if (n.online && now - n.lastSeen > OFFLINE_AFTER_MS) setOnline(zi, false);
  }
}

// Ustawia strefę: swoją bezpośrednio, pozostałe przez ESP-NOW.
static void commitZone(int zi, uint16_t fade) {
  swiatlo::clampState(target[zi]);
  if (zi == ZONE_BIURKO) out.set(target[zi], fade);
  else sendSet(zi, fade);
  markChanged();
}

// ---------------------------------------------------------------- sceny
static int findSceneIn(JsonArray a, const char *id) {
  for (size_t i = 0; i < a.size(); i++)
    if (strcmp(a[i]["id"] | "", id) == 0) return (int)i;
  return -1;
}
static int findScene(const char *id) { return findSceneIn(scenes.as<JsonArray>(), id); }

static int findSceneByName(const char *name) {
  JsonArray a = scenes.as<JsonArray>();
  for (size_t i = 0; i < a.size(); i++)
    if (strcasecmp(a[i]["name"] | "", name) == 0) return (int)i;
  return -1;
}

static bool near(float a, float b, float tol) { return fabsf(a - b) <= tol; }

// Aplikacja włącza scenę komendami set, więc aktywną scenę rozpoznajemy po stanie.
static void detectActiveScene() {
  activeScene = "";
  for (JsonObject sc : scenes.as<JsonArray>()) {
    JsonObject zs = sc["zones"];
    if (zs.isNull() || zs.size() == 0) continue;
    bool match = true;
    for (JsonPair p : zs) {
      int zi = zoneIndex(p.key().c_str());
      if (zi < 0) continue;
      const ZoneState &t = target[zi];
      JsonObject v = p.value();
      bool on = v["on"] | false;
      if (on != (bool)t.on) { match = false; break; }
      if (!on) continue;
      if (!near(v["bri"] | 0, t.bri, 2) || !near(v["white"] | 0, t.white, 2) ||
          !near(v["cct"] | 0, t.cct, 20) || !near(v["rgb"][0] | 0, t.r, 1) ||
          !near(v["rgb"][1] | 0, t.g, 1) || !near(v["rgb"][2] | 0, t.b, 1)) {
        match = false;
        break;
      }
    }
    if (match) {
      activeScene = sc["id"].as<const char *>();
      return;
    }
  }
}

static int activeSceneIndex() { return activeScene.length() ? findScene(activeScene.c_str()) : -1; }

// ---------------------------------------------------------------- zmiany stanu
// Zmienia tylko pola obecne w komendzie (jak „set” z API).
static void applySetJson(int zi, JsonObject cmd, uint16_t fade) {
  ZoneState &t = target[zi];
  if (cmd["on"].is<bool>()) t.on = cmd["on"] ? 1 : 0;
  if (cmd["bri"].is<int>()) t.bri = constrain((int)cmd["bri"], 0, 1000);
  if (cmd["rgb"].is<JsonArray>()) {
    t.r = constrain((int)(cmd["rgb"][0] | 0), 0, 255);
    t.g = constrain((int)(cmd["rgb"][1] | 0), 0, 255);
    t.b = constrain((int)(cmd["rgb"][2] | 0), 0, 255);
  }
  if (cmd["white"].is<int>()) t.white = constrain((int)cmd["white"], 0, 1000);
  if (cmd["cct"].is<int>()) t.cct = constrain((int)cmd["cct"], swiatlo::CCT_MIN, swiatlo::CCT_MAX);
  commitZone(zi, fade);
  LOG("%s: on=%d bri=%u rgb=%u,%u,%u white=%u cct=%u fade=%u", ZONE_KEYS[zi], t.on, t.bri, t.r, t.g, t.b,
      t.white, t.cct, fade);
}

static bool applyScene(int idx, uint16_t fade) {
  JsonArray a = scenes.as<JsonArray>();
  if (idx < 0 || idx >= (int)a.size()) return false;
  for (JsonPair p : a[idx]["zones"].as<JsonObject>()) {
    int zi = zoneIndex(p.key().c_str());
    if (zi >= 0) applySetJson(zi, p.value().as<JsonObject>(), fade);
  }
  lastSceneIdx = idx;
  detectActiveScene();
  return true;
}

static void setAll(bool on, uint16_t fade) {
  for (int i = 0; i < ZONE_COUNT; i++) {
    target[i].on = on;
    commitZone(i, fade);
  }
  detectActiveScene();
}

// Pilot / kafelek: coś świeci -> zgaś wszystko; nic -> przywróć to, co świeciło.
static const char *toggleAll() {
  uint8_t m = onMask();
  if (m) {
    lastOnMask = m;
    setAll(false, 800);
    return "Wszystko wył.";
  }
  m = lastOnMask ? lastOnMask : 0x07;
  for (int i = 0; i < ZONE_COUNT; i++) {
    if (!(m & (1 << i))) continue;
    target[i].on = 1;
    if (target[i].bri < 10) target[i].bri = 300;
    commitZone(i, 800);
  }
  detectActiveScene();
  return "Włączone";
}

static String nextScene() {
  int n = scenes.as<JsonArray>().size();
  if (n == 0) return "Brak scen";
  int cur = activeSceneIndex();
  int idx = ((cur >= 0 ? cur : lastSceneIdx) + 1) % n;
  if (idx < 0) idx = 0;
  applyScene(idx, 800);
  return String("Scena: ") + (scenes[idx]["name"] | "?");
}

static String zoneToggle(int zi) {
  target[zi].on = !target[zi].on;
  if (target[zi].on && target[zi].bri < 10) target[zi].bri = 300;
  commitZone(zi, 500);
  detectActiveScene();
  return String(ZONE_NAMES[zi]) + (target[zi].on ? " wł." : " wył.");
}

static String zoneBri(int zi, int delta) {
  ZoneState &t = target[zi];
  int b = t.on ? (int)t.bri + delta : (delta > 0 ? delta : 0);
  b = constrain(b, 0, 1000);
  t.on = b > 0;
  if (b > 0) t.bri = b;
  commitZone(zi, 250);
  detectActiveScene();
  return String(ZONE_NAMES[zi]) + " " + String((t.on ? t.bri : 0) / 10) + "%";
}

// ---------------------------------------------------------------- JSON dla aplikacji
static String buildState() {
  JsonDocument doc;
  doc["evt"] = "state";
  doc["api"] = 1;
  if (activeScene.length()) doc["scene"] = activeScene;
  else doc["scene"] = nullptr;
  JsonObject zs = doc["zones"].to<JsonObject>();
  for (int i = 0; i < ZONE_COUNT; i++) {
    const ZoneState &s = target[i];
    JsonObject o = zs[ZONE_KEYS[i]].to<JsonObject>();
    o["on"] = (bool)s.on;
    o["bri"] = s.bri;
    JsonArray rgb = o["rgb"].to<JsonArray>();
    rgb.add(s.r);
    rgb.add(s.g);
    rgb.add(s.b);
    o["white"] = s.white;
    o["cct"] = s.cct;
    o["online"] = zoneOnline(i);
  }
  uint32_t now = millis();
  JsonObject ns = doc["nodes"].to<JsonObject>();
  JsonObject w0 = ns["W0"].to<JsonObject>();
  w0["rssi"] = WiFi.RSSI();
  w0["fw"] = FW_VERSION;
  w0["channel"] = radio::channel();
  for (int i = 1; i < ZONE_COUNT; i++) {
    const Node &n = nodes[i];
    JsonObject o = ns[i == 1 ? "W1" : "W2"].to<JsonObject>();
    o["rssi"] = n.rssi;
    o["fw"] = n.fw[0] ? n.fw : "?";
    if (n.lastSeen) o["last_seen_s"] = (now - n.lastSeen) / 1000;
    else o["last_seen_s"] = nullptr;
    o["retries"] = n.retries;
  }
  if (remote.lastSeen) {
    JsonObject r = doc["remote"].to<JsonObject>();
    r["battery_mv"] = remote.batteryMv;
    r["last_seen_s"] = (now - remote.lastSeen) / 1000;
  }
  String s;
  serializeJson(doc, s);
  return s;
}

static String buildScenes() {
  JsonDocument doc;
  doc["evt"] = "scenes";
  doc["scenes"] = scenes.as<JsonArray>();
  String s;
  serializeJson(doc, s);
  return s;
}

// ---------------------------------------------------------------- komendy aplikacji
static void handleCommand(const char *text) {
  JsonDocument doc;
  if (deserializeJson(doc, text)) {
    sendError("niepoprawny JSON");
    return;
  }
  JsonObject cmd = doc.as<JsonObject>();
  const char *c = cmd["cmd"] | "set";   // REST /api/set może nie mieć pola cmd

  if (!strcmp(c, "get")) {
    stateDirty = true;
  } else if (!strcmp(c, "scenes")) {
    scenesDirty = true;
  } else if (!strcmp(c, "set")) {
    const char *zone = cmd["zone"] | "";
    uint16_t fade = constrain((int)(cmd["fade"] | 400), 0, 60000);
    if (!strcmp(zone, "all")) {
      for (int i = 0; i < ZONE_COUNT; i++) applySetJson(i, cmd, fade);
    } else {
      int zi = zoneIndex(zone);
      if (zi < 0) { sendError("nieznana strefa"); return; }
      applySetJson(zi, cmd, fade);
    }
    detectActiveScene();
  } else if (!strcmp(c, "scene")) {
    if (!applyScene(findScene(cmd["id"] | ""), cmd["fade"] | 800)) sendError("nie ma takiej sceny");
  } else if (!strcmp(c, "scene_save")) {
    const char *id = cmd["id"] | "";
    if (!*id) { sendError("scena bez id"); return; }
    JsonArray a = scenes.as<JsonArray>();
    int i = findScene(id);
    JsonObject sc = i >= 0 ? a[i].as<JsonObject>() : a.add<JsonObject>();
    sc["id"] = id;
    sc["name"] = cmd["name"] | id;
    if (cmd["zones"].is<JsonObject>()) {
      sc["zones"] = cmd["zones"];
    } else {   // bez „zones” (format ze specyfikacji): zapisz bieżący stan wszystkich stref
      JsonObject zs = sc["zones"].to<JsonObject>();
      for (int z = 0; z < ZONE_COUNT; z++) {
        JsonObject o = zs[ZONE_KEYS[z]].to<JsonObject>();
        o["on"] = (bool)target[z].on;
        o["bri"] = target[z].bri;
        JsonArray rgb = o["rgb"].to<JsonArray>();
        rgb.add(target[z].r);
        rgb.add(target[z].g);
        rgb.add(target[z].b);
        o["white"] = target[z].white;
        o["cct"] = target[z].cct;
      }
    }
    saveScenes();
    LOG("zapisano scenę %s (%s)", id, sc["name"].as<const char *>());
    detectActiveScene();
    scenesDirty = stateDirty = true;
  } else if (!strcmp(c, "scene_delete")) {
    int i = findScene(cmd["id"] | "");
    if (i >= 0) scenes.as<JsonArray>().remove(i);
    saveScenes();
    detectActiveScene();
    scenesDirty = stateDirty = true;
  } else if (!strcmp(c, "scene_order")) {
    JsonDocument sorted;
    JsonArray outA = sorted.to<JsonArray>();
    for (JsonVariant id : cmd["ids"].as<JsonArray>()) {
      int i = findScene(id | "");
      if (i >= 0) outA.add(scenes[i]);
    }
    for (JsonObject sc : scenes.as<JsonArray>())   // sceny spoza listy na koniec
      if (findSceneIn(outA, sc["id"] | "") < 0) outA.add(sc);
    scenes = sorted;
    saveScenes();
    scenesDirty = true;
  } else {
    sendError("nieznana komenda");
  }
}

// ---------------------------------------------------------------- pilot
static void sendInfo(uint16_t seq, const String &text) {
  MsgInfo m = {};
  protoHeader(m.h, MSG_INFO, ZONE_ALL, seq);
  for (int i = 0; i < ZONE_COUNT; i++) {
    if (target[i].on) m.on_mask |= 1 << i;
    if (zoneOnline(i)) m.online_mask |= 1 << i;
    m.bri[i] = target[i].bri;
  }
  m.scene_count = scenes.as<JsonArray>().size();
  int a = activeSceneIndex();
  m.scene_active = a >= 0 ? a : 0xFF;
  copyUtf8(m.text, text.c_str(), sizeof(m.text));
  radio::send(remote.mac, &m, sizeof(m));
}

static void sendScenesPage(uint16_t seq, uint8_t offset) {
  MsgScenes m = {};
  protoHeader(m.h, MSG_SCENES, ZONE_ALL, seq);
  JsonArray a = scenes.as<JsonArray>();
  m.total = a.size() > 255 ? 255 : a.size();
  m.offset = offset;
  for (int i = 0; i < SCENES_PER_PAGE && offset + i < (int)a.size(); i++) {
    copyUtf8(m.names[i], a[offset + i]["name"] | "?", SCENE_NAME_LEN);
    m.count++;
  }
  radio::send(remote.mac, &m, sizeof(m));
}

static void rememberRemote(const uint8_t mac[6], uint16_t batteryMv) {
  if (!remote.known || memcmp(remote.mac, mac, 6) != 0) {
    memcpy(remote.mac, mac, 6);
    remote.known = true;
    radio::addPeer(mac);
    LOG("pilot %s", radio::macToString(mac).c_str());
  }
  if (batteryMv) remote.batteryMv = batteryMv;
  remote.lastSeen = millis();
  if (!remote.lastSeen) remote.lastSeen = 1;
  stateDirty = true;
}

static String remoteButton(uint8_t button, uint8_t press) {
  if (button == BTN_1 && press == PRESS_SHORT) return toggleAll();
  if (button == BTN_1 && press == PRESS_LONG) {
    int i = findSceneByName(SCENA_PILOT_DLUGO);
    if (i >= 0) {
      applyScene(i, 3000);
      return String("Scena: ") + (scenes[i]["name"] | "");
    }
    lastOnMask = onMask() ? onMask() : lastOnMask;
    setAll(false, 3000);
    return "Dobranoc";
  }
  if (button == BTN_2 && press == PRESS_SHORT) return nextScene();
  return "";   // przycisk 2 długo otwiera menu w samym pilocie
}

static String remoteAction(const MsgAction &a) {
  int zi = a.arg < ZONE_COUNT ? a.arg : -1;
  switch (a.action) {
    case ACT_ALL_ON: setAll(true, 800); return "Wszystko wł.";
    case ACT_ALL_OFF:
      if (onMask()) lastOnMask = onMask();
      setAll(false, 800);
      return "Wszystko wył.";
    case ACT_TOGGLE_ALL: return toggleAll();
    case ACT_NEXT_SCENE: return nextScene();
    case ACT_SCENE:
      if (!applyScene(a.arg, 800)) return "Brak sceny";
      return String("Scena: ") + (scenes[a.arg]["name"] | "");
    case ACT_ZONE_TOGGLE: return zi >= 0 ? zoneToggle(zi) : "Zła strefa";
    case ACT_ZONE_BRI: return zi >= 0 ? zoneBri(zi, a.value) : "Zła strefa";
  }
  return "Nieznana akcja";
}

// ---------------------------------------------------------------- odbiór ESP-NOW
static void replyHelloAck(const uint8_t mac[6], uint16_t seq) {
  MsgHelloAck m;
  protoHeader(m.h, MSG_HELLO_ACK, ZONE_BIURKO, seq);
  m.channel = radio::channel();
  radio::send(mac, &m, sizeof(m));
}

static void handleRadio(const radio::Packet &p) {
  if (!protoValid(p.data, p.len)) return;
  const MsgHeader &h = *(const MsgHeader *)p.data;

  switch (h.type) {
    case MSG_HELLO: {
      const MsgHello &m = *(const MsgHello *)p.data;
      if (m.node_type == NODE_REMOTE) {
        rememberRemote(p.mac, 0);
        replyHelloAck(p.mac, h.seq);
        break;
      }
      if (m.node_type != NODE_ZONE) break;
      int zi = h.zone;
      if (zi < 1 || zi >= ZONE_COUNT) {
        LOG("HELLO od %s ze złą strefą %d", radio::macToString(p.mac).c_str(), zi);
        break;
      }
      Node &n = nodes[zi];
      if (!n.known || memcmp(n.mac, p.mac, 6) != 0) {
        if (n.known) radio::removePeer(n.mac);
        memcpy(n.mac, p.mac, 6);
        n.known = true;
        saveNodeMac(zi);
      }
      radio::addPeer(n.mac);
      copyUtf8(n.fw, m.fw, sizeof(n.fw));
      n.lastSeen = millis();
      n.rssi = p.rssi;
      setOnline(zi, true);
      LOG("HELLO %s (%s), fw %s", ZONE_KEYS[zi], radio::macToString(p.mac).c_str(), n.fw);
      replyHelloAck(p.mac, h.seq);
      sendSet(zi, 500);   // węzeł dostaje aktualny stan
      stateDirty = true;
      break;
    }
    case MSG_ACK:
    case MSG_STATE: {
      int zi = h.zone;
      if (zi < 1 || zi >= ZONE_COUNT) break;
      Node &n = nodes[zi];
      if (!n.known || memcmp(n.mac, p.mac, 6) != 0) {
        // W0 nie zna tego węzła (np. pamięć W0 wyczyszczona, wymieniona płytka) – zapamiętaj go.
        if (n.known) radio::removePeer(n.mac);
        memcpy(n.mac, p.mac, 6);
        n.known = true;
        n.pending = false;
        saveNodeMac(zi);
        radio::addPeer(n.mac);
        LOG("nowy adres %s: %s", ZONE_KEYS[zi], radio::macToString(p.mac).c_str());
      }
      const MsgState &m = *(const MsgState *)p.data;
      n.lastSeen = millis();
      n.rssi = m.rssi;
      setOnline(zi, true);
      if (h.type == MSG_ACK && n.pending && h.seq == n.seq) n.pending = false;
      // Węzeł ma inny stan niż docelowy (np. po swoim restarcie) – wyrównaj.
      if (h.type == MSG_STATE && !n.pending && !swiatlo::sameState(m.s, target[zi])) {
        LOG("%s ma inny stan – wysyłam ponownie", ZONE_KEYS[zi]);
        sendSet(zi, 300);
      }
      stateDirty = true;
      break;
    }
    case MSG_REMOTE: {
      const MsgRemote &m = *(const MsgRemote *)p.data;
      rememberRemote(p.mac, m.battery_mv);
      LOG("pilot: przycisk %u, %s, bateria %u mV", m.button, m.press == PRESS_LONG ? "długo" : "krótko",
          m.battery_mv);
      String txt = remoteButton(m.button, m.press);
      sendInfo(h.seq, txt);
      break;
    }
    case MSG_ACTION: {
      const MsgAction &m = *(const MsgAction *)p.data;
      rememberRemote(p.mac, m.battery_mv);
      String txt = remoteAction(m);
      LOG("pilot, akcja %u: %s", m.action, txt.c_str());
      sendInfo(h.seq, txt);
      break;
    }
    case MSG_QUERY: {
      const MsgQuery &m = *(const MsgQuery *)p.data;
      rememberRemote(p.mac, m.battery_mv);
      if (m.what == QUERY_SCENES) sendScenesPage(h.seq, m.offset);
      else sendInfo(h.seq, "");
      break;
    }
  }
}

// ---------------------------------------------------------------- serwer WWW
static void enqueue(const uint8_t *data, size_t len) {
  char *buf = (char *)malloc(len + 1);
  if (!buf) return;
  memcpy(buf, data, len);
  buf[len] = 0;
  if (xQueueSend(cmdQueue, &buf, 0) != pdTRUE) free(buf);
}

static void onWsEvent(AsyncWebSocket *srv, AsyncWebSocketClient *client, AwsEventType type, void *arg,
                      uint8_t *data, size_t len) {
  if (type == WS_EVT_CONNECT) {
    LOG("aplikacja połączona (#%lu, %s)", (unsigned long)client->id(), client->remoteIP().toString().c_str());
    stateDirty = true;
  } else if (type == WS_EVT_DISCONNECT) {
    LOG("aplikacja rozłączona (#%lu)", (unsigned long)client->id());
  } else if (type == WS_EVT_DATA) {
    AwsFrameInfo *info = (AwsFrameInfo *)arg;
    // komendy są krótkie – obsługujemy tylko całe wiadomości w jednej ramce
    if (info->final && info->index == 0 && info->len == len && info->opcode == WS_TEXT) enqueue(data, len);
  }
}

static void setupServer() {
  ws.onEvent(onWsEvent);
  server.addHandler(&ws);

  server.on("/api/state", HTTP_GET, [](AsyncWebServerRequest *req) {
    xSemaphoreTake(stateMutex, portMAX_DELAY);
    String s = stateJson;
    xSemaphoreGive(stateMutex);
    req->send(200, "application/json", s);
  });

  // Treść POST zbierana w buforze malloc; biblioteka zwalnia go (free) razem z żądaniem.
  server.on(
      "/api/set", HTTP_POST,
      [](AsyncWebServerRequest *req) {
        const char *body = (const char *)req->_tempObject;
        if (!body || !*body) {
          req->send(400, "application/json", "{\"ok\":false}");
        } else {
          enqueue((const uint8_t *)body, strlen(body));
          req->send(200, "application/json", "{\"ok\":true}");
        }
      },
      nullptr,
      [](AsyncWebServerRequest *req, uint8_t *data, size_t len, size_t index, size_t total) {
        if (total > 4096) return;
        if (index == 0 && !req->_tempObject) req->_tempObject = calloc(total + 1, 1);
        if (req->_tempObject && index + len <= total) memcpy((char *)req->_tempObject + index, data, len);
      });

  server.on("/", HTTP_GET, [](AsyncWebServerRequest *req) {
    req->send(200, "text/html; charset=utf-8", STRONA_HTML);
  });
  server.onNotFound([](AsyncWebServerRequest *req) { req->send(404, "text/plain", "404"); });
  server.begin();
}

// ---------------------------------------------------------------- Wi-Fi i OTA
static void printNet() {
  if (WiFi.status() == WL_CONNECTED)
    LOG("Wi-Fi: %s, IP %s, kanał %u, sygnał %d dBm, http://%s.local", WIFI_SSID, WiFi.localIP().toString().c_str(),
        radio::channel(), WiFi.RSSI(), HOSTNAME);
  else
    LOG("Wi-Fi: brak połączenia z \"%s\" (status %d)", WIFI_SSID, WiFi.status());
}

static void setupWifi() {
  WiFi.setHostname(HOSTNAME);
  WiFi.mode(WIFI_STA);
  WiFi.setSleep(false);   // ciągły odbiór ESP-NOW i szybkie odpowiedzi WebSocket
  WiFi.setAutoReconnect(true);
  WiFi.begin(WIFI_SSID, WIFI_PASS);
  LOG("łączę z \"%s\"…", WIFI_SSID);
  uint32_t t0 = millis();
  while (WiFi.status() != WL_CONNECTED && millis() - t0 < 15000) {
    out.update();   // przywrócona strefa rozjaśnia się w trakcie łączenia
    delay(5);
  }
  printNet();
}

static void onWifiUp() {
  static bool otaStarted = false;
  printNet();
  if (otaStarted) return;
  ArduinoOTA.setHostname(HOSTNAME);
  ArduinoOTA.setPassword(OTA_PASS);
  ArduinoOTA.onStart([]() { LOG("OTA: start"); });
  ArduinoOTA.onEnd([]() { LOG("OTA: koniec, restart"); });
  ArduinoOTA.onError([](ota_error_t e) { LOG("OTA: błąd %u", e); });
  ArduinoOTA.begin();   // uruchamia też mDNS (swiatlo.local)
  MDNS.addService("http", "tcp", 80);
  otaStarted = true;
}

// ---------------------------------------------------------------- Serial
static void printNodes() {
  uint32_t now = millis();
  LOG("kanał Wi-Fi %u, MAC W0 %s", radio::channel(), WiFi.macAddress().c_str());
  for (int i = 1; i < ZONE_COUNT; i++) {
    const Node &n = nodes[i];
    LOG("  %s: %s, MAC %s, rssi %d, fw %s, widziany %lu s temu, ponowienia %lu", ZONE_KEYS[i],
        n.online ? "online" : "offline", n.known ? radio::macToString(n.mac).c_str() : "nieznany", n.rssi,
        n.fw[0] ? n.fw : "?", n.lastSeen ? (unsigned long)((now - n.lastSeen) / 1000) : 0UL,
        (unsigned long)n.retries);
  }
  if (remote.lastSeen)
    LOG("  pilot: MAC %s, bateria %u mV, widziany %lu s temu", radio::macToString(remote.mac).c_str(),
        remote.batteryMv, (unsigned long)((now - remote.lastSeen) / 1000));
  else
    LOG("  pilot: jeszcze się nie zgłosił");
}

static void handleSerial() {
  static String line;
  while (Serial.available()) {
    char ch = Serial.read();
    if (ch == '\r') continue;
    if (ch != '\n') {
      if (line.length() < 1024) line += ch;
      continue;
    }
    line.trim();
    if (line.startsWith("{")) {
      enqueue((const uint8_t *)line.c_str(), line.length());
    } else {
      line.toLowerCase();
      if (line == "status") {
        printNet();
        Serial.println(buildState());
      } else if (line == "wezly") {
        printNodes();
      } else if (line == "zapomnij") {   // usuwa zapamiętane MAC W1/W2
        for (int i = 1; i < ZONE_COUNT; i++) {
          if (nodes[i].known) radio::removePeer(nodes[i].mac);
          nodes[i].known = false;
          nodes[i].online = false;
          char key[6];
          snprintf(key, sizeof(key), "mac%d", i);
          prefs.remove(key);
        }
        LOG("zapomniane – W1 i W2 zgłoszą się same");
      } else if (line.length()) {
        Serial.println("Komendy: status, wezly, zapomnij, albo JSON np. "
                       "{\"cmd\":\"set\",\"zone\":\"szafa\",\"on\":true,\"bri\":600}");
      }
    }
    line = "";
  }
}

// ---------------------------------------------------------------- start
void setup() {
  Serial.begin(115200);
  delay(200);
  LOG("=== W0 (biurko) fw %s ===", FW_VERSION);

  out.begin(PINS);
  seqCounter = esp_random();   // inny seq po restarcie W0, żeby węzły nie wzięły komendy za powtórkę
  cmdQueue = xQueueCreate(16, sizeof(char *));
  stateMutex = xSemaphoreCreateMutex();
  prefs.begin("w0", false);
  if (!LittleFS.begin(true)) LOG("LittleFS nie działa – sceny nie będą zapisywane");
  loadState();
  loadScenes();
  detectActiveScene();
  out.set(target[ZONE_BIURKO], 800);   // ostatni stan po zaniku prądu

  setupWifi();   // Wi-Fi startuje przed ESP-NOW
  if (!radio::begin(24)) LOG("ESP-NOW nie wystartował!");
  for (int i = 1; i < ZONE_COUNT; i++)
    if (nodes[i].known) {
      radio::addPeer(nodes[i].mac);
      sendSet(i, 800);   // W1/W2 już działają? dostaną stan od razu
    }
  setupServer();
  if (WiFi.status() == WL_CONNECTED) onWifiUp();
  LOG("gotowe. Komendy w monitorze portu: help");
}

void loop() {
  char *msg;
  while (xQueueReceive(cmdQueue, &msg, 0) == pdTRUE) {
    handleCommand(msg);
    free(msg);
  }

  radio::Packet p;
  while (radio::receive(p)) handleRadio(p);
  serviceNodes();
  out.update();

  static bool wasUp = WiFi.status() == WL_CONNECTED;
  bool up = WiFi.status() == WL_CONNECTED;
  if (up != wasUp) {
    if (up) onWifiUp();
    else printNet();
    wasUp = up;
  }
  ArduinoOTA.handle();

  static uint32_t lastPeriodic = 0;
  if (millis() - lastPeriodic > 5000) {   // co 5 s odśwież RSSI i „widziany s temu”
    lastPeriodic = millis();
    stateDirty = true;
  }
  if (saveAt && (int32_t)(millis() - saveAt) >= 0) {
    saveAt = 0;
    saveState();
  }

  if (stateDirty) {
    stateDirty = false;
    String s = buildState();
    xSemaphoreTake(stateMutex, portMAX_DELAY);
    stateJson = s;
    xSemaphoreGive(stateMutex);
    ws.textAll(s);
  }
  if (scenesDirty) {
    scenesDirty = false;
    ws.textAll(buildScenes());
  }
  ws.cleanupClients();
  handleSerial();
}
