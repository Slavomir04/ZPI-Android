# Plan testów aplikacji mobilnej GIMU

## Podstawa i stan prac

Plan przygotowano 12 grudnia 2026 r. dla brancha `test/frontend-coverage-e2e`, utworzonego z aktualnego `main` na commicie `91d41e56b057090fdc316aeefd0654360bb3b149`.

Źródłami zakresu są zadanie Jira opisane przez użytkownika („testy pokrycie 90% frontend wymagania funkcjonalne i nie”), przekazany fragment rozdziału 8.4 oraz [katalog wymagań F01–F31 i NF01–NF16](../structurizr/requirements_catalog.csv). Katalog opisuje wymagania docelowe. Obecność implementacji i wynik testu trzeba zweryfikować dla badanego commita.

Wykonano etapy 1–6: definicję pokrycia, plan weryfikacji wymagań, utworzenie brancha, pomiar początkowy, testy jednostkowe logiki frontendu oraz testy ekranów Compose i nawigacji. Wyniki opisują [raport początkowy](POMIAR_POCZATKOWY.md), [raport etapu 5](TESTY_JEDNOSTKOWE.md) i [raport etapu 6](TESTY_COMPOSE.md). Scenariusze odbiorcze poniżej zachowują status **PLANOWANY** do czasu wykonania i zebrania dowodów zgodnych z ich kryteriami.

## 1. Definicja pokrycia frontendu

Przyjęta na potrzeby zadania interpretacja „90% frontendu” obejmuje kod prezentacji aplikacji Android.

| Element | Ustalenie |
| --- | --- |
| Metryka odbiorcza | Co najmniej 90% pokrycia wykonywalnych linii kodu w całym zdefiniowanym zakresie |
| Zakres źródeł | Wszystkie pliki `.kt` rekurencyjnie w `app/src/main/java/com/example/zpi_android/ui/` oraz `app/src/main/java/com/example/zpi_android/MainActivity.kt` |
| Uwzględniane elementy | ViewModele, ekrany i komponenty Compose, nawigacja, motyw, ikony, formatowanie, wykresy, pomocnicza logika UI, dźwięki treningu i uruchomienie interfejsu |
| Zestawy testów | Łączne wykonania testów JVM z `app/src/test` i testów instrumentacyjnych Compose UI z `app/src/androidTest` dla tego samego commita i wariantu `debug` |
| Obliczenie | `100 × liczba pokrytych linii / liczba wszystkich wykonywalnych linii w zakresie` |
| Łączenie wyników | Suma zbiorów pokrytych linii, z jednokrotnym liczeniem każdej linii. Raport obejmuje również klasy i pliki, których żaden test nie uruchomił |
| Ocena progu | Porównanie dokładnej wartości z 90%, przed zaokrągleniem. Dodatkowo raport szczegółowy dla pakietów i plików |
| Gałęzie | Pomiar pomocniczy do oceny brakujących wariantów zachowania. Zadanie nie określa osobnego progu dla gałęzi |
| Artefakty odbiorcze | Raport HTML, wynik maszynowy XML oraz automatyczna kontrola progu w zadaniu Gradle `verifyFrontendCoverage`, skonfigurowanym w etapie 4 |

Zakres 90% pozostaje stały w trakcie uzupełniania testów. Wyłączenie wykonywalnego kodu produkcyjnego wymaga opisanej zmiany tej definicji. Dotyczy to również trudnych do testowania ekranów, obsługi błędów i nawigacji.

Raport pomija kod bibliotek, kod testów oraz artefakty generowane, takie jak `R`, `BuildConfig` i klasy Hilt. Filtry kodu syntetycznego należy zweryfikować na raporcie źródłowym, aby zachować wykonywalne linie lambd i funkcji Compose napisanych w projekcie. Komentarze, puste linie oraz zasoby XML i graficzne nie mają wykonywalnych linii Kotlin.

Pakiety `domain`, `data`, `di` i `ZpiApplication` są poza mianownikiem metryki frontendu. Scenariusze funkcjonalne obejmują je tam, gdzie uczestniczą w przepływie użytkownika. Poprawność detektora faz i sesji treningowej wymaga także testów domeny. Próg pokrycia oraz zaliczenie wymagań są oddzielnymi kryteriami odbiorczymi. Scenariusze Maestro otrzymują własne wyniki wykonania.

## 2. Warunki i dane testowe

- Testy JVM i izolowane testy ekranów używają kontrolowanych implementacji repozytoriów i źródła danych BLE. Czas, wyniki i błędy są deterministyczne.
- Automatyczne E2E w Maestro korzystają z działającej aplikacji oraz wydzielonego backendu testowego Supabase/PowerSync, zgodnie z [instrukcją backendu](../../backend/README.md). Dane dwóch kont A i B umożliwiają sprawdzenie własności danych. Sprzątanie obejmuje wyłącznie rekordy utworzone przez dany przebieg testowy.
- W E2E treningu odtwarzamy dane IMU na granicy źródła czujników, przy zachowaniu rzeczywistego przetwarzania, ViewModeli i zapisu. Źródło, suma kontrolna i częstotliwość nagrania są zapisane w [raporcie Maestro](MAESTRO.md). Ten przebieg nie porównuje wyników z referencyjnymi oznaczeniami powtórzeń, faz ani pauz.
- W bieżącym zakresie weryfikacja sprzętowa korzysta z telefonu i jednego fizycznego modułu. Test dwóch modułów został wyłączony z bieżącego zakresu na decyzję użytkownika; wymagania dotyczące dwóch źródeł pozostają w katalogu, lecz nie otrzymują statusu zaliczonych. Raport zapisuje model telefonu, wersję Androida, konfigurację próbkowania i warunki BLE. Wyniki symulacji oraz sprzętu mają osobne oznaczenia.
- Odtworzenie danych na drugim urządzeniu wymaga dwóch niezależnych instalacji aplikacji. Testy zgodności obejmą API 35, 36 i 37, zgodnie z obecnym `minSdk=35` i `targetSdk=37` w projekcie.
- Testy czasowe na urządzeniu używają wspólnej lub skalibrowanej podstawy czasu. Należy udokumentować początek i koniec pomiaru, niepewność oraz wszystkie obserwacje. Do protokołu przyjmujemy minimum 10 pomiarów każdego scenariusza czasowego w każdej badanej konfiguracji. Raport zawiera liczbę prób, medianę i maksimum, a kryteria maksymalne sprawdzamy dla każdej próby.

Przyjęte minimum liczby prób i zakres pakietów są ustaleniami tego planu. Wartości limitów wydajności poniżej pochodzą z katalogu wymagań.

### Scenariusze funkcjonalne

Skróty metod oznaczają test jednostkowy (JVM), test ekranu (Compose UI), test pełnej ścieżki (Maestro), test integracyjny repozytoriów/backendu (integracja) oraz wykonanie na telefonie z modułami (sprzęt).

| ID scenariusza | Wymagania | Przebieg i kryterium zaliczenia | Metoda |
| --- | --- | --- | --- |
| MOB-01 | F27 | Zarejestrować konto, obsłużyć wymagane potwierdzenie zgodnie z konfiguracją backendu, zalogować się i wylogować. Właściwe ekrany i stan sesji odpowiadają wynikowi operacji. Po wylogowaniu dane konta wymagają ponownego logowania | JVM, Compose UI, Maestro, integracja |
| MOB-02 | F05, F04 | Włączyć skanowanie przy udzielonych uprawnieniach. Każdy dostępny moduł pojawia się z rozróżnialnym identyfikatorem. Zatrzymanie skanowania kończy wyszukiwanie i aktualizuje UI | JVM, Compose UI, Maestro ze źródłem testowym, sprzęt |
| MOB-03 | F03, F06, F07 | Połączyć dwa moduły i odbierać dane jednocześnie. UI pokazuje prawidłowy stan każdego urządzenia. Rozłączenie wybranego modułu zachowuje działanie drugiego | JVM, Compose UI, Maestro ze źródłem testowym, sprzęt |
| MOB-04 | F13, F14, F18 | Utworzyć szablon z liczbą serii, powtórzeń, obciążeniem, parametrami analizy, progiem pauzy i dźwiękiem. Ponownie otworzyć, edytować i usunąć własny szablon. Utrwalone wartości odpowiadają formularzowi, a usunięty szablon znika z listy | JVM, Compose UI, Maestro, integracja |
| MOB-05 | F19 | Przypisać moduły do stron/miejsc montażu przewidzianych przez aktualny interfejs, zamienić strony i uruchomić serię. Wyniki są przypisane do wybranych źródeł. UI ujawnia brak wymaganych modułów | JVM, Compose UI, Maestro, sprzęt |
| MOB-06 | F09, F17, F26 | Wybrać szablon, przygotować i rozpocząć trening, wykonać dwie serie, zakończyć trening. Każda seria ma własne wyniki, metadane źródeł i czasu. Po ponownym uruchomieniu aplikacji zapisany trening jest dostępny bez duplikatów | JVM, Compose UI, Maestro, integracja |
| MOB-07 | F08, F16, F20, F21, F22, F23 | Odtworzyć oznaczone dane IMU z obu modułów, w tym bezruch, powtórzenia i pauzy. Zweryfikować kolejność faz, liczbę powtórzeń, czasy i prezentowane wartości względem referencji. Dla dynamiki i symetrii zdefiniować tolerancje danych referencyjnych przed wykonaniem. Oznaczenia wyników eksperymentalnych odpowiadają modelowi danych | JVM domeny i UI, Compose UI, Maestro, sprzęt |
| MOB-08 | F14, F15 | Przy ustalonym progu wykonać pauzę krótszą i dłuższą od progu. Dźwięk jest wyzwalany zgodnie z konfiguracją po osiągnięciu progu. Przy wyłączonym powiadomieniu pozostaje wyłączony. Potwierdzić słyszalność na telefonie | JVM, Compose UI, sprzęt |
| MOB-09 | F10, F11, F24 | Otworzyć historię, podsumowanie treningu i raport każdej serii. Liczby, jednostki, wykresy i sumy odpowiadają zapisanym danym, a korekty użytkownika są zachowane po ponownym otwarciu | JVM, Compose UI, Maestro, integracja |
| MOB-10 | F25 | Porównać dwie serie jednego treningu oraz serie z dwóch wykonań ćwiczenia. Zweryfikować możliwość wyboru i zgodność porównywanych wyników. Brak ścieżki porównania w aktualnym UI rejestrujemy jako brak realizacji wymagania | Compose UI, Maestro lub ręczna weryfikacja dostępnej ścieżki |
| MOB-11 | F12, NF09 | Odłączyć jeden moduł podczas serii. Aplikacja informuje o utracie połączenia, zachowuje wcześniej zapisane dane i umożliwia obsługę dostępnych akcji. Powiązać wynik z rozdziałem 8.2.3 | JVM, Compose UI, Maestro ze źródłem testowym, sprzęt |
| MOB-12 | F28, F29, F30, NF11 | Zapisać trening konta A, zsynchronizować i otworzyć na drugiej instalacji zalogowanej jako A. Porównać identyfikatory, szablon, serie, raporty i wykresy. Ponowić synchronizację i potwierdzić brak duplikatów | Maestro, integracja |
| MOB-13 | F31, NF10, NF12 | Po zalogowaniu odłączyć internet podczas serii, kontynuować analizę, zakończyć i zapisać. Otworzyć dane lokalnie, przywrócić sieć i przerwać oraz ponowić synchronizację. Zachowana jest kompletność danych lokalnych i końcowa zgodność z backendem | JVM, Maestro, integracja, sprzęt |
| MOB-14 | F27, F28, NF15 | Zalogować A i B kolejno w tej samej instalacji oraz na oddzielnych instalacjach. Prywatne dane A są niedostępne dla B, a udostępnione szablony zachowują przewidziany dostęp. Sprawdzić również odmowę nieuprawnionego odczytu i zapisu przez API | JVM, Compose UI, Maestro, integracja |
| MOB-15 | Rozdział 8.4, F13, F17, F18, F27 | Wprowadzić puste/błędne dane logowania i szablonu, niepoprawne wartości liczbowe i konfigurację, spróbować uruchomić serię bez wymaganych modułów, wielokrotnie nacisnąć zapis/start/koniec oraz wycofać się z formularza. UI wskazuje problem, blokuje niedozwoloną operację i zachowuje spójny stan bez podwójnego zapisu | JVM, Compose UI, Maestro |
| MOB-16 | Rozdział 8.4, F05, F07, F11, F24 | Odmówić uprawnień BLE, wyłączyć Bluetooth, zasymulować błąd repozytorium i otworzyć pustą historię lub nieistniejący raport. Aplikacja pokazuje odpowiedni stan i dostępną akcję powrotu/ponowienia bez awarii | JVM, Compose UI, Maestro, sprzęt |

MOB-07 wymaga rozdzielenia referencyjnej poprawności obliczeń od zgodności wyświetlania. Dla konkretnego nagrania zapisujemy oczekiwane wyniki przed testem. Wynik obliczony przez badaną implementację nie może być jedyną referencją dla oceny tej samej implementacji. Dla F23 trzeba sprawdzić zgodność metody z treścią wymagania o porównywanych obszarach ciała, ponieważ `main` zawiera eksperymentalne porównanie ruchu końców sztangi. Dla F25 trzeba zweryfikować dostępność porównania między treningami.

### Scenariusze niefunkcjonalne

| ID scenariusza | Wymagania | Pomiar i kryterium zaliczenia | Metoda |
| --- | --- | --- | --- |
| PERF-01 | NF03, F08 | Zarejestrować wspólne zdarzenie referencyjne przez dwa moduły i zmierzyć błąd wyrównania ich próbek. Błąd nie przekracza 50 ms | Sprzęt i analiza znaczników czasu |
| PERF-02 | NF04, F21 | Porównać czas oznaczonych pauz dłuższych niż 2 s z referencją. Błąd względny każdej badanej pauzy `abs(t - t_ref) / t_ref` nie przekracza 5% | JVM na referencjach, sprzęt z niezależnym pomiarem czasu |
| PERF-03 | NF05, F24 | Zmierzyć czas od zakończenia serii do gotowego i widocznego raportu, dokumentując moment akcji kończącej. Każdy pomiar mieści się w 10 s | Pomiar na urządzeniu |
| PERF-04 | NF06 | Przy jednoczesnym odbiorze i zapisie z co najmniej dwóch modułów mierzyć reakcję UI na dostępne podstawowe akcje sterowania serią. Każdy pomiar mieści się w 1 s. Reakcja na zakończenie oraz gotowość raportu są mierzone osobno | Sprzęt, znaczniki czasu i nagranie/profilowanie |
| PERF-05 | NF07, F16 | Zmierzyć opóźnienie od pomiaru do prezentacji wybranych parametrów na ekranie. Zapisać osobne wyniki dla wartości ruchu, faz i licznika powtórzeń oraz zakres oceniany według NF07. Limit katalogu wynosi 200 ms. Wspólny zegar lub znany offset jest warunkiem wiarygodnego pomiaru | Sprzęt i instrumentacja czasu, nagranie referencyjne |
| REL-01 | NF09, NF10, NF11, NF12 | Wykonać MOB-11–MOB-13. Potwierdzić zachowanie zapisanych danych, działanie analizy offline, ukończenie synchronizacji po ponowieniu i brak duplikatów | Maestro, integracja, sprzęt |
| COMP-01 | NF13 | Uruchomić podstawowe scenariusze konta, szablonu, treningu i historii na API 35, 36 i 37. Przejścia oraz uprawnienia działają w każdej konfiguracji. Raport wymienia faktycznie sprawdzone urządzenia/emulatory | Compose UI, Maestro, sprzęt |
| ARCH-01 | NF14 | Przejrzeć zależności komunikacji, rejestracji, analizy, przechowywania i synchronizacji. Wskazać interfejsy oraz testy umożliwiające niezależne sprawdzenie tych części. Opisać zależności utrudniające izolację | Przegląd kodu i testy izolowane |
| SEC-01 | NF15 | Wykonać MOB-14 z dwoma kontami i próbami dostępu przez API. Nieuprawniony odczyt nie ujawnia danych, a nieuprawniony zapis nie zmienia danych drugiego konta | Integracja, Maestro |
| SEC-02 | NF16 | Sprawdzić połączenia wariantu release z testowym endpointem HTTPS i odmowę nieszyfrowanego połączenia. Raport zawiera konfigurację sieciową i wynik obserwacji transportu | Test integracyjny na urządzeniu; lokalny HTTP w debug ma odrębne przeznaczenie |

### Wymagania sprzętowe i odwołania do innych rozdziałów

| Wymagania | Zakres dowodu |
| --- | --- |
| F01, NF08 | Tryb aktywny/uśpienia i porównanie poboru prądu wymagają testów firmware i pomiaru sprzętowego. W macierzy odbiorczej należy podać odwołanie do odpowiedniego raportu |
| F02 | Pomiar przyspieszenia i prędkości kątowej w trzech osiach wymaga testu czujnika i sprawdzenia przesyłanych wartości |
| F03, F04 | Dowód transmisji i identyfikacji obejmuje test firmware oraz MOB-02/MOB-03 po stronie aplikacji |
| NF01 | Zmierzyć liczbę próbek na jednostkę czasu dla każdego modułu. Kryterium wynosi co najmniej 100 Hz |
| NF02 | Porównać próbki zarejestrowane przez każdy moduł z poprawnie odebranymi w aplikacji w opisanych warunkach. Kryterium wynosi co najmniej 95%. Pomiar wymaga wiarygodnej liczby próbek po stronie nadajnika |

Każde z powyższych wymagań otrzymuje wynik lub odwołanie do dowodu z testów sprzętu. Brak takiego dowodu pozostaje jawnie oznaczony jako nieweryfikowany.

### Powiązanie z rozdziałem 8.4

| Element rozdziału | Scenariusze i oczekiwany materiał |
| --- | --- |
| Podstawowe scenariusze użytkowania | MOB-02–MOB-06, MOB-09 i MOB-10; przebiegi Maestro oraz wyniki testów BLE na sprzęcie |
| Poprawność prezentacji wyników na żywo | MOB-07, MOB-08, PERF-05; dane referencyjne, porównanie wartości i pomiary opóźnień |
| Responsywność podczas odbioru i przetwarzania | PERF-04 oraz PERF-03 dla gotowości raportu; czasy reakcji i konfiguracja dwóch modułów |
| Nieprawidłowe działania użytkownika | MOB-15 i MOB-16; przypadki negatywne i obserwowane komunikaty/stany |
| Utrata połączenia opisana w 8.2.3 | MOB-11 i REL-01; odwołanie do wspólnego dowodu wykonania |

### Rozbieżności wymagające sprawdzenia przy opracowaniu wyników

1. Przekazany fragment 8.4 przypisuje gotowość raportu do NF03. W katalogu NF03 określa błąd synchronizacji do 50 ms, a czas raportu określa NF05 z limitem 10 s. Przy uzupełnianiu rozdziału trzeba sprawdzić numerację w pełnej dokumentacji i ujednolicić odwołania.
2. Przytoczone 0,74 s mediany i 1,36 s maksimum dotyczą opóźnienia faz. W katalogu NF07 limit podglądu wynosi 200 ms. Jeżeli fazy wchodzą w oceniany zakres NF07, przytoczone wyniki przekraczają limit. Wygładzanie detektora wyjaśnia przyczynę, lecz kryterium oceny musi wynikać z uzgodnionego wymagania. W raporcie trzeba jawnie określić oceniane parametry i wynik zgodności.
3. Wartość około 1 s dla raportu i czasy opóźnień faz pochodzą z przekazanego fragmentu dokumentacji. Wymagają przypisania do nagrań, konfiguracji i commita albo ponownego pomiaru na aktualnym `main`.

## 3. Dowody i kryteria odbioru dalszych etapów

Dla każdego wykonanego scenariusza zapisujemy jego ID, wymagania, commit aplikacji, wersję testów, środowisko, identyfikator danych wejściowych, kroki, oczekiwany wynik, wynik rzeczywisty i odnośnik do logu/raportu/nagrania. Status wykonania przyjmuje wartość ZALICZONY, NIEZALICZONY lub ZABLOKOWANY z powodem. Scenariusze oczekujące zachowują status PLANOWANY. Przykładowe wartości ani deklaracja istnienia testu nie stanowią wyniku jego wykonania.

Zakończenie prac testowych wymaga raportu pokrycia co najmniej 90% według sekcji 1, wykonania zaplanowanych scenariuszy z jawnym rozliczeniem wszystkich braków oraz materiałów pozwalających uzupełnić 8.4. Niespełnione wymagania mają opis problemu i decyzję projektową. Nie zmieniamy progu lub zakresu po to, aby ukryć niepowodzenie testu.

Dokumentacja Dokka obejmuje KDoc istotnych interfejsów i klas wraz z wygenerowanym HTML; polecenie i lokalizację opisuje [instrukcja Dokka](DOKKA.md). Wyniki testów i pokrycia są w raportach powiązanych z tym planem.

## 4. Stan etapów 1–9

Etapy 1–9 z listy roboczej wykonano w uzgodnionym zakresie jednego fizycznego modułu. Pełny przebieg testów bez filtra potwierdził **90,96%** pokrycia frontendu na aktualnym kodzie. Podstawowe scenariusze Maestro, trening z odtwarzaniem danych IMU, scenariusz błędnych działań oraz trening z jednym fizycznym modułem wykonano na telefonie; wyniki i ograniczenia są w [raporcie E2E](MAESTRO.md). [Pomiar responsywności](POMIAR_RESPONSYWNOSCI_UI.md) obejmuje 10 prób z jednym fizycznym modułem. Test dwóch modułów oraz próbę nagłej utraty łącza pominięto zgodnie z bieżącą decyzją dotyczącą zakresu; związanych z nimi wymagań nie uznaje się za zweryfikowane. Następny etap to zebranie wyników do rozdziału 8.4, w tym powiązanie wcześniejszych pomiarów opóźnień faz i czasu raportu ze źródłem.
