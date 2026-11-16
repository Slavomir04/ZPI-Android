# Testy na telefonie z prawdziwym modułem

Lista zbiorcza – robimy ją raz, na końcu, po jednym wgraniu aplikacji na telefon. Każdy etap prac dopisuje
tu swoje punkty. Na emulatorze z symulatorem wszystko poniżej już działa; tu sprawdzamy to, czego symulator
nie odda: prawdziwe BLE, prawdziwy szum czujnika, ręce, dźwięk z głośnika telefonu.

**Przygotowanie:** aplikacja zbudowana z `frontend`, moduł z firmware `23db359` (pakiet 18 B), naładowany.
W debug można włączyć logi BLE: `VERBOSE_BLE_LOG = true` w `BleSensorManager.kt` (lokalnie, bez commita),
filtr w Logcat: `tag:BLE_IMU`.

**Co odesłać:** przy każdym punkcie OK / nie OK; przy „nie OK” – co się stało, zrzut ekranu, ewentualnie
fragment Logcatu. Nagrania CSV z części B – z opisem (montaż, wysokość ruchu, odcinki).

---

## A. Bez uchwytu (moduł w ręce / na stole)

### A1. Połączenie i strumień danych
- [ ] Ekran Czujniki: moduł widoczny w skanowaniu, łączy się, nadaje 60–100 Hz, straty do kilku %.
- [ ] Bluetooth wyłączony w telefonie → komunikat w aplikacji; po włączeniu skanowanie działa bez restartu aplikacji.
- [ ] Błąd skanowania (np. brak uprawnień) pokazuje się w UI, a nie tylko w Logcat.

### A2. Wybór modułu pomiarowego (przy kilku połączonych)
Prawdziwy moduł + jeden symulowany (debug).
- [ ] Wybór dotknięciem na liście działa.
- [ ] Potrząśnięcie prawdziwym modułem wybiera właśnie jego.
- [ ] Zwykłe przełożenie modułu w ręce **nie** uruchamia wyboru (czułość progu 0,8 g).

### A3. Przygotowanie serii (odliczanie i kalibracja)
Szablon z odliczaniem 5 s i włączonymi sygnałami.
- [ ] Piknięcia odliczania i sygnały kalibracji słychać z głośnika telefonu; głośność = głośność multimediów.
- [ ] Ze słuchawkami Bluetooth dźwięk idzie do słuchawek.
- [ ] Telefon w trybie cichym – sprawdzić, czy sygnały grają (grają jako media) i czy to nam odpowiada.
- [ ] Moduł nieruchomo w ręce: kalibracja kończy się po ~5 s (łagodne progi dopuszczają lekkie drżenie).
- [ ] Ruch modułem w trakcie kalibracji → „Wykryto ruch – kalibracja od nowa”, pasek od zera.
- [ ] Wyłączenie modułu w trakcie kalibracji → „Czekam na dane z modułu…”; po włączeniu i ponownym połączeniu
      kalibracja rusza dalej.

### A4. Utrata połączenia w trakcie serii
- [ ] Odłączenie zasilania modułu w serii: odliczanie 10 s, zegar serii biegnie dalej.
- [ ] Włączenie modułu w ciągu 10 s: pomiar wraca sam („Połączenie przywrócone”).
- [ ] Moduł wyłączony > 15 s: pytanie „Czekaj dalej / Zakończ” i obie opcje działają.
- [ ] Prawdziwy + symulowany w szablonie z symetrią: odłączenie prawdziwego → seria trwa na symulowanym,
      symetria wstrzymana; przerwa widoczna w podsumowaniu serii.

### A5. Prędkość „z ręki” (tylko rząd wielkości)
W „Testuj ustawienia” albo w serii.
- [ ] Moduł nieruchomo → status kalibracji znika po chwili.
- [ ] Podniesienie pionowo o ~50 cm w ~1 s i zatrzymanie: znak dodatni, szczyt rzędu 0,7–1,2 m/s,
      po zatrzymaniu prędkość wraca do 0.
- [ ] Cykl „połóż → podnieś → odłóż na stół na 1 s” kilka razy: bez komunikatu „pomiar niepewny”.
- [ ] Trzymanie w powietrzu > 4 s bez odkładania → „pomiar niepewny”, po odłożeniu na stół wraca.

### A6. Narzędzia
- [ ] Nagranie CSV (panel na ekranie Czujniki): plik powstaje, daje się udostępnić / zapisać z telefonu.
- [ ] **Nagranie T1 „bezruch”**: 60 s, moduł leży na stole (instrukcja: `instrukcja-nagrywania-probek.md`).

---

## B. Z uchwytem na sztandze / kiju

### B1. Nagrania wzorcowe
- [ ] Nagrania T2–T5 według `instrukcja-nagrywania-probek.md`, z wysokością ruchu zmierzoną miarką.

### B2. Seria na szablonie (silnik faz Sławka – martwy ciąg)
- [ ] Nad kafelkami jest szary napis „Silnik faz ruchu (model martwego ciągu)”, a nie czerwony „Silnik faz niedostępny”.
- [ ] Liczba powtórzeń zgadza się z wykonanymi (powtórzenie = pełny cykl: w górę i w dół albo w dół i w górę).
- [ ] Zatrzymanie **na dole** dłuższe niż próg → pauza, stoper mruga, sygnał pauzy słychać.
- [ ] Zatrzymanie **w górze** nie jest liczone jako pauza.
- [ ] Prędkość po każdym opuszczeniu sztangi wraca do 0 (ZUPT z faz silnika).
- [ ] Średnia prędkość w górę (MCV) w podsumowaniu w sensownym zakresie (szybki ruch ~0,5–1,2 m/s).
- [ ] Kalibracja ze sztangą w rękach przechodzi (stanie nieruchomo ~5 s).

### B3. Silnik faz na innych ćwiczeniach
- [ ] Przysiad / wyciskanie (start w górze): czy liczba powtórzeń i pauzy na dole się zgadzają.

---

## C. Dwa prawdziwe moduły (jeśli będą dostępne)
- [ ] Oba połączone: każdy nadaje 60–100 Hz, straty nie rosną wyraźnie względem jednego modułu.
- [ ] Przypisanie stron (dotknięcie / potrząśnięcie) działa dla obu.
- [ ] Odłączenie jednego w serii → seria na drugim, symetria wstrzymana.

---

## D. Wykresy po treningu (DATA)
- [ ] Po serii na prawdziwym module wykresy prędkości i przyspieszenia wyglądają sensownie: szczyty powtórzeń
      ostre, pauzy płaskie, wykres zaczyna się od startu serii (bez kalibracji).
- [ ] Przybliżanie palcami i przewijanie wykresu działa płynnie.
- [ ] To samo ćwiczenie otwarte z Historii po restarcie aplikacji ma te same wykresy.
- [ ] W Supabase w tabeli DATA nowego ćwiczenia: `imu_samples` to obiekt z `sets` (punkty wykresów), a nie tablica próbek.
- [ ] Starsze ćwiczenie (sprzed zmiany) dalej pokazuje swoje wykresy.

---

## Do dopisania
- Instrukcja założenia modułu: czy zdjęcia i opis zgadzają się z montażem.
