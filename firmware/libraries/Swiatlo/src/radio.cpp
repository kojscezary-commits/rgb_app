#include "radio.h"

#include <WiFi.h>
#include <esp_now.h>
#include <esp_wifi.h>
#include <esp_idf_version.h>

namespace radio {

const uint8_t BROADCAST[6] = {0xFF, 0xFF, 0xFF, 0xFF, 0xFF, 0xFF};

static QueueHandle_t rxQueue = nullptr;
static volatile bool sendDone = true;
static volatile bool sendOk = false;
static bool started = false;

static void onRecv(const esp_now_recv_info_t *info, const uint8_t *data, int len) {
  if (!rxQueue || len <= 0 || len > 250) return;
  Packet p;
  memcpy(p.mac, info->src_addr, 6);
  p.rssi = info->rx_ctrl ? info->rx_ctrl->rssi : 0;
  p.len = (uint8_t)len;
  memcpy(p.data, data, len);
  xQueueSend(rxQueue, &p, 0);  // pełna kolejka = ramka gubiona (jest ACK i ponowienie)
}

// Od ESP-IDF 5.5 callback wysyłania dostaje esp_now_send_info_t zamiast adresu MAC.
#if ESP_IDF_VERSION >= ESP_IDF_VERSION_VAL(5, 5, 0)
static void onSent(const esp_now_send_info_t *, esp_now_send_status_t status) {
#else
static void onSent(const uint8_t *, esp_now_send_status_t status) {
#endif
  sendOk = (status == ESP_NOW_SEND_SUCCESS);
  sendDone = true;
}

bool begin(uint8_t queueLen) {
  if (started) return true;
  if (!rxQueue) rxQueue = xQueueCreate(queueLen, sizeof(Packet));
  if (esp_now_init() != ESP_OK) return false;
  esp_now_register_recv_cb(onRecv);
  esp_now_register_send_cb(onSent);
  started = true;
  addPeer(BROADCAST);
  return true;
}

void end() {
  if (!started) return;
  esp_now_deinit();
  started = false;
}

bool addPeer(const uint8_t mac[6]) {
  if (!macValid(mac) && memcmp(mac, BROADCAST, 6) != 0) return false;
  if (esp_now_is_peer_exist(mac)) return true;
  esp_now_peer_info_t peer = {};
  memcpy(peer.peer_addr, mac, 6);
  peer.channel = 0;  // 0 = bieżący kanał stacji
  peer.ifidx = WIFI_IF_STA;
  peer.encrypt = false;
  return esp_now_add_peer(&peer) == ESP_OK;
}

void removePeer(const uint8_t mac[6]) {
  if (esp_now_is_peer_exist(mac)) esp_now_del_peer(mac);
}

bool send(const uint8_t mac[6], const void *data, size_t len) {
  if (!started) return false;
  addPeer(mac);
  sendDone = false;
  sendOk = false;
  if (esp_now_send(mac, (const uint8_t *)data, len) != ESP_OK) {
    sendDone = true;
    return false;
  }
  return true;
}

bool sendWait(const uint8_t mac[6], const void *data, size_t len, uint32_t timeoutMs) {
  if (!send(mac, data, len)) return false;
  uint32_t t0 = millis();
  while (!sendDone && millis() - t0 < timeoutMs) delay(1);
  return sendDone && sendOk;
}

bool lastSendDone() { return sendDone; }
bool lastSendOk() { return sendOk; }

bool receive(Packet &p) { return rxQueue && xQueueReceive(rxQueue, &p, 0) == pdTRUE; }

uint8_t channel() {
  uint8_t ch = 0;
  wifi_second_chan_t sec;
  esp_wifi_get_channel(&ch, &sec);
  return ch;
}

bool setChannel(uint8_t ch) { return esp_wifi_set_channel(ch, WIFI_SECOND_CHAN_NONE) == ESP_OK; }

String macToString(const uint8_t mac[6]) {
  char buf[18];
  snprintf(buf, sizeof(buf), "%02X:%02X:%02X:%02X:%02X:%02X", mac[0], mac[1], mac[2], mac[3], mac[4], mac[5]);
  return String(buf);
}

bool macValid(const uint8_t mac[6]) {
  bool allZero = true, allFF = true;
  for (int i = 0; i < 6; i++) {
    if (mac[i] != 0) allZero = false;
    if (mac[i] != 0xFF) allFF = false;
  }
  return !allZero && !allFF;
}

}  // namespace radio
