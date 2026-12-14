# Szkic do rozdziału 8.4 — testy aplikacji mobilnej

Poniższy tekst zestawia wyniki wykonane na bieżącym kodzie. Przed wklejeniem do pracy trzeba ustalić numerację wymagań NF i uzupełnić brakujące pomiary. Kod aplikacji i testów zawiera lokalne, niezacommitowane zmiany względem commita `91d41e5`.

## Zakres i środowisko

Testy uruchomiono na moto g84 5G z Androidem 15 (API 35). Testy E2E Maestro korzystały z lokalnego backendu Supabase/PowerSync i osobnych kont testowych. Przebieg sprzętowy używał jednego fizycznego modułu wyświetlanego jako `GIMU Device`. Osobny wariant debug odtwarzał fragment nagrania IMU na wejściu aplikacji, pozostawiając rzeczywisty detektor faz, sesję treningową i zapis wyników.

## Podstawowe scenariusze użytkowania

Automatyczne scenariusze E2E potwierdziły nawigację między logowaniem, rejestracją i odzyskiwaniem hasła; utworzenie konta i szablonu ćwiczenia; ponowne logowanie; otwarcie historii, statystyk, listy urządzeń i instrukcji montażu. Z jednym fizycznym modułem aplikacja wykonała skanowanie BLE, połączyła się, pokazała aktywny odbiór próbek oraz poprawnie rozłączyła urządzenie. W kolejnym przebiegu rozpoczęto i zakończono serię, zapisano trening, otwarto raport i potwierdzono wpis w historii. Wyniki tych przebiegów opisuje [raport Maestro](MAESTRO.md).

Test odtwarzający zapisane dane IMU dodatkowo potwierdził przejście przez analizę, zapis serii i raport. W jednym przebiegu aplikacja pokazała jedno automatycznie wykryte powtórzenie i wykres przyspieszenia. Ten wynik nie stanowi porównania liczby powtórzeń ani wartości dynamiki z oznaczeniami referencyjnymi pełnego nagrania. Działań z dwoma modułami i symetrii nie objęto bieżącym zakresem.

## Poprawność prezentacji i responsywność

Testy ekranów Compose sprawdziły wyświetlanie stanów treningu, danych na żywo, raportu, wykresów i korekt serii przy kontrolowanych danych. Testy E2E potwierdziły, że raport można otworzyć po zakończeniu treningu. W przekazanych wynikach pomiarów zmiany fazy docierały do podglądu na żywo z opóźnieniem o medianie **0,74 s** i maksimum **1,36 s** względem ruchu. Wskazaną przyczyną jest stałe opóźnienie wygładzania w detektorze faz. Raport serii był gotowy około **1 s** po naciśnięciu zakończenia serii. Są to istniejące pomiary z przekazanego fragmentu dokumentacji, a nie wynik obecnego przebiegu Maestro.

Osobny pomiar responsywności na bieżącym kodzie wykonano podczas aktywnego odbioru próbek z jednego fizycznego modułu. W 10 próbach czas od akcji „Rozpocznij serię” do pierwszego rysowania stanu przygotowania miał medianę **27,5 ms** i maksimum **139,3 ms**. Dla akcji „Zakończ serię” do pierwszego rysowania stanu kończenia mediana wyniosła **23,4 ms**, a maksimum **32,2 ms**. Metodę i pojedyncze wyniki zawiera [raport responsywności](POMIAR_RESPONSYWNOSCI_UI.md). NF06 dotyczy dwóch modułów, więc pomiar z jednym modułem nie stanowi pełnej weryfikacji tego wymagania.

## Nieprawidłowe działania użytkownika

Testy jednostkowe i ekranów sprawdziły walidację formularzy oraz stany bez dostępnego modułu, błędów i pustych danych. Przebieg sprzętowy potwierdził rozłączenie na żądanie użytkownika. Nie wykonano próby nagłej utraty połączenia w trakcie serii; została pominięta w bieżącym zakresie testów. Opis istniejącego zachowania po utracie łącza w punkcie 8.2.3 nie zastępuje nowego wyniku testu E2E.

## Pokrycie i dokumentacja kodu

Pełny przebieg bez filtra zaliczył 279 testów JVM i 146 testów Androida. Raport JaCoCo wskazał 4326 pokrytych z 4756 wykonywalnych linii frontendu, czyli 90,96%, powyżej wymaganego progu 90%. Wykonano zadanie `:app:verifyFrontendCoverage`, które zakończyło się powodzeniem. Szczegóły metryki i sposób uruchomienia zawiera [raport testów Compose](TESTY_COMPOSE.md). Dokumentację API wygenerowano z KDoc za pomocą Dokka; polecenie i lokalizację HTML zawiera [instrukcja Dokka](DOKKA.md).

## Kwestie do rozstrzygnięcia przed publikacją

- Zweryfikować numer wymagania dotyczącego czasu gotowości raportu: w przekazanym fragmencie pada NF03, natomiast aktualny katalog wiąże ten limit z NF05.
- Ustalić, czy podgląd faz podlega limitowi NF07 równemu 200 ms. Jeśli tak, podane wcześniej 0,74 s i 1,36 s wymagają jawnej oceny jako przekroczenie limitu.
- Powiązać wcześniej podane pomiary faz i czasu raportu z protokołem, konfiguracją oraz wersją aplikacji. Test dwóch fizycznych modułów wyłączono z bieżącego zakresu; pełne NF06 pozostaje niezweryfikowane.
