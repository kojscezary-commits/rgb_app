# Światło – aplikacja Android do oświetlenia pokoju

Natywna aplikacja (Kotlin, Jetpack Compose) do sterowania taśmami RGBCCT w trzech strefach pokoju.
Aplikacja rozmawia tylko z węzłem **W0** (ESP32‑S3) w sieci domowej, przez WebSocket `ws://<adres W0>/ws`,
a w zapasie przez REST (`GET /api/state`, `POST /api/set`). Bez hasła.

| Strefa | Węzeł | Klucz w API |
|--------|-------|-------------|
| Biurko | W0 | `biurko` |
| Szafa  | W1 | `szafa` |
| Łóżko  | W2 | `lozko` |

## Co umie

- **Pokój** – stan połączenia, „Wszystko wł.” / „Wszystko wył.”, karta każdej strefy z przełącznikiem,
  suwakiem jasności i poświatą w kolorze światła, pasek scen. Strefa offline jest wyszarzona z czasem od utraty sygnału.
- **Strefa** – tryby Kolor / Biel / Kolor + biel, koło barw, szybkie kolory, jasność, domieszka bieli,
  temperatura 3000–6500 K i cztery gotowe odcienie. Zmiany idą na żywo (najwyżej co 50 ms).
- **Sceny** – tworzone przez Ciebie: „Dodaj scenę” → nazwa → ustaw każdą strefę dowolnie
  (lub zostaw ją bez zmian) → „Zapisz scenę”. Podgląd na żywo, edycja, usuwanie i zmiana kolejności.
- **Urządzenia** – online/offline węzłów W0–W2, sygnał i wersja firmware (gdy W0 je poda), bateria pilota.
- **Ustawienia** – adres W0, czasy płynnych przejść, dodanie kafelka.
- **Przyciski na ekranie blokady** – stałe powiadomienie „Światło” (jak w Apka.nowa):
  w zwiniętym widoku przycisk Wł./Wył. całości, po rozwinięciu pierwsze 4 sceny. Działa bez odblokowania.
  Wymaga zgody na powiadomienia; wyłączysz je w Ustawieniach aplikacji.
- **Kafelek „Światło” w Szybkich ustawieniach**
  - dotknięcie: przełącza całość (jak przycisk 1 pilota) – działa też **z ekranu blokady**,
  - przytrzymanie: okno z „Wszystko wł./wył.” i listą scen.

## Instalacja na telefonie

1. Wejdź w zakładkę **Actions** repozytorium, otwórz ostatni zielony przebieg „Android”
   i pobierz artefakt **swiatlo-apk** (zip z plikiem `swiatlo.apk`).
   Albo utwórz tag `v0.1.0` – wtedy APK pojawi się w zakładce **Releases** do pobrania prosto z telefonu.
2. Otwórz `swiatlo.apk` na telefonie i zezwól na instalację z tego źródła.
3. W aplikacji: **Ustawienia → Adres W0** – wpisz stały IP W0 (rezerwacja DHCP w routerze).
4. **Ustawienia → Dodaj kafelek** (Android 13+) albo ręcznie przez edycję Szybkich ustawień.

APK jest podpisane kluczem debug, więc kolejne wersje z CI instalują się jako aktualizacja tylko,
jeśli pochodzą z tej samej maszyny budującej. Gdy Android odmówi aktualizacji, odinstaluj starą wersję
(sceny są na W0, więc wrócą po połączeniu; jeśli firmware jeszcze ich nie obsługuje – zostaną utracone).

## Budowanie lokalnie

Android Studio (Ladybug lub nowsze) → *Open* → katalog repozytorium. Albo w terminalu:

```bash
./gradlew assembleDebug          # app/build/outputs/apk/debug/app-debug.apk
./gradlew testDebugUnitTest      # testy protokołu
```

## Struktura

```
app/src/main/java/pl/mat/swiatlo/
  data/   Model.kt (strefy, stan, sceny), Protocol.kt (JSON API W0),
          W0Connection.kt (WebSocket + ponawianie), W0Rest.kt, LightRepository.kt, Settings.kt
  ui/     MainActivity.kt (nawigacja), screens/ (ekrany), components/ (koło barw, suwaki, edytor strefy)
  tile/   LightTileService.kt (kafelek), ScenePickerActivity.kt (wybór scen)
```

API, którego oczekuje aplikacja (w tym rozszerzenia potrzebne firmware W0): [docs/API.md](docs/API.md).
