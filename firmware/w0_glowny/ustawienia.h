// ustawienia.h – W0 (węzeł główny, strefa biurko). Zmieniasz tu, wgrywasz ponownie.
#pragma once

// Wi-Fi (tylko 2,4 GHz). Te same dane wpisz w strefa_w12/ustawienia.h.
#define WIFI_SSID "NazwaSieci"
#define WIFI_PASS "HasloSieci"

// Nazwa w sieci: http://swiatlo.local (aplikacja: zalecany stały IP z routera)
#define HOSTNAME "swiatlo"

// Aktualizacja przez Wi-Fi z Arduino IDE (Narzędzia -> Port -> port sieciowy)
#define OTA_PASS "123456"

// Piny taśmy biurka: R, G, B, WW, CW.
// ESP32-S3 wg specyfikacji: 4, 5, 6, 7, 15. Zwykłe ESP32 (test na stole): 32, 33, 25, 26, 27.
#if CONFIG_IDF_TARGET_ESP32S3
#define PINY_TASMY {4, 5, 6, 7, 15}
#else
#define PINY_TASMY {32, 33, 25, 26, 27}
#endif

// Pilot, przycisk 1 długo: scena o tej nazwie (wielkość liter bez znaczenia).
// Gdy takiej sceny nie ma, W0 gasi wszystko z długim wygaszaniem.
#define SCENA_PILOT_DLUGO "Sen"
