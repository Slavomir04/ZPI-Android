# GIMU – stan frontendu i sprawy dla zespołu (9.11.2026)

Ten plik zastępuje `uwagi-dla-zespolu-2026-11-07.md`: wszystko, co tam było i jest nadal aktualne, przeniesione jest tutaj.

**W skrócie**
- Trening działa od początku do końca na symulatorze i na emulatorze: wybór modułu, powtórzenia, pauzy, prędkość w m/s na żywo i w podsumowaniu, utrata połączenia w trakcie serii, ustawienia zaawansowane z podglądem.
- Na prawdziwym module sprawdzone jest tylko połączenie i strumień danych (90–98 Hz, 1–6 % strat). Testy ruchu czekają na uchwyty.
- **Pilne:** błąd RLS przy wysyłaniu EXERCISE blokuje całą synchronizację (Slavomir, niżej).
- **Do wykonania:** wszyscy na nowej wersji aplikacji, potem czyszczenie starych surowych próbek z DATA (Slavomir, niżej).

---

## 1. Co zrobiłem (Kierownik)

| Obszar | Co działa | Gdzie w kodzie |
|---|---|---|
| Symulator | Symulator zgodny z prawdziwym modułem: te same zakresy (±4 g, ±1000 °/s), zegar 32-bit, profile (symetria, asymetria, wolne tempo z pauzami, słaby zasięg, zerwanie połączenia na 4 s i na 30 s). Generator zna „prawdziwą” prędkość, więc testy porównują z nią wynik. | `data/simulation/` |
| Narzędzia | Nagrywanie surowych próbek do CSV (panel na ekranie Czujniki, tylko w debug). Błąd skanowania widoczny w UI. Flaga `VERBOSE_BLE_LOG` – tylko lokalnie, **nie commitujemy**. | `data/recording/`, `ui/deviceconnection/` |
| Wybór modułu | Przy kilku połączonych modułach wybór modułu pomiarowego: dotknięcie na liście, potrząśnięcie modułem albo przycisk (w symulatorze). Przy symetrii tak samo wskazuje się stronę. | `ui/exercise/setup/` (`ShakeDetector`) |
| Utrata połączenia | W serii: 10 s okna na powrót modułu, aplikacja sama próbuje łączyć, zegar serii nie staje. Po 10 s pyta „Czekaj dalej / Zakończ”. Przy dwóch modułach seria trwa na jednym, a symetria jest wstrzymana. Przerwy zapisują się w wyniku serii. | `ui/exercise/session/ConnectionWatchdog.kt` |
| Prędkość | Własny tracker prędkości (`IMotion`): kalibracja w bezruchu, orientacja z żyroskopu, odjęcie grawitacji, całkowanie, zerowanie w bezruchu (ZUPT), sam wraca po stanach UNRELIABLE i INTERRUPTED. Wszystkie parametry w jednej klasie. | `domain/module/modules/motion/velocity/` |
| Podgląd i podsumowania | Wskaźnik w m/s ze statusem (kalibracja / pomiar / niepewny). W podsumowaniu: szczyt i średnia prędkość w górę dla serii i dla każdego powtórzenia, wykres prędkości. | `ui/exercise/session/`, `ui/exercise/summary/`, `VelocityAnalysis.kt` |
| Ustawienia zaawansowane | 7 suwaków w szablonie: bezruch, start i koniec powtórzenia, limit niepewności prędkości. Ekran „Testuj ustawienia” z podglądem na żywo. Domyślne wartości = dotychczasowe stałe. | `domain/exercise/AdvancedTrackingSettings.kt`, `domain/module/AdvancedTrackingModules.kt`, `ui/exercise/advanced/` |
| Testy | ok. 190 testów JVM: moduły na danych z symulatora, tracker, watchdog, CSV, wybór modułu, ustawienia. | `app/src/test/` |

**Zmiany w modelu danych (zgodne wstecz – nowe pola mają wartości domyślne):**
- `ExerciseResult`:
  - `measuringDeviceId`,
  - w `SetRecord`: `connectionGaps`, `peakVelocityMs`, `meanConcentricVelocityMs`, `velocityTrace`,
  - w `RepRecord`: `peakVelocityMs`, `meanConcentricVelocityMs`.
- `TrackingSettingsStep.advanced` (w sekwencji szablonu): `null` = domyślne i wtedy nie trafia do JSON-a.
- ⚠️ `PowerSyncDataCodec` ma `ignoreUnknownKeys = false`. **Szablon ze zmienionymi ustawieniami zaawansowanymi albo wynik z polami prędkości nie wczyta się w buildzie sprzed tych zmian.** Każdy musi zrobić pull, zanim otworzy takie dane.

## 2. Jak to teraz działa (jedna minuta)

```
moduł (BMI270, ~100 Hz) ──BLE, pakiet 18 B──► BleSensorManager ─┐
symulator (debug) ──────────────────────────► CompositeSensorManager ─► imuDataFlow
                                                                       │
          ┌────────────────────────────────────────────────────────────┤
          ▼                                                            ▼
   ModuleService: bufor na moduł, co 1/60 s filtr        ViewModel treningu zbiera surowe
   dolnoprzepustowy (5 Hz akcel., 10 Hz żyro) →          próbki serii → po serii VelocityAnalysis
   moduły zarejestrowane na czas serii                   (prędkość z surowych danych)
          │                                                            │
          ▼                                                            ▼
   StateFlow stanów → UI na żywo                         ExerciseResult (JSON) + DATA (surowe)
                                                         → PowerSync (SQLite) → Supabase
```
- Moduły analizy rejestrują się **na początku serii** i wyrejestrowują na jej końcu.
- Powtórzenia i pauzy wykrywamy z przyspieszenia ruchu |‖a‖ − g| (progi z histerezą), a prędkość liczy tracker.
- Wykresy w aplikacji rysują się ze śladów zapisanych w `result`. **DATA (surowe próbki) to dziś tylko archiwum.**

---

## 3. Do zrobienia – kto i co

### Slavomir – dane

1. **PILNE: RLS 42501 przy wysyłaniu EXERCISE blokuje całą kolejkę synchronizacji.**
   - **Objaw:** `new row violates row-level security policy for table "EXERCISE"`. `uploadData` rzuca wyjątek bez `transaction.complete()`, PowerSync ponawia tę samą transakcję w nieskończoność i **nic późniejszego nie trafia do Supabase**.
   - **Prawdopodobna przyczyna:** `exercise_insert_own` wymaga `template.user_id = auth.uid()`, a trenować można też z szablonu udostępnionego (`user_id IS NULL`) albo z szablonu, który jeszcze nie dotarł na serwer.
   - **Do decyzji:**
     - polityki EXERCISE i DATA dopuszczają `template.user_id IS NULL`, **albo**
     - aplikacja przed treningiem z szablonu udostępnionego robi jego kopię.
   - **Niezależnie od decyzji:** w `uploadData` błędy nie do naprawienia (kody `22…`, `23…`, `42501`) logować i odrzucać (`transaction.complete(null)`). Błędy sieci rzucać dalej, żeby PowerSync ponowił.
2. **DATA: punkty wykresów zamiast surowych próbek (zrobione po stronie aplikacji, bez zmian w schemacie).**
   - Zasada: `EXERCISE.result` = agregaty (serie, powtórzenia, ciężar, pauzy, prędkości), `DATA` = dane do wykresów.
     Surowych próbek nie zapisujemy.
   - W **`DATA.imu_samples`** aplikacja zapisuje teraz obiekt JSON `ExerciseCharts` (uproszczone przebiegi serii,
     algorytm RDP – kilkaset punktów na serię, kilka kB). Nazwa kolumny została historyczna; `chart_settings` bez zmian.
     Ślady wykresów zniknęły też z `result`.
   - **Bez migracji schematu.** Starsze wiersze z tablicą próbek aplikacja czyta jako „brak wykresów” (wykresy z `result`).
   - **Wszyscy muszą przejść na nową wersję** – starszy build nie odczyta nowego formatu `imu_samples`
     (np. `getById`) i dalej zapisywałby surowe próbki.
   - Potem jednorazowo: `database/migracje/2026-11-15_data_usun_surowe_probki.sql` (usuwa stare próbki, nieodwracalne).
   - Po stronie danych zmieniłem: `DataEntity` (pole `chartData` → kolumna `imu_samples`), `PowerSyncDataCodec`,
     `ExerciseData` (bez `imuSamples`, z `charts`), nowe `observeCharts(exerciseId)` i testy instrumentalne DATA
     (`PowerSyncExerciseRepositoryIntegrationTest`, `PowerSyncRepositoryObservationTest`). Rzuć okiem, czy pasuje.
3. **`ImuData.accelRangeRaw` / `gyroRangeRaw` bez wartości domyślnych.** Stare surowe próbki się nie zdeserializują. Proponuję domyślnie `-1` = „zakres nieznany” (moduły już takie odrzucają).
4. **Dwie paginacje** (`Page<T>` i `ExerciseHistoryPage`). `observeSearch` dla ćwiczeń ciągnie pełne DATA, więc nie nadaje się do list. Do ujednolicenia, np. `observeHistorySearch(): Page<List<ExerciseHistoryItem>>`.

### Bartek – BLE i firmware

1. **Paczkowanie kilku pomiarów w pakiecie:** **każdy pomiar musi mieć własny czas** (czas pierwszego pomiaru + stały odstęp wystarczy). Tracker prędkości całkuje po czasie.
   - Pomiary z jednego pakietu dostaną w aplikacji ten sam czas odbioru. Moduły Sławka (`BMI270DeadLiftRepCounter`, `BMI270LinearVerticalPhaseDetector`) odrzucą wtedy wszystkie poza pierwszym.
   - Mój tracker i moje moduły porządkują już po zegarze modułu, więc są na to gotowe.
   - Pole `refreshHz` zmieni znaczenie. `RefreshRateController` dziś wymusza 100 i trzeba go wtedy dostosować.
2. **`main.c` (WIP) się nie skompiluje / zapisze poza bufor:**
   - zła deklaracja tablicy `imuData`;
   - cykliczny `MAX_READS_PER_FRAME`;
   - `HexDigit` vs `CharToHexDigit` (do tego `c - 'a'` dla wielkich liter);
   - `negotiatedMtu` bez `plex.`;
   - `imuDataCursor` przesuwa się o bajt, a nie o pomiar, i nie zeruje się po wysłaniu;
   - lepiej wysyłać tylko faktycznie zebrane pomiary (licznik w nagłówku).
   - **Do testów na razie flashujemy `main.c` z `23db359` (= `main_doxygen.c`, pakiet 18 B).**
3. **Kolejka operacji GATT.** Android wykonuje jedną operację naraz, więc zapis RATE i przyszłe przełączanie powiadomień będą się gubić.
4. **Między seriami wyłączać powiadomienia DATA** (zapis CCCD), w serii włączać. Bez zmian w firmware, oszczędza baterię i telefon. Wymaga kolejki z pkt 3.
5. **`Log.d` z hexem dla każdego pakietu** w `onCharacteristicChanged` to ok. 200 wywołań/s w wątku BLE. Do usunięcia albo pod `BuildConfig.DEBUG`. `setRefreshRate` w `connect()` nic nie robi (usługi GATT jeszcze nie wykryte).
6. **Przycisk na module:** aplikacja ma `IDeviceButtonEvents` (wybór modułu / strony przyciskiem), działa tylko w symulatorze. Najlepiej osobna charakterystyka Notify.
7. **I2C:** niepełny odczyt (< 12 B) wysyła częściowo stare dane. Odrzucić pomiar albo oznaczyć go flagą.
8. Dla wiadomości: moduł sam nie łączy się ponownie. Aplikacja robi to w serii (watchdog), więc nic po stronie firmware nie trzeba.

### Sławek – moduły IMU

1. **Motion tracker przejąłem:** `VelocityMotionModule` implementuje Twój `IMotion`, interfejs bez zmian. `Bmi270MotionModule` / `InertialTracker` nie są używane, a nic ich nie usuwa.
2. **Do ustalenia:** czy Twoje `repcounter`, `phase` i `tilt` mają zastąpić nasze moduły (dziś trening używa naszych: liczą też pauzy, czasy powtórzeń i dane do wykresów).
   - Najbardziej przydałby się **`tilt` do symetrii**. Potrzebny jest wtedy krok kalibracji (wypoziomowana sztanga) na ekranie przygotowania i konfiguracja montażu.
   - **Symetria jest dziś atrapą** (`TestSymmetryModule`, oznaczona „TEST” w UI). Kontrakt to `ISymmetryModuleFactory`.
3. **`ImuLowPassFilter` działa globalnie na wszystkie moduły.** `ModuleService` podaje próbki z `PriorityQueue.toList()`, czyli nieposortowane. Przy kolejności kopca filtr pomija próbki „cofnięte w czasie”, więc trzeba je posortować przed filtrem. Plik leży w `filters/`, a ma pakiet `domain.module`.
4. `InertialConfiguration` opisuje błędy dla ±8 g i 200 Hz, a firmware ma ±4 g, ±1000 °/s i realnie ~66–98 Hz.

### Mateusz – UI / historia

- `HistoryViewModel` przy każdym „załaduj więcej” odtwarza N obserwowanych zapytań (`combine` N stron). Przy długiej historii warto przejść na jedno zapytanie z rosnącym limitem. Nic pilnego.

### Wszyscy

- `BleSensorManager.kt` u Kierownika ma lokalną zmianę (flaga logów) – nie jest i nie będzie commitowana.
- Narzędzia deweloperskie (symulator, nagrywanie) są tylko w debug. Wyłączenie: `ENABLE_SIMULATED_GIMU=false` w `local.properties`.
- Zasada zgodności danych: **nowe pola tylko z wartością domyślną, starych nie usuwamy** (bo `ignoreUnknownKeys = false`).

---

## 4. Co jeszcze zostało (frontend)

| Co | Zależy od |
|---|---|
| Testy na telefonie z prawdziwym modułem (wybór modułu, rozłączenie, prędkość) | uchwyty |
| Nagrania wzorcowe (instrukcja: `instrukcja-nagrywania-probek.md`) → testy regresji trackera na prawdziwych danych → strojenie domyślnych progów | uchwyty |
| Format binarny DATA + podział na serie | decyzja Slavomira (pkt 2) |
| Odtwarzanie nagranej serii w „Testuj ustawienia” | format DATA albo pliki CSV z nagrań (da się zrobić bez Slavomira) |
| Upraszczanie śladów wykresów (RDP) | opcjonalnie, dopiero gdy `result` urośnie |
| Prawdziwa symetria (tilt albo algorytm Sławka) | Sławek |
