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

// Piny taśmy: R, G, B, WW, CW. Dobierają się same według płytki wybranej w Arduino IDE.
#if defined(CONFIG_IDF_TARGET_ESP32C3)
// ESP32-C3 Super Mini (zastępczo, np. do testów). Pominięte: GPIO2/8/9 (piny rozruchowe,
// GPIO8 to też niebieska dioda), GPIO18/19 (USB), GPIO20/21 (UART0).
#define PINY_TASMY {3, 4, 5, 6, 7}
// C3 Super Mini przy pełnej mocy nadawania często nie łączy się z Wi-Fi (słaba antena płytki).
// 8,5 dBm jak w pilocie; gdy dalej są kłopoty, spróbuj WIFI_POWER_11dBm albo WIFI_POWER_5dBm.
#define MOC_NADAWANIA WIFI_POWER_8_5dBm
#else
// ESP32 (WROOM-32), wersja docelowa
#define PINY_TASMY {32, 33, 25, 26, 27}
#endif
