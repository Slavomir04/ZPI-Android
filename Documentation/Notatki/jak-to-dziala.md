# GIMU – jak to działa (całość, do wytłumaczenia)

Kolejność jest taka jak droga danych: czujnik → telefon → analiza → ekran → baza.
Na końcu: ograniczenia i pytania, które mogą paść, z krótkimi odpowiedziami.

---

## 0. W jednym akapicie

Na sztandze jest moduł z czujnikiem ruchu (akcelerometr + żyroskop). Ok. 100 razy na sekundę wysyła przez Bluetooth surowy pomiar. Aplikacja zbiera te pomiary i przepuszcza przez „moduły analizy”, które na żywo liczą:
- powtórzenia,
- pauzy,
- przyspieszenie,
- prędkość sztangi,
- (z dwoma modułami) symetrię lewa/prawa.

Po serii zapisuje wynik (serie, powtórzenia, prędkości, przerwy) i surowe dane. Wszystko trafia do lokalnej bazy na telefonie, a PowerSync synchronizuje ją z Supabase (Postgres) w chmurze.

---

## 1. Sprzęt i firmware

- **Płytka:** Seeed XIAO nRF52840 (mikrokontroler z Bluetooth Low Energy) + **BMI270** (IMU: 3-osiowy akcelerometr i 3-osiowy żyroskop), połączone przez I2C.
- **Zakresy:** akcelerometr ±4 g, żyroskop ±1000 °/s. Czujnik zwraca liczby całkowite (`i16`, „LSB”). Na jednostki fizyczne przelicza aplikacja:
  - ±4 g → 8192 LSB na 1 g,
  - ±1000 °/s → 32,768 LSB na 1 °/s.
- **Pakiet BLE (18 B):**

  | Bajty | Co |
  |---|---|
  | 4 | czas modułu w µs (`micros()`, 32 bit, przekręca się co ~71,6 min) |
  | 1 | częstotliwość (Hz) |
  | 1 | zakresy (dwa kody po 4 bity, np. `0x11`) |
  | 12 | 6 × `i16`: ax, ay, az, gx, gy, gz |

- **Usługa BLE z dwiema charakterystykami:**
  - **DATA** (Notify): moduł sam wysyła pakiety;
  - **RATE** (Write): aplikacja ustawia częstotliwość.

  Moduł startuje na 10 Hz, a aplikacja przestawia go na 100 Hz (`RefreshRateController`). Realnie dochodzi 66–98 Hz, bo ogranicza to interwał połączenia BLE (pakiet co 7,5–15 ms).
- **Moduł sam nie wznawia połączenia** – po zerwaniu musi to zrobić telefon.

## 2. Bluetooth w aplikacji

- **`BleSensorManager`**:
  - skanuje i łączy;
  - włącza powiadomienia DATA;
  - parsuje pakiet do `ImuData` i dokleja czas odbioru telefonu.

  Wynik idzie strumieniem `imuDataFlow`, a stany połączeń przez `connectionStatesFlow`.
- **`CompositeSensorManager`** łączy prawdziwy BLE z **symulatorem** (tylko build debug). Reszta aplikacji nie wie, skąd są dane.
- **Dwa zegary w każdej próbce:**
  - **zegar modułu** – dokładny, właściwy do liczenia fizyki (odstępy między pomiarami);
  - **zegar telefonu** – kiedy pakiet doszedł, z opóźnieniami BLE.

  Prędkość liczymy po zegarze modułu.
- **Ekran Czujniki:** diagnostyka (faktyczne Hz, % utraconych pakietów), a w debug panel nagrywania surowych próbek do CSV.

## 3. Symulator

- `SimulatedMotionGenerator` generuje ruch fizycznie: wysokość sztangi w czasie → prędkość → przyspieszenie + grawitacja → wartości surowe jak z BMI270, z szumem i zegarem 32-bit.
- Zna „prawdę” (prawdziwą prędkość), więc testy sprawdzają, czy tracker ją odtwarza (np. średnia prędkość w górę 0,81 m/s).
- Profile: równe tempo, asymetria, wolne tempo z pauzami, słaby zasięg, zerwanie połączenia na 4 s albo 30 s.

## 4. ModuleService – „silnik” analizy

- Bufor na każdy moduł (kolejka posortowana po zegarze modułu, do 64 próbek).
- **60 razy na sekundę** zabiera zebrane próbki, przepuszcza je przez **filtr dolnoprzepustowy** (`ImuLowPassFilter`: 5 Hz dla przyspieszeń, 10 Hz dla żyroskopu – wycina drgania i szum) i podaje każdemu zarejestrowanemu modułowi te urządzenia, które ma w swoich „trasach”.
- Moduł analizy to `IModule<ImuData, Stan>` z metodami `update(próbki) → stan`, `getState()` i `reset()`. Rejestruje się go z identyfikatorem i dostaje `StateFlow` stanu, który obserwuje UI.
- Moduły są rejestrowane **na czas serii**. Rejestracja z tym samym id podmienia moduł i resetuje jego stan (z tego korzysta „Testuj ustawienia”).

## 5. Moduły analizy – co liczą i jak

### 5.1 Sygnał ruchu (wspólna podstawa)
`MotionSignal` = **|‖a‖ − g|**. To długość wektora przyspieszenia minus grawitacja, wygładzona.
- **Dlaczego długość wektora:** nie zależy od tego, jak moduł jest obrócony. Nie trzeba znać montażu.
- **W bezruchu ≈ 0, w ruchu > 0.** To jedna liczba „jak mocno się rusza”.
- **Samokalibracja:** zamiast ufać zakresowi z firmware, sygnał uznaje za 1 g medianę długości wektora z ostatnich ~2 s. W bezruchu to grawitacja, a w powtórzeniach przyspieszenia w górę i w dół się znoszą.

### 5.2 Powtórzenia i pauzy z faz silnika Sławka (`PhaseMovementModule`)
Od 16.11 powtórzenia i pauzy w treningu wynikają z faz ruchu, które wystawia silnik Sławka przez interfejs
`IPhaseDetectorModule`: bezruch (REST), ruch w górę (OUTBOUND), ruch w dół (RETURN).
- **Kalibracja:** na koniec 5 s bezruchu przed serią aplikacja woła `calibrate()` z interfejsu.
- **Powtórzenie = pełny cykl**, np. pauza (góra) → w dół → pauza (dół) → w górę → pauza (góra). Kierunek startu
  nie ma znaczenia, więc działa i dla przysiadu (start w górze), i dla martwego ciągu (start na dole).
- **Pauza = bezruch na dole ≥ 1 s** (REST po ruchu w dół). Zatrzymanie w górze i ustawianie się przed serią się nie liczą.
- **Prędkość:** z przyspieszenia (tracker z 5.7), a ZUPT – zerowanie prędkości – przy wejściu silnika w REST,
  na żywo i w analizie po serii.
- Silnik zgłasza fazę z opóźnieniem kilku próbek (HMM patrzy w przód), więc licznik rośnie chwilę po końcu ruchu.

### 5.3 Dawny licznik powtórzeń (`RepCounterModule`) – już nie w treningu
To histereza z dwoma progami:
1. Sygnał > **próg startu ruchu** (2,0 m/s²) → zaczyna się ruch.
2. Sygnał < **tolerancja bezruchu** (0,6 m/s²) przez **0,25 s** → ruch się skończył.
3. Ruch trwał ≥ **0,4 s** → to jest powtórzenie. Krótszy zryw (poprawienie chwytu) się nie liczy.

Dwa różne progi zapobiegają „miganiu” licznika, gdy sygnał oscyluje koło jednej wartości.

### 5.4 Dawny detektor pauz (`PauseModule`) – już nie w treningu
- Po pierwszym ruchu: sygnał < tolerancji bezruchu przez **≥ 1 s** = pauza.
- Przy dwóch modułach oba muszą stać.
- Liczy czas bieżącej, ostatniej i najdłuższej pauzy oraz listę pauz.

### 5.5 Dynamika (`DynamicsModule`, `SideDynamicsModule`)
Bieżące i szczytowe przyspieszenie, przy symetrii osobno dla lewej i prawej strony.

### 5.6 Symetria
- Dziś **atrapa** (`TestSymmetryModule`, oznaczona „TEST”): stosunek szczytów przyspieszenia lewej i prawej strony w każdym powtórzeniu.
- Docelowy algorytm robi Sławek, a kontraktem jest `ISymmetryModuleFactory`.

### 5.7 Prędkość (`VelocityMotionModule`) – najtrudniejsza część
**Idea:** prędkość = całka z przyspieszenia (suma „przyspieszenie × czas” po kolejnych próbkach). Problem w tym, że akcelerometr mierzy **przyspieszenie + grawitację**, w osiach samego modułu, który się obraca.

**Kroki:**
1. **Kalibracja (`INITIALIZING`), 0,5 s bezruchu:**
   - kierunek grawitacji = „dół”;
   - średni odczyt żyroskopu = jego dryf (w bezruchu powinien być 0).
2. **Orientacja:** w każdej próbce obracamy orientację modułu o to, co pokazał żyroskop (kwaterniony). Dzięki temu wiemy, gdzie jest „góra”, nawet gdy moduł się przechyla.
3. **Odjęcie grawitacji:** przyspieszenie obracamy do układu „góra–poziom” i odejmujemy 9,81 m/s² w pionie. Zostaje przyspieszenie liniowe.
4. **Całkowanie** (metoda trapezów) daje prędkość. `velZ` to prędkość pionowa, w górę dodatnia (`TRACKING`).
5. **ZUPT (zero-velocity update):** gdy sztanga stoi (przyspieszenie ≈ g i brak obrotu przez 0,2 s), prędkość = 0 (`STATIONARY`).
   - Przy okazji poprawiamy przechył i dryf żyroskopu.
   - Krótki bezruch zeruje tylko przy prędkości < 0,3 m/s. Chroni to przed wyzerowaniem w środku ruchu ze stałą prędkością, bo wtedy przyspieszenie też ≈ 0.
   - Bezruch ≥ 0,8 s zeruje zawsze.
6. **Niepewność:** model szacuje, jak bardzo prędkość mogła się rozjechać od ostatniego zera (błąd akcelerometru + błąd żyroskopu, przez który grawitacja „przecieka” do przyspieszenia).
   - Po przekroczeniu limitu (1 m/s) → `UNRELIABLE`, wskaźnik pokazuje „niepewny”.
   - Przerwa w danych, nasycenie czujnika albo nieznany zakres → `INTERRUPTED`.
   - **Z obu stanów moduł wraca sam przy najbliższym bezruchu.**

**Dlaczego bez zatrzymań błąd rośnie:** każdy mały błąd przyspieszenia całka zamienia w rosnący błąd prędkości. Do tego błąd kąta (z żyroskopu) rośnie w czasie, a każdy stopień przechyłu to ok. 0,17 m/s² fałszywego przyspieszenia z grawitacji. Bez zatrzymania nic tego nie koryguje. Dlatego ZUPT jest kluczowy, a typowe powtórzenie z zatrzymaniem na dole lub górze ma mały błąd.

**Czas:** zegar modułu z obsługą przekręcenia 32-bit. Restart modułu (zegar od zera) rozpoznajemy po czasie odbioru i traktujemy jak przerwę.

### 5.8 Prędkość po serii (`VelocityAnalysis`)
Po zakończeniu serii liczymy prędkość jeszcze raz, z **surowych** próbek (bez filtra z ModuleService, czyli dokładniej). Dla każdego powtórzenia:
- **szczyt prędkości w górę**;
- **średnia prędkość koncentryczna (MCV)**, czyli średnia prędkość fazy w górę. To podstawowa metryka **treningu opartego na prędkości (VBT)**: przy tym samym ciężarze spadek MCV oznacza zmęczenie, a z MCV można szacować obciążenie względem maksymalnego.

Fazę w górę wyznaczamy wokół szczytu prędkości w oknie powtórzenia (spójny odcinek, gdzie v > 0,05 m/s).

## 6. Przebieg treningu w aplikacji

1. **Szablon** (`ExerciseTemplate`): sekwencja kroków JSON, czyli `TrackingSettings` (co mierzyć, próg pauzy, symetria, ustawienia zaawansowane) + kroki `Set` (powtórzenia, ciężar). Edytor zachowuje też kroki Movement/Stop, których sam nie edytuje.
2. **Przygotowanie:**
   - przy kilku modułach wybór pomiarowego: dotknięcie, potrząśnięcie (`ShakeDetector`: kilka próbek > 0,8 g odchylenia w 0,5 s) albo przycisk (w symulatorze);
   - przy symetrii w ten sam sposób wskazanie lewej i prawej strony.
3. **Seria:**
   - rejestracja modułów i zbieranie surowych próbek;
   - na ekranie: licznik, stoper pauzy, wskaźnik prędkości (albo słupki L/P i poziomica przy symetrii).
4. **Utrata połączenia (`ConnectionWatchdog`):**
   - 10 s okna, a aplikacja próbuje się łączyć i zegar serii biegnie;
   - po 10 s pytanie „Czekaj dalej / Zakończ”;
   - z dwóch modułów seria trwa na jednym, a symetria jest wstrzymana;
   - przerwy trafiają do wyniku.
5. **Koniec serii:** `SetRecord` (powtórzenia wykryte i poprawione przez użytkownika, pauzy, przerwy, prędkości, ślady do wykresów). W trakcie ćwiczenie jest zapisywane jako `IN_PROGRESS`, więc nic nie ginie przy zamknięciu aplikacji.
6. **Koniec ćwiczenia:** status `FINISHED`, zapis surowych próbek (DATA), ekran podsumowania.
7. **Historia i Statystyki:**
   - lista ćwiczeń z paginacją (lekkie zapytanie bez surowych danych);
   - statystyki tygodni i postęp szablonu, czyli wykresy z `result`.

## 7. Dane i synchronizacja

- **Model:** `Exercise` (nazwa, szablon, status) z dwoma ładunkami:
  - **`result`** (JSON, `ExerciseResult`): kopia ustawień szablonu z chwili treningu i serie z powtórzeniami, pauzami, przerwami, prędkościami i śladami. Z tego rysują się wszystkie wykresy.
  - **DATA**: surowe próbki (archiwum do ponownej analizy). Dziś JSON ~234 B/próbkę, czyli ~2,8 MB/min przy 2 modułach. Do zmiany (format binarny, podział na serie – decyzja zespołu).
- **PowerSync:**
  - aplikacja czyta i pisze tylko lokalną bazę SQLite (działa offline);
  - PowerSync w tle wysyła zmiany do Supabase i ściąga zmiany z serwera według reguł synchronizacji.
- **Supabase** = Postgres + logowanie + **RLS** (polityki: użytkownik widzi i zapisuje tylko swoje wiersze). Odrzucony zapis potrafi zablokować kolejkę – patrz błąd 42501 w notatce dla zespołu.
- **Zgodność wersji:** JSON czytamy ściśle (`ignoreUnknownKeys = false`), więc nowe pola zawsze z wartością domyślną, a stare zostają.

## 8. Ustawienia zaawansowane (bez UI od przejścia na silnik faz)

Ekranu „Testuj ustawienia” i panelu w edytorze już nie ma – powtórzenia i pauzy wynikają z faz silnika. Pole `advanced`
w JSON-ie szablonu zostaje: zapisane wartości dalej stroją tracker prędkości. Opis z czasów suwaków:

- 7 suwaków w szablonie:
  - tolerancja bezruchu, tolerancja obrotu w bezruchu, minimalny czas bezruchu;
  - próg startu ruchu, minimalny czas powtórzenia, spokój kończący powtórzenie;
  - limit niepewności prędkości.
- Jedna funkcja zamienia je na parametry wszystkich modułów, więc trening i podgląd działają identycznie.
- Tracker liczy bezruch na surowym sygnale, a pauzy na wygładzonym, więc „tolerancja bezruchu” ustawia tracker proporcjonalnie (0,6 → 0,35 m/s²).
- Zabezpieczenie: próg startu ≥ tolerancja bezruchu + 0,3 (histereza), a wartości są przycinane do zakresów.
- Domyślne = dotychczasowe stałe i nie zapisują się do JSON-a.
- **Podgląd:** te same moduły na żywo na połączonym module, wykresy prędkości i przyspieszenia z liniami progów, lista zdarzeń. Każda zmiana suwaka (po 0,3 s) uruchamia moduły od nowa.

## 9. Narzędzia do testów

- **Testy JVM** (~190): moduły na danych z symulatora, tracker względem „prawdy”, watchdog z wstrzykniętym zegarem, CSV, ustawienia.
- **Symulator** w aplikacji debug: wirtualne moduły z profilami, przycisk modułu, zerwanie połączenia.
- **Nagrywanie CSV** z prawdziwego modułu, z markerami odcinków (instrukcja w `instrukcja-nagrywania-probek.md`). Docelowo nagrania staną się testami regresji trackera.
- Flaga `ENABLE_SIMULATED_GIMU` (`local.properties`) wyłącza narzędzia deweloperskie.

## 10. Ograniczenia (warto znać i mówić wprost)

- **Prędkość pozioma i położenie dryfują** – nie mamy odniesienia (GPS, kamera). Mierzymy wiarygodnie tylko prędkość pionową w obrębie powtórzenia.
- **Touch-and-go bez żadnego zatrzymania:** brak ZUPT, więc błąd rośnie do pierwszej pauzy. Po ~3–4 s ciągłego ruchu tracker uczciwie przechodzi w „niepewny”.
- **Faza w górę = koncentryczna:** zgadza się dla martwego ciągu, przysiadu i wyciskania. Ćwiczenia „w dół” (ściąganie drążka) wymagałyby odwrócenia znaku.
- **Progi dobrane na symulatorze;** strojenie na prawdziwych nagraniach jeszcze przed nami.
- **Symetria to atrapa** do czasu algorytmu Sławka.
- **BLE:** realnie ~66–98 Hz zamiast 100, kilka % strat. Tracker toleruje przerwy do 0,5 s, a dłuższe dają `INTERRUPTED`.

## 11. Pytania, które mogą paść

**Dlaczego powtórzenia liczymy z przyspieszenia, a nie z prędkości?**
Przyspieszenie przychodzi prosto z czujnika i nie dryfuje. Prędkość to całka, więc dryfuje, a do jej zerowania i tak potrzebne jest wykrycie bezruchu z przyspieszenia.

**Jak wyznaczacie prędkość z akcelerometru?**
Orientacja z żyroskopu, obrót przyspieszenia do układu „góra–poziom”, odjęcie grawitacji, całkowanie i zerowanie w każdym bezruchu (ZUPT).

**Jak dokładna jest prędkość?**
Na symulatorze średnia prędkość w górę zgadza się z prawdą do kilku setnych m/s. Na prawdziwym module zweryfikujemy to nagraniami ze znaną wysokością ruchu: całka prędkości w górę ≈ zmierzona wysokość.

**Co się dzieje, gdy zerwie się Bluetooth?**
10 s na powrót, automatyczne ponowne łączenie, seria trwa dalej. Przy dwóch modułach pomiar na jednym, a przerwy zapisują się w wyniku.

**Po co dwa zegary w próbce?**
Zegar modułu daje dokładne odstępy między pomiarami (do całkowania). Zegar telefonu pokazuje opóźnienia BLE i pozwala wykryć restart modułu.

**Dlaczego filtr dolnoprzepustowy?**
Ruch sztangi ma częstotliwości poniżej kilku Hz, a drgania i szum są wyżej. Filtr je wycina, więc progi powtórzeń są stabilniejsze. Prędkość po serii liczymy jednak bez filtra, bo filtr przesuwa sygnał w czasie.

**Czemu dane są w JSON w jednej kolumnie, a nie w tabelach?**
Wynik czyta się zawsze w całości (podsumowanie, wykresy), a struktura się zmienia. JSON z wartościami domyślnymi daje zgodność wstecz bez migracji. Surowe dane (DATA) przechodzą na format binarny, bo JSON jest tam ~10× za duży.

**Co to jest PowerSync i po co?**
Lokalna baza SQLite synchronizowana z Postgresem w Supabase: aplikacja działa offline, a synchronizacja dzieje się w tle. Uprawnienia pilnuje RLS w Postgresie.

**Co to jest MCV i po co użytkownikowi?**
Średnia prędkość fazy w górę. Przy stałym ciężarze jej spadek w serii mierzy zmęczenie (np. kończymy serię przy spadku o 20 %). Z zależności prędkość–ciężar można szacować maksymalny ciężar bez próby maksymalnej.

**Jak testujecie bez sztangi?**
Symulator z fizycznym modelem ruchu i znaną prawdą, testy jednostkowe na jego danych, a dalej nagrania z prawdziwego modułu jako dane wzorcowe.
