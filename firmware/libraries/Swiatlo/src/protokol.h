// protokol.h – ramki ESP-NOW, wspólne dla W0, W1, W2 i pilota.
//
// Zasada ze specyfikacji: każda zmiana w tym pliku podnosi PROTO_VERSION
// i obejmuje wszystkie firmware'y naraz (wgrać wszystkie węzły).
#pragma once
#include <stdint.h>

static const uint8_t PROTO_MAGIC = 0x4C;
static const uint8_t PROTO_VERSION = 1;

// Typy wiadomości
enum MsgType : uint8_t {
  MSG_SET = 1,        // W0 -> W1/W2: docelowy stan strefy + czas przejścia
  MSG_ACK = 2,        // W1/W2 -> W0: seq + bieżący stan + RSSI
  MSG_STATE = 3,      // W1/W2 -> W0: heartbeat co 10 s
  MSG_HELLO = 4,      // W1/W2/P -> broadcast: typ węzła, strefa, wersja
  MSG_REMOTE = 5,     // P -> W0: przycisk, rodzaj naciśnięcia, bateria
  MSG_HELLO_ACK = 6,  // W0 -> węzeł: „jestem W0”, kanał Wi-Fi
  MSG_INFO = 7,       // W0 -> P: skrót stanu + tekst do wyświetlenia
  MSG_QUERY = 8,      // P -> W0: prośba o INFO albo listę scen
  MSG_SCENES = 9,     // W0 -> P: strona listy nazw scen
  MSG_ACTION = 10,    // P -> W0: akcja z menu pilota
};

// Strefy (pole zone w nagłówku)
enum : uint8_t { ZONE_BIURKO = 0, ZONE_SZAFA = 1, ZONE_LOZKO = 2, ZONE_ALL = 0xFF };
static const int ZONE_COUNT = 3;

// Typ węzła w HELLO
enum NodeType : uint8_t { NODE_MASTER = 0, NODE_ZONE = 1, NODE_REMOTE = 2 };

// Pilot: przyciski i rodzaje naciśnięć
enum : uint8_t { BTN_1 = 1, BTN_2 = 2 };
enum : uint8_t { PRESS_SHORT = 1, PRESS_LONG = 2 };

// Akcje z menu pilota (MsgAction.action)
enum PilotAction : uint8_t {
  ACT_ALL_ON = 1,
  ACT_ALL_OFF = 2,
  ACT_TOGGLE_ALL = 3,
  ACT_SCENE = 4,        // arg = indeks sceny
  ACT_ZONE_TOGGLE = 5,  // arg = strefa
  ACT_ZONE_BRI = 6,     // arg = strefa, value = zmiana jasności (np. +100 / -100)
  ACT_NEXT_SCENE = 7,
};

// Co pilot chce dostać (MsgQuery.what)
enum : uint8_t { QUERY_INFO = 1, QUERY_SCENES = 2 };

#pragma pack(push, 1)
typedef struct {
  uint8_t magic;    // PROTO_MAGIC – odrzucamy obce ramki
  uint8_t version;  // PROTO_VERSION
  uint8_t type;     // MsgType
  uint8_t zone;     // 0 biurko, 1 szafa, 2 łóżko, 0xFF wszystkie / nie dotyczy
  uint16_t seq;     // numer komendy; ACK odsyła ten sam
} MsgHeader;

typedef struct {
  uint8_t on;      // 0 lub 1
  uint16_t bri;    // jasność 0–1000 (skala percepcyjna)
  uint8_t r, g, b; // kolor 0–255
  uint16_t white;  // udział bieli 0–1000
  uint16_t cct;    // temperatura bieli w kelwinach
} ZoneState;

typedef struct { MsgHeader h; ZoneState s; uint16_t fade_ms; } MsgSet;
typedef struct { MsgHeader h; ZoneState s; int8_t rssi; } MsgState;  // ACK i heartbeat
typedef struct { MsgHeader h; uint8_t node_type; uint8_t channel; char fw[12]; } MsgHello;
typedef struct { MsgHeader h; uint8_t channel; } MsgHelloAck;
typedef struct { MsgHeader h; uint8_t button; uint8_t press; uint16_t battery_mv; } MsgRemote;
typedef struct { MsgHeader h; uint8_t action; uint8_t arg; int16_t value; uint16_t battery_mv; } MsgAction;
typedef struct { MsgHeader h; uint8_t what; uint8_t offset; uint16_t battery_mv; } MsgQuery;

typedef struct {
  MsgHeader h;
  uint8_t on_mask;       // bit n = strefa n świeci
  uint8_t online_mask;   // bit n = strefa n online
  uint16_t bri[ZONE_COUNT];
  uint8_t scene_count;
  uint8_t scene_active;  // indeks aktywnej sceny albo 0xFF
  char text[32];         // UTF-8, zakończony zerem – pilot pokazuje go na ekranie
} MsgInfo;

static const int SCENES_PER_PAGE = 8;
static const int SCENE_NAME_LEN = 22;  // z zerem na końcu
typedef struct {
  MsgHeader h;
  uint8_t total;   // ile scen ma W0
  uint8_t offset;  // indeks pierwszej sceny na tej stronie
  uint8_t count;   // ile nazw na tej stronie
  char names[SCENES_PER_PAGE][SCENE_NAME_LEN];
} MsgScenes;
#pragma pack(pop)

static_assert(sizeof(MsgScenes) <= 250, "ramka ESP-NOW max 250 B");

inline void protoHeader(MsgHeader &h, uint8_t type, uint8_t zone, uint16_t seq) {
  h.magic = PROTO_MAGIC;
  h.version = PROTO_VERSION;
  h.type = type;
  h.zone = zone;
  h.seq = seq;
}

// Sprawdza nagłówek i minimalną długość ramki danego typu.
inline bool protoValid(const uint8_t *data, int len) {
  if (len < (int)sizeof(MsgHeader)) return false;
  const MsgHeader *h = (const MsgHeader *)data;
  if (h->magic != PROTO_MAGIC || h->version != PROTO_VERSION) return false;
  int need = 0;
  switch (h->type) {
    case MSG_SET: need = sizeof(MsgSet); break;
    case MSG_ACK:
    case MSG_STATE: need = sizeof(MsgState); break;
    case MSG_HELLO: need = sizeof(MsgHello); break;
    case MSG_HELLO_ACK: need = sizeof(MsgHelloAck); break;
    case MSG_REMOTE: need = sizeof(MsgRemote); break;
    case MSG_ACTION: need = sizeof(MsgAction); break;
    case MSG_QUERY: need = sizeof(MsgQuery); break;
    case MSG_INFO: need = sizeof(MsgInfo); break;
    case MSG_SCENES: need = sizeof(MsgScenes); break;
    default: return false;
  }
  return len >= need;
}

static const char *const ZONE_KEYS[ZONE_COUNT] = {"biurko", "szafa", "lozko"};
static const char *const ZONE_NAMES[ZONE_COUNT] = {"Biurko", "Szafa", "Łóżko"};
