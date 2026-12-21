// ustawienia.h – W1 / W2 (węzły stref). Ten sam program na obu, zmienia się tylko STREFA.
#pragma once

// 1 = szafa (W1), 2 = łóżko (W2). Zmień przed wgraniem na drugą płytkę!
#define STREFA 1

// To samo Wi-Fi co W0 (W1 i W2 łączą się z routerem dla OTA i wspólnego kanału ESP-NOW).
// Pusty WIFI_SSID = bez Wi-Fi, ESP-NOW na stałym kanale KANAL_BEZ_WIFI (np. test bez routera).
#define WIFI_SSID "NazwaSieci"
#define WIFI_PASS "HasloSieci"
#define KANAL_BEZ_WIFI 1

// Hasło aktualizacji przez Wi-Fi (Narzędzia -> Port -> swiatlo-szafa / swiatlo-lozko)
#define OTA_PASS "123456"

// Piny taśmy na ESP32 (WROOM-32): R, G, B, WW, CW
#define PINY_TASMY {32, 33, 25, 26, 27}
