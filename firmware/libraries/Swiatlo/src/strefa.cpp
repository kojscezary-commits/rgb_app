#include "strefa.h"

namespace swiatlo {

ZoneState defaultState() {
  ZoneState s;
  s.on = 0;
  s.bri = 500;
  s.r = 255;
  s.g = 140;
  s.b = 40;
  s.white = 1000;
  s.cct = 3000;
  return s;
}

bool sameState(const ZoneState &a, const ZoneState &b) {
  return a.on == b.on && a.bri == b.bri && a.r == b.r && a.g == b.g && a.b == b.b &&
         a.white == b.white && a.cct == b.cct;
}

void clampState(ZoneState &s) {
  s.on = s.on ? 1 : 0;
  if (s.bri > 1000) s.bri = 1000;
  if (s.white > 1000) s.white = 1000;
  if (s.cct < CCT_MIN) s.cct = CCT_MIN;
  if (s.cct > CCT_MAX) s.cct = CCT_MAX;
}

static float clamp01(float x) { return x < 0 ? 0 : (x > 1 ? 1 : x); }

void computeLevels(float bri, float r, float g, float b, float white, float cct, float onLevel, float out[5]) {
  float k = powf(clamp01(bri / 1000.0f), GAMMA) * clamp01(onLevel);
  out[0] = powf(clamp01(r / 255.0f), GAMMA) * k;
  out[1] = powf(clamp01(g / 255.0f), GAMMA) * k;
  out[2] = powf(clamp01(b / 255.0f), GAMMA) * k;
  float lw = powf(clamp01(white / 1000.0f), GAMMA) * k;
  // proporcja bieli liczona w miredach (10^6 / K)
  float t = cct < T_WARM ? T_WARM : (cct > T_COLD ? T_COLD : cct);
  float c = clamp01((1e6f / T_WARM - 1e6f / t) / (1e6f / T_WARM - 1e6f / T_COLD));
  out[3] = lw * (1.0f - c);  // WW
  out[4] = lw * c;           // CW
}

ZoneOutput::F ZoneOutput::toF(const ZoneState &s) {
  return F{(float)s.bri, (float)s.r, (float)s.g, (float)s.b, (float)s.white, (float)s.cct};
}

void ZoneOutput::begin(const uint8_t pins[5], uint32_t freq, uint8_t bits) {
  memcpy(pins_, pins, 5);
  bits_ = bits;
  // Rdzeń 3.x: ledcAttach(pin, freq, bits) – wszystkie kanały dostają ten sam timer
  // (ta sama częstotliwość i rozdzielczość).
  for (int i = 0; i < 5; i++) {
    ledcAttach(pins_[i], freq, bits_);
    ledcWrite(pins_[i], 0);
  }
  target_ = defaultState();
  from_ = cur_ = to_ = toF(target_);
  lvl_ = lvlFrom_ = lvlTo_ = 0;
  started_ = true;
}

void ZoneOutput::set(const ZoneState &s, uint16_t fadeMs) {
  target_ = s;
  clampState(target_);
  from_ = cur_;
  to_ = toF(target_);
  lvlFrom_ = lvl_;
  lvlTo_ = target_.on ? 1.0f : 0.0f;
  // Włączanie ze zgaszonego: kolor od razu docelowy, rośnie tylko jasność.
  if (target_.on && lvl_ <= 0.001f) from_ = cur_ = to_;
  fadeStart_ = millis();
  fadeMs_ = fadeMs;
  fading_ = true;
}

static float mix(float a, float b, float t) { return a + (b - a) * t; }

void ZoneOutput::update() {
  if (!started_) return;
  uint32_t now = millis();
  if (now - lastUpdate_ < 5) return;
  lastUpdate_ = now;
  if (!fading_) return;
  float t = fadeMs_ ? (float)(now - fadeStart_) / (float)fadeMs_ : 1.0f;
  if (t >= 1.0f) {
    t = 1.0f;
    fading_ = false;
  }
  cur_.bri = mix(from_.bri, to_.bri, t);
  cur_.r = mix(from_.r, to_.r, t);
  cur_.g = mix(from_.g, to_.g, t);
  cur_.b = mix(from_.b, to_.b, t);
  cur_.white = mix(from_.white, to_.white, t);
  cur_.cct = mix(from_.cct, to_.cct, t);
  lvl_ = mix(lvlFrom_, lvlTo_, t);
  write();
}

void ZoneOutput::write() {
  float lv[5];
  computeLevels(cur_.bri, cur_.r, cur_.g, cur_.b, cur_.white, cur_.cct, lvl_, lv);
  // Największe wypełnienie to 2^n - 1 (2^n przepełnia licznik na S3).
  uint32_t maxDuty = (1UL << bits_) - 1;
  for (int i = 0; i < 5; i++) {
    duty_[i] = (uint32_t)lroundf(lv[i] * maxDuty);
    ledcWrite(pins_[i], duty_[i]);
  }
}

}  // namespace swiatlo
