# Firmware prototypu – W0, W1, W2 i pilot

Trzy programy pod Arduino IDE (rdzeń **esp32 3.x**, sprawdzone na 3.3.13) i jedna wspólna biblioteka.

| Folder | Płytka | Wybór w Arduino IDE | Rola |
|---|---|---|---|
| `w0_glowny/` | ESP32-S3 (W0, biurko) | ESP32S3 Dev Module | Wi-Fi, API aplikacji, bramka ESP-NOW, własna taśma |
| `strefa_w12/` | 2× ESP32 (W1 szafa, W2 łóżko); zastępczo ESP32-C3 | ESP32 Dev Module (C3: ESP32C3 Dev Module) | taśma strefy, rozkazy od W0 przez ESP-NOW |
| `pilot/` | ESP32-C3 Super Mini | ESP32C3 Dev Module, USB CDC On Boot: Enabled | deep sleep, 2 przyciski, OLED z menu |
| `libraries/Swiatlo/` | – | – | protokół ESP-NOW, model koloru, płynne przejścia, LEDC |

## 1. Przygotowanie Arduino IDE (raz)

1. Rdzeń: *Narzędzia → Płytka → Menedżer płytek* → „esp32” (Espressif) w wersji **3.x**.
2. Biblioteki z *Szkic → Dołącz bibliotekę → Zarządzaj bibliotekami*:
   - „ESP Async WebServer” (autor ESP32Async) – doinstaluje „Async TCP”,
   - „ArduinoJson” (Benoit Blanchon), wersja 7,
   - „U8g2” (oliver) – tylko dla pilota.
3. Biblioteka projektu: skopiuj folder `libraries/Swiatlo` do `Dokumenty/Arduino/libraries/`
   (albo spakuj go do ZIP i dodaj przez *Szkic → Dołącz bibliotekę → Dodaj bibliotekę .ZIP*).
   Po każdej zmianie w `Swiatlo` skopiuj go ponownie.

## 2. Ustawienia przed wgraniem

Każdy szkic ma swój plik `ustawienia.h` (druga zakładka w Arduino IDE).

- **W0** (`w0_glowny/ustawienia.h`): `WIFI_SSID`, `WIFI_PASS`. Piny taśmy dobierają się same:
  ESP32-S3 → 4, 5, 6, 7, 15; zwykłe ESP32 → 32, 33, 25, 26, 27.
- **W1/W2** (`strefa_w12/ustawienia.h`): te same `WIFI_SSID` i `WIFI_PASS` oraz
  **`STREFA 1` dla szafy, `STREFA 2` dla łóżka** – zmień przed wgraniem drugiej płytki.
  Piny taśmy dobierają się same: zwykłe ESP32 → 32, 33, 25, 26, 27.
- **W1/W2 na ESP32-C3 Super Mini** (zastępczo, np. do testów zamiast spalonego ESP32): ten sam szkic,
  w Arduino IDE *Płytka: ESP32C3 Dev Module* i *USB CDC On Boot: Enabled* (bez tego monitor portu
  przez USB jest pusty). Piny taśmy:

  | Kanał | R | G | B | WW | CW |
  |---|---|---|---|---|---|
  | Pin C3 | GPIO3 | GPIO4 | GPIO5 | GPIO6 | GPIO7 |

  Nie używaj GPIO2, 8, 9 (piny rozruchowe, na GPIO8 jest dioda płytki) ani GPIO18/19 (USB).
  Bramki MOSFET-ów jak przy ESP32: rezystor szeregowy i rezystor do GND, żeby taśma nie błyskała przy starcie.
  C3 zasilaj z przetwornicy 5 V (pin 5V) albo z USB, nigdy z 24 V.
  Na C3 szkic sam ogranicza moc nadawania do 8,5 dBm (płytka Super Mini przy pełnej mocy często nie łączy się
  z Wi-Fi). Inną moc ustawisz w `ustawienia.h`, np. `#define MOC_NADAWANIA WIFI_POWER_11dBm`.
- Gdy W1/W2 nie połączy się z Wi-Fi, nie skacze po kanałach: znajduje kanał sieci (czyli kanał W0),
  trzyma na nim ESP-NOW i co 30 s próbuje połączyć się ponownie. Sprawdzone na rdzeniu 3.3.13 i 4.0.0.
- **Pilot** (`pilot/ustawienia.h`): piny są ustawione tak:

  | Co | Pin C3 |
  |---|---|
  | Przycisk 1 (⏻) do GND | GPIO3 |
  | Przycisk 2 (▶) do GND | GPIO4 |
  | Dzielnik baterii 2 × 1 MΩ + 100 nF | GPIO0 |
  | OLED SDA / SCL | GPIO6 / GPIO7 |

  Zasilanie OLED-a z 3,3 V. Do przycisków wystarczy wewnętrzne podciąganie, a zewnętrzne 100 kΩ do 3,3 V
  jest pewniejsze.

Router (albo hotspot) musi nadawać na **2,4 GHz**. Stały kanał w routerze (1, 6 lub 11) upraszcza sprawę,
ale nie jest konieczny: W1 i W2 idą za routerem, a pilot sam znajduje kanał.

## 3. Kolejność uruchomienia

1. Wgraj **W0** i otwórz monitor portu (115200, „Nowa linia”). Zobaczysz adres IP i kanał Wi-Fi.
   Pod adresem `http://<IP W0>/` jest prosta strona sterowania (do testów bez aplikacji).
2. Wgraj **W1** (`STREFA 1`) i **W2** (`STREFA 2`). Same zgłoszą się do W0 (komunikat `HELLO` w logu W0).
   W monitorze W0 komenda `wezly` pokazuje ich stan, MAC, sygnał i liczbę ponowień.
3. Wgraj **pilota**. Po wgraniu albo włożeniu baterii sam szuka W0 i pokazuje „Połączono, kanał X”.
4. W aplikacji wpisz w Ustawieniach adres IP W0 (najlepiej stały, z rezerwacji DHCP w routerze).

Po wgraniu kablem kolejne wersje W0, W1 i W2 możesz wgrywać przez Wi-Fi: *Narzędzia → Port* →
`swiatlo`, `swiatlo-szafa` albo `swiatlo-lozko`, hasło `123456`.

## 4. Test na stole (etap 2 ze specyfikacji)

W monitorze portu W0 wpisujesz komendy w tym samym formacie co aplikacja, np.:

```
{"cmd":"set","zone":"szafa","on":true,"bri":600,"rgb":[255,0,0],"white":0}
{"cmd":"set","zone":"all","on":false,"fade":1000}
```

Inne komendy W0: `status` (pełny stan w JSON), `wezly`, `zapomnij` (czyści zapamiętane MAC W1/W2).
Komendy W1/W2: `status` (stan i wypełnienia PWM), `mac`.

Odłącz zasilanie W1: W0 oznaczy szafę jako offline po 35 s bez heartbeatu albo od razu, gdy wyśle do niej
komendę i nie dostanie potwierdzenia (4 próby co 100 ms). Po ponownym włączeniu W1 sam się zgłosi i dostanie aktualny stan.

## 5. Pilot

- **Przycisk 1** krótko: przełącz całość (coś świeci → gaśnie wszystko; nic → wraca to, co świeciło).
  Długo: scena o nazwie **„Sen”** (utwórz ją w aplikacji). Bez takiej sceny gasi wszystko powoli (3 s).
- **Przycisk 2** krótko: następna scena (w kolejności z aplikacji). **Długo: menu.**
- W menu: 1 krótko = w górę, 2 krótko = w dół, **2 długo = wybierz**, **1 długo = wstecz**.
  Menu: Sceny, Strefy (włącz/wyłącz, jasność ±10%), Wszystko wł., Wszystko wył., Info, Zamknij.
  Po 20 s bez naciśnięć pilot sam zasypia.
- Przed snem pilot gasi ekran (SSD1306 w uśpieniu ok. 5–10 µA). Prąd w uśpieniu warto zmierzyć
  po złożeniu.

## Co działa jak w specyfikacji, a co dodane

- Ramki ESP-NOW (`protokol.h`): SET, ACK, STATE, HELLO, REMOTE jak w specyfikacji, wersja protokołu 1.
  Dodane: HELLO_ACK (W0 odpowiada na zgłoszenie), INFO, QUERY, SCENES i ACTION (menu pilota).
  Każda zmiana w `protokol.h` = wgranie wszystkich czterech płytek.
- Adresy MAC nie trzeba wpisywać: W1, W2 i pilot zgłaszają się HELLO, a W0 zapisuje MAC w pamięci.
- Sceny W0 trzyma w pliku `/sceny.json` (LittleFS), stan stref w NVS (zapis 5 s po ostatniej zmianie).
- Jeśli ciepła i zimna biel świecą odwrotnie, zamień w `ustawienia.h` dwa ostatnie piny (WW i CW).
