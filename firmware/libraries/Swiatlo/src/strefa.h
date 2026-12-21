// strefa.h – stan strefy -> 5 wypełnień PWM z gamma, płynne przejścia, wyjście LEDC.
//
// Ten sam kod steruje strefą W0 (ESP32-S3) i strefami W1, W2 (ESP32).
#pragma once
#include <Arduino.h>
#include "protokol.h"

namespace swiatlo {

// Model koloru (specyfikacja, „Model koloru i PWM”). Gamma do dobrania na oko na taśmie.
static const float GAMMA = 2.2f;
static const float T_WARM = 3000.0f;  // PSMART: ciepła biel
static const float T_COLD = 6500.0f;  // PSMART: zimna biel
static const uint16_t CCT_MIN = 2000, CCT_MAX = 7000;

// PWM: start z IRLZ44N sterowanym wprost z GPIO – 1 kHz, 12 bitów.
static const uint32_t PWM_FREQ = 1000;
static const uint8_t PWM_BITS = 12;

// Domyślny stan strefy przy pierwszym uruchomieniu: zgaszona, ciepła biel 50%.
ZoneState defaultState();
bool sameState(const ZoneState &a, const ZoneState &b);
void clampState(ZoneState &s);

// Stan -> 5 wypełnień 0..1 (R, G, B, WW, CW).
void computeLevels(float bri, float r, float g, float b, float white, float cct, float onLevel, float out[5]);

class ZoneOutput {
 public:
  // pins: R, G, B, WW, CW
  void begin(const uint8_t pins[5], uint32_t freq = PWM_FREQ, uint8_t bits = PWM_BITS);
  void set(const ZoneState &s, uint16_t fadeMs);
  const ZoneState &target() const { return target_; }
  bool fading() const { return fading_; }
  // Wołać w loop(); sama pilnuje odstępu 5 ms (200 Hz).
  void update();
  // Ostatnio wpisane wypełnienia (do logów).
  const uint32_t *duty() const { return duty_; }

 private:
  struct F { float bri, r, g, b, white, cct; };
  static F toF(const ZoneState &s);
  void write();

  uint8_t pins_[5] = {0};
  uint8_t bits_ = PWM_BITS;
  bool started_ = false;
  ZoneState target_ = {};
  F from_ = {}, cur_ = {}, to_ = {};
  float lvlFrom_ = 0, lvl_ = 0, lvlTo_ = 0;
  uint32_t fadeStart_ = 0, fadeMs_ = 0, lastUpdate_ = 0;
  bool fading_ = false;
  uint32_t duty_[5] = {0};
};

}  // namespace swiatlo
