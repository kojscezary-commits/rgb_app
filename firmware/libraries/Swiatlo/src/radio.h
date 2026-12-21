// radio.h – cienka warstwa nad ESP-NOW (ESP-IDF 5.x, rdzeń Arduino esp32 3.x).
//
// Callbacki ESP-NOW działają w zadaniu Wi-Fi o wysokim priorytecie, więc tylko
// kopiują ramkę do kolejki. Obróbka dzieje się w loop() przez radio::receive().
#pragma once
#include <Arduino.h>

namespace radio {

struct Packet {
  uint8_t mac[6];
  int8_t rssi;
  uint8_t len;
  uint8_t data[250];
};

extern const uint8_t BROADCAST[6];

// Wi-Fi musi być już uruchomione (WiFi.mode(WIFI_STA)) przed wywołaniem.
bool begin(uint8_t queueLen = 16);
void end();

// Peer na bieżącym kanale (kanał 0 = kanał stacji). Ponowne dodanie nic nie psuje.
bool addPeer(const uint8_t mac[6]);
void removePeer(const uint8_t mac[6]);

// Wysyła bez czekania. Wynik warstwy MAC: lastSendOk() po zakończeniu.
bool send(const uint8_t mac[6], const void *data, size_t len);
// Wysyła i czeka na wynik w callbacku wysyłania (potwierdzenie MAC). Broadcast zawsze „ok”.
bool sendWait(const uint8_t mac[6], const void *data, size_t len, uint32_t timeoutMs = 60);
bool lastSendDone();
bool lastSendOk();

bool receive(Packet &p);

// Bieżący kanał Wi-Fi radia.
uint8_t channel();
bool setChannel(uint8_t ch);

String macToString(const uint8_t mac[6]);
bool macValid(const uint8_t mac[6]);

}  // namespace radio
