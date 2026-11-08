# Uwagi dla zespołu – przegląd zmian z 7.11.2026

Spisane przy przeglądzie `frontend` (stan po `9cc10cd`) i firmware (`master`, `18f588b`).
Te rzeczy **nie** są w zakresie bieżącej pracy nad MVP frontendu. Zostawiamy je do omówienia.

---

## Bartek – BLE i firmware

### 1. Paczkowanie kilku pomiarów w jednym pakiecie a znaczniki czasu
Plan: ok. 50 pakietów/s, w każdym kilka pomiarów, czyli łącznie ok. 100 pomiarów/s.

- **Każdy pomiar w pakiecie musi mieć własny czas.** Wystarczy czas pierwszego pomiaru i stały odstęp, albo przesunięcie dla każdego pomiaru.
  W wersji WIP (`main.c`) jest jeden `timestampUs` na cały pakiet. Wtedy aplikacja nie odtworzy, kiedy powstał każdy pomiar, a moduł prędkości całkuje po czasie, więc tego potrzebuje.
- Po stronie aplikacji wszystkie pomiary z jednego pakietu dostaną **ten sam `receptionTimestampUs`**.
  Moduły `BMI270DeadLiftRepCounter` i `BMI270LinearVerticalPhaseDetector` odrzucają próbkę, gdy
  `receptionTimestampUs <= previous.receptionTimestampUs`. **Przy paczkowaniu odrzucą wszystkie pomiary z pakietu poza pierwszym.**
  Porządkować i usuwać duplikaty trzeba po `controllerTimestampUs` (z obsługą przepełnienia 32-bit).
- Pole `refreshHz` zmieni znaczenie (`readsPerFrame`). `RefreshRateController` w aplikacji wymusza dziś `refreshHz == 100`
  i wysyła komendę RATE, dopóki moduł nie zgłosi 100. Po zmianie firmware trzeba go dostosować, bo inaczej będzie zapisywał 100 jako „pomiarów na pakiet”.

### 2. `main.c` (WIP) w obecnej postaci się nie skompiluje / ma błędy
- `struct imu_data[MAX_READS_PER_FRAME] imuData;` – w C/C++ powinno być `struct imu_data imuData[MAX_READS_PER_FRAME];`.
- `MAX_READS_PER_FRAME` jest liczone z `sizeof(struct data_packet)`, a ta struktura sama go używa (zależność cykliczna).
  Lepiej liczyć to z rozmiaru nagłówka i `sizeof(struct imu_data)`.
- `GetConnectionHandle` wywołuje `HexDigit`, a funkcja nazywa się `CharToHexDigit`. Ta zwraca też złą wartość dla wielkich liter (`c - 'a'` zamiast `c - 'A'`).
- `plex_UpdateConnectionMtu`: `negotiatedMtu` bez `plex.`, a `maxNotificationBytes` zawsze wychodzi `BLE_DEFAULT_MTU - 3`, niezależnie od wynegocjowanego MTU.
- `imuDataCursor` przesuwa wskaźnik o 1 **bajt** (a nie o jeden pomiar) i nigdy się nie zeruje po wysłaniu, więc po chwili zapisuje poza bufor.
- Po wysłaniu pakietu warto wysyłać tylko faktycznie zebrane pomiary (licznik w nagłówku), a nie zawsze pełną tablicę.

### 3. Aplikacja – `BleSensorManager`
- `Log.d` z formatowaniem hex **dla każdego pakietu** (blok „kod testujący”) to ok. 200 wywołań/s przy 2 modułach w wątku callbacków BLE.
  Lokalnie wyłączamy go flagą `VERBOSE_BLE_LOG = false`, ale nie commitujemy tego. Do decyzji, czy usunąć na stałe.
- `setRefreshRate(deviceId, 100)` w `connect()` nic nie robi: usługi GATT nie są jeszcze wykryte. Częstotliwość ustawia i tak `RefreshRateController`.
- Brak kolejki operacji GATT. Android wykonuje jedną operację naraz, więc zapis RATE i np. przyszłe włączanie/wyłączanie powiadomień (CCCD) będą się wzajemnie gubić.
  Kolejka przyda się przy każdej kolejnej komendzie do modułu.
- Pomysł na później: między seriami **wyłączać powiadomienia DATA** (zapis CCCD), a w serii je włączać. To nie wymaga zmian w firmware i nie zależy od formatu pakietu.

### 4. Przycisk na module
Aplikacja ma interfejs `IDeviceButtonEvents` (przypisanie lewy/prawy przyciskiem), ale firmware nie ma charakterystyki przycisku.
Dziś działa to tylko w symulatorze. Jeśli przycisk ma być, najlepiej jako **osobna charakterystyka Notify**, niezależna od DATA.

### 5. Odczyt I2C
Udokumentowane już w `main_doxygen.c`: niepełny odczyt (`Wire.requestFrom` < 12 B) wysyła częściowo stare dane.
Warto odrzucić taki pomiar albo oznaczyć go flagą.

---

## Sławek – moduły IMU

- Zakresy w pakiecie to surowe kody rejestrów BMI270. Firmware ustawia **±4 g i ±1000 °/s (`0x11`)**.
  `InertialConfiguration` opisuje błędy dla ±8 g i ODR 200 Hz. Do weryfikacji przy strojeniu.
- `ImuLowPassFilter` jest wpięty globalnie w `ModuleService`, więc działa na **wszystkie** moduły, także frontendowe.
  `ModuleService` przekazuje próbki z `PriorityQueue.toList()`, czyli w kolejności kopca, nie posortowane. Filtr pomija próbki „cofnięte w czasie” bez filtrowania.
- `ImuLowPassFilter` leży w `domain/module/filters/`, a ma pakiet `domain.module`.
- Motion tracker (`IMotion`) przejmuje Kierownik (ZUPT, parametry, odzyskiwanie po `UNRELIABLE`/`INTERRUPTED`). Interfejs zostaje.

---

## Slavomir – dane

### PILNE: błąd RLS przy wysyłaniu EXERCISE blokuje całą synchronizację
W logcat (emulator, 7.11):
```
PowerSync E Error uploading crud: new row violates row-level security policy for table "EXERCISE"  Code: 42501
```
- **Skutek:** `ZpiSupabaseConnector.uploadData` przy błędzie rzuca wyjątek i nie wywołuje `transaction.complete()`.
  PowerSync ponawia wtedy tę samą transakcję w nieskończoność, a **wszystkie późniejsze zmiany lokalne (kolejne treningi, szablony) nigdy nie trafią do Supabase**.
- **Prawdopodobna przyczyna:** polityka `exercise_insert_own` wymaga, żeby szablon należał do użytkownika (`template.user_id = auth.uid()`),
  a `exercise_template_select_own` pozwala widzieć i uruchamiać także szablony udostępnione (`user_id IS NULL`). Trening z szablonu udostępnionego
  (albo z szablonu, który jeszcze nie dotarł na serwer / należy do innego konta) zostanie odrzucony. Do potwierdzenia: `user_id` szablonu, z którego zrobiono ten trening.
- **Do decyzji:**
  1. polityki `EXERCISE` (insert/select/update/delete) i `DATA` dopuszczają `template.user_id IS NULL`, **albo**
  2. aplikacja przed startem treningu z szablonu udostępnionego robi jego kopię użytkownika.
- **Niezależnie od tego** – obsługa błędów nie do naprawienia w `uploadData` (wzorzec z dokumentacji PowerSync): dla kodów Postgresa
  z klasy `22…`, `23…` i `42501` zalogować i **odrzucić** wpis (`transaction.complete(null)`), żeby nie blokował kolejki; błędy sieci itp. – rzucać dalej (ponowienie).

- `ImuData.accelRangeRaw` i `gyroRangeRaw` nie mają wartości domyślnych, więc surowe próbki zapisane przed zmianą się nie zdeserializują
  (`ignoreUnknownKeys = false`, brak pól). Proponujemy domyślnie `-1` = „zakres nieznany”. Moduły już odrzucają wartości spoza zakresu.
- Dwie paginacje: `Page<T>` (`search`/`observeSearch`) i `ExerciseHistoryPage` (lekka historia).
  `observeSearch` dla ćwiczeń dociąga pełne DATA z surowymi próbkami, więc do list się nie nadaje. Do ujednolicenia, np. `observeHistorySearch(): Page<List<ExerciseHistoryItem>>`.
- **Rozmiar DATA**: próbka w JSON ma ok. 234 B, co przy 2 modułach × 100 Hz daje ok. 2,8 MB na minutę ruchu, w jednym wierszu synchronizowanym przez PowerSync.
  Do rozmowy: format binarny (ok. 20 B/próbkę), podział na serie, czy DATA ma iść do chmury.
  Wykresy w aplikacji **nie** korzystają z DATA (rysują się ze śladów w `result`), więc DATA to dziś archiwum do ponownej analizy.
