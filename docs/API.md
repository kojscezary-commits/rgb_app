# API W0 używane przez aplikację

Bazą jest sekcja „API aplikacji” ze specyfikacji projektu. Poniżej to, co aplikacja wysyła i czego
oczekuje. Pozycje oznaczone **(rozszerzenie)** to propozycje z dokumentu „Oprogramowanie i aplikacja”,
które firmware W0 powinien dodać. Aplikacja działa bez nich, ale wtedy brakuje opisanych funkcji.

Połączenie: `ws://<adres W0>/ws`, JSON, bez autoryzacji. Po połączeniu aplikacja wysyła
`{"cmd":"get"}` i `{"cmd":"scenes"}`. Ponawianie co 1, 2, 4… s, najwyżej co 10 s.
Aplikacja łączy się tylko, gdy jest na ekranie.

## Komendy (aplikacja → W0)

| Komenda | Kiedy |
|---|---|
| `{"cmd":"set","zone":"biurko","on":true,"bri":800,"rgb":[255,140,40],"white":300,"cct":3000,"fade":400}` | Każda zmiana strefy. Aplikacja zawsze wysyła komplet pól. |
| `{"cmd":"set","zone":"all","on":false,"fade":1000}` | „Wszystko wł./wył.”, kafelek. |
| `{"cmd":"get"}` | Po połączeniu. |
| `{"cmd":"scenes"}` **(rozszerzenie)** | Po połączeniu – prośba o listę scen. |
| `{"cmd":"scene_save","id":"s1a2b3c4","name":"Film","zones":{"szafa":{"on":true,"bri":300,"rgb":[0,0,255],"white":0,"cct":4000}}}` **(rozszerzenie)** | Zapis sceny z aplikacji. `zones` zawiera tylko strefy objęte sceną; pozostałe scena zostawia bez zmian. |
| `{"cmd":"scene_delete","id":"s1a2b3c4"}` **(rozszerzenie)** | Usunięcie sceny. |
| `{"cmd":"scene_order","ids":["s1","s2","s3"]}` **(rozszerzenie)** | Nowa kolejność scen (ważna dla przycisku 2 pilota „następna scena”). |

Włączenie sceny aplikacja robi przez zwykłe komendy `set` dla każdej strefy sceny, więc działa
także z firmware, który nie zna scen.

## Zdarzenia (W0 → aplikacja)

```json
{"evt":"state",
 "api":1,
 "scene":"s1a2b3c4",
 "zones":{
   "biurko":{"on":true,"bri":800,"rgb":[255,140,40],"white":300,"cct":3000,"online":true},
   "szafa":{"on":false,"bri":500,"rgb":[0,0,255],"white":0,"cct":4000,"online":true},
   "lozko":{"on":false,"bri":200,"rgb":[255,60,0],"white":0,"cct":2700,"online":false}},
 "nodes":{
   "W0":{"rssi":-55,"fw":"1.0.0"},
   "W1":{"rssi":-61,"fw":"1.0.0","last_seen_s":3,"retries":0},
   "W2":{"rssi":-70,"fw":"1.0.0","last_seen_s":40,"retries":5}},
 "remote":{"battery_mv":3950,"last_seen_s":42}}
```

- `api`, `scene`, `nodes` – **(rozszerzenie)**. `scene` = id aktywnej sceny albo `null` po ręcznej zmianie.
- Brakujące pola strefy aplikacja bierze z poprzedniego stanu.

```json
{"evt":"scenes","scenes":[{"id":"s1a2b3c4","name":"Film","zones":{"szafa":{"on":true,"bri":300,"rgb":[0,0,255],"white":0,"cct":4000}}}]}
```

- **(rozszerzenie)** Lista scen w kolejności. Gdy W0 ją przyśle, zastępuje kopię zapisaną w telefonie.
  Do czasu obsługi w firmware sceny są trzymane tylko w telefonie.

```json
{"evt":"error","msg":"strefa szafa offline"}
```

## REST (kafelek i zapas)

- `GET /api/state` – to samo co zdarzenie `state` (pole `evt` opcjonalne).
- `POST /api/set` – treść jak komenda `set` (pole `cmd` może być, W0 może je pominąć).

Kafelek Szybkich ustawień używa REST, gdy aplikacja nie jest otwarta: odczyt stanu i jedna komenda
`set` dla `all`. Dlatego REST na W0 jest potrzebny do działania kafelka z ekranu blokady.

## Firmware W0

Firmware W0 (`firmware/w0_glowny`) obsługuje wszystkie rozszerzenia z tego pliku. Dodatkowo:
`nodes.W0.channel` (kanał Wi-Fi/ESP-NOW) oraz `scene_save` bez pola `zones`, które zapisuje bieżący stan
wszystkich stref (format ze specyfikacji). Pod adresem `http://<W0>/` jest prosta strona sterowania.
