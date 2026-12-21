// ustawienia.h – pilot ESP32-C3 (Super Mini). Zmieniasz tu, wgrywasz kablem.
#pragma once

// Przyciski: zwierają pin do GND. Budzić z deep sleep mogą tylko GPIO0–GPIO5.
// Pilot włącza wewnętrzne podciąganie; zewnętrzny rezystor 100 kΩ do 3,3 V jest pewniejszy.
#define PIN_PRZYCISK_1 3   // ⏻: krótko = przełącz całość, długo = scena „Sen”
#define PIN_PRZYCISK_2 4   // ▶: krótko = następna scena, długo = menu

// Pomiar baterii: dzielnik 2 × 1 MΩ (+100 nF do GND) na tym pinie ADC.
#define PIN_BATERIA 0
#define DZIELNIK_BATERII 2.0f   // (R1 + R2) / R2; skoryguj, jeśli pilot pokazuje inne napięcie niż miernik

// OLED SSD1306 128x64 I2C
#define PIN_SDA 6
#define PIN_SCL 7
#define OLED_OBROT U8G2_R0   // U8G2_R2 = obraz obrócony o 180°

// Dioda sygnalizacyjna (Super Mini: niebieska na GPIO8, świeci stanem niskim). -1 = nie używaj.
#define PIN_LED -1

// Moc nadawania. Część płytek C3 Super Mini ma słabą antenę i przy pełnej mocy gubi pakiety;
// 8,5 dBm w zupełności wystarcza w pokoju. Inne: WIFI_POWER_11dBm, WIFI_POWER_15dBm, WIFI_POWER_19_5dBm.
#define MOC_NADAWANIA WIFI_POWER_8_5dBm

// Czasy (ms)
#define CZAS_DLUGIEGO 600        // od tylu ms naciśnięcie jest „długie”
#define CZAS_KOMUNIKATU 1500     // jak długo ekran pokazuje wynik przed uśpieniem
#define CZAS_MENU 20000          // menu zamyka się po tylu ms bez naciśnięć
