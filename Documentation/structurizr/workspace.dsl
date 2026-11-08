workspace "GIMU — architektura i wymagania" "Model C4 i diagramy wymagań systemu GIMU. C1 i C2 według stanu implementacji (2026-11-02), C3, widoki dynamiczne i wymagania – wersja projektowa (2026-10-24)." {
    model {
        athlete = person "Osoba ćwicząca" "Konfiguruje ćwiczenia, wykonuje serie, analizuje historię i raporty."
        coach = person "Trener / fizjoterapeuta" "Interpretacja wyników okazywanych przez ćwiczącego; bez założenia o osobnym dostępie do jego konta."
        supabase = softwareSystem "Supabase" "Zewnętrzna platforma backendowa: konta i logowanie (Supabase Auth), REST API do bazy PostgreSQL (PostgREST) z kontrolą dostępu oraz hosting bazy danych GIMU." {
            tags "External"
        }
        powersync = softwareSystem "PowerSync" "Zewnętrzna usługa synchronizacji: replikuje dane z PostgreSQL do lokalnych baz SQLite na telefonach według reguł synchronizacji (każdy użytkownik dostaje swoje dane i szablony udostępnione)." {
            tags "External"
        }
        gimu = softwareSystem "GIMU" "System pomiaru i analizy ćwiczeń siłowych: moduły IMU, aplikacja mobilna z analizą ruchu i synchronizowana baza wyników." {
            mobile = container "Aplikacja Android" "Szablony ćwiczeń, trening z podglądem na żywo, podsumowania z korektą wyników, historia i statystyki. Zawiera moduł analizy ruchu działający na telefonie: powtórzenia, dynamika, pauzy i symetria lewej/prawej strony." "Kotlin / Jetpack Compose / MVVM / Hilt" {
                ui = component "Interfejs użytkownika" "Ekrany szablonów, połączeń, serii, historii i raportów." "Jetpack Compose"
                vm = component "Warstwa prezentacji" "Stan ekranów, akcje użytkownika i obserwacja strumieni danych." "Kotlin ViewModel / MVVM"
                exercise = component "Sterowanie wykonaniem ćwiczenia" "Cykl życia wykonania ćwiczenia i kolejnych serii pomiarowych." "Kotlin / Use cases"
                templates = component "Konfiguracja szablonów" "Parametry analizy, przypisanie modułów do miejsc montażu i ustawienia pauzy." "Kotlin"
                ble = component "Menedżer BLE" "Skanowanie, równoczesne połączenia, odbiór i sygnalizacja błędów." "Android BLE / GATT"
                timeAlign = component "Synchronizacja czasu" "Dopasowanie próbek z wielu modułów na podstawie identyfikatorów i znaczników czasu." "Kotlin"
                record = component "Rejestrator serii" "Buforowanie danych, przypisanie do serii, metadane i lokalny zapis." "Kotlin / coroutines"
                analysis = component "Analiza ruchu" "Detekcja powtórzeń i pauz, dynamika oraz porównanie symetrii." "Kotlin / algorytmy sygnałowe"
                reports = component "Generator raportów" "Zestaw wyników analizy jednej serii; porównania między seriami." "Kotlin"
                charts = component "Wizualizacja i podgląd" "Wykresy, bieżące wskaźniki ruchu i odczyt historii." "Jetpack Compose"
                audio = component "Powiadomienia dźwiękowe" "Sygnał osiągnięcia zadanego progu czasu pauzy." "Android audio"
                repo = component "Repozytoria danych" "Granica dostępu do trwałych danych: szablonów, ćwiczeń z wynikami i surowych próbek." "Repository / PowerSync SQLite"
                accountsSync = component "Konta i synchronizacja" "Supabase Auth, PowerSync SDK, uzgadnianie zmian i obsługa trybu offline." "Kotlin / Supabase / PowerSync"
            }
            localDb = container "Lokalna baza danych" "Kopia danych użytkownika na telefonie: szablony, ćwiczenia z wynikami (JSON) i surowe próbki IMU. Aplikacja działa na niej także bez internetu; zmiany czekają w kolejce wysyłki." "SQLite / PowerSync SDK" {
                tags "Database"
            }
            gimuDb = container "Baza danych GIMU" "Dane wszystkich użytkowników: moduły (DEVICE), szablony (EXERCISE_TEMPLATE, EXERCISE_TEMPLATE_DEVICE), ćwiczenia z wynikiem w JSON (EXERCISE) i surowe próbki IMU (DATA)." "PostgreSQL / schemat app / hosting Supabase" {
                tags "Database"
            }
            firmware = container "Firmware modułu XIAO" "Program działający na każdym module pomiarowym (jeden egzemplarz na urządzenie): odczyt BMI270 i wysyłanie próbek przez BLE; częstotliwość nadawania ustawia aplikacja (domyślnie 10 Hz, podczas treningu 100 Hz)." "C++ / Arduino (ArduinoBLE, SparkFun BMI270) / nRF52840" {
                fwState = component "Sterownik stanów" "Przełączanie stanu bezczynności, parowania, połączenia i pomiaru." "C++ / FSM"
                fwImu = component "Sterownik BMI270" "Odczyt przyspieszeń i prędkości kątowych w osiach X, Y, Z." "C++ / I²C"
                fwSampler = component "Harmonogram próbkowania" "Wyzwalanie próbek z docelową częstotliwością co najmniej 100 Hz." "C++"
                fwPackets = component "Kodowanie pakietów" "Identyfikator urządzenia, znacznik czasu, numer próbki i dane IMU." "C++ / BLE payload"
                fwBLE = component "Serwer BLE" "Reklamowanie, parowanie / połączenie i przekazywanie pakietów." "C++ / BLE GATT"
                fwPower = component "Zarządzanie energią" "Obsługa przełącznika i trybu obniżonego poboru energii." "C++"
                fwIdentity = component "Tożsamość modułu" "Udostępnia stabilny identyfikator źródła danych pomiarowych." "C++"
            }
        }
        // Powiązania na poziomie systemów (widok C1). Zdefiniowane przed powiązaniami kontenerów, żeby Structurizr
        // nie wyprowadzał ich sam z niższych poziomów – wtedy etykieta na C1 byłaby kopią pierwszego takiego powiązania.
        athlete -> gimu "Prowadzi trening z modułami pomiarowymi, przegląda wyniki, historię i statystyki"
        coach -> gimu "Ogląda wyniki pokazane przez ćwiczącego"
        gimu -> supabase "Loguje użytkowników i wysyła zmiany zapisane na telefonie" "HTTPS / TLS"
        gimu -> powersync "Pobiera zmiany do lokalnej bazy na telefonie" "HTTPS / TLS"
        supabase -> gimu "Zapisuje zmiany w bazie danych GIMU" "SQL"
        powersync -> gimu "Odczytuje zmiany z bazy danych GIMU" "Replikacja logiczna PostgreSQL"
        // Powiązania kontenerów (widok C2).
        athlete -> mobile "Tworzy szablony, prowadzi trening, poprawia wyniki, przegląda historię i statystyki" "Ekran dotykowy"
        athlete -> firmware "Zakłada moduły (jeden albo dwa: lewa i prawa strona) i wykonuje ćwiczenie"
        coach -> mobile "Analizuje dane okazywane przez ćwiczącego" "UI"
        mobile -> firmware "Łączy się z modułami i ustawia częstotliwość nadawania" "BLE GATT write"
        firmware -> mobile "Strumień próbek IMU: ramka 17 B (czas µs, częstotliwość, 3× przyspieszenie, 3× prędkość kątowa)" "BLE GATT notify"
        mobile -> localDb "Czyta i zapisuje szablony, ćwiczenia, wyniki i surowe próbki" "SQL / PowerSync SDK"
        mobile -> supabase "Logowanie i rejestracja; wysyłka lokalnych zmian (upsert / delete)" "HTTPS / Supabase Auth, PostgREST"
        mobile -> powersync "Pobiera zmiany z serwera do lokalnej bazy (token JWT użytkownika)" "HTTPS / PowerSync SDK"
        supabase -> gimuDb "Zapisuje zmiany wysłane przez aplikację (z kontrolą dostępu)" "SQL"
        powersync -> gimuDb "Odczytuje zmiany do synchronizacji" "Replikacja logiczna PostgreSQL"
        powersync -> supabase "Weryfikuje tokeny użytkowników wydane przez Supabase Auth" "JWT"
        // Zależności komponentów aplikacji mobilnej.
        athlete -> ui "Korzysta z ekranów"
        coach -> ui "Ogląda przedstawione wyniki"
        ui -> vm "Wysyła akcje i obserwuje stan"
        vm -> exercise "Rozpoczyna i kończy wykonania / serie"
        vm -> templates "Modyfikuje szablony"
        vm -> charts "Wybiera wizualizacje i wyniki"
        vm -> reports "Wyświetla raporty i porównania"
        vm -> accountsSync "Logowanie i synchronizacja"
        vm -> ble "Wyszukiwanie i zarządzanie połączeniami"
        exercise -> ble "Steruje transmisją podczas serii"
        exercise -> record "Otwiera i zamyka zapis serii"
        exercise -> repo "Wczytuje / zapisuje wykonanie i serie"
        templates -> repo "Utrwala szablony i konfiguracje"
        ble -> firmware "Steruje modułami poprzez BLE"
        firmware -> ble "Dostarcza pakiety pomiarowe"
        ble -> timeAlign "Przekazuje odebrane próbki i czas odbioru"
        timeAlign -> record "Przekazuje próbki znormalizowane czasowo"
        record -> analysis "Podaje strumień do analizy"
        record -> repo "Utrwala serie, próbki i metadane"
        analysis -> reports "Przekazuje cechy, zdarzenia i metryki"
        analysis -> charts "Aktualizuje wyniki bieżące"
        analysis -> audio "Wyzwala sygnał przekroczenia progu pauzy"
        reports -> repo "Zapisuje raporty serii"
        charts -> repo "Pobiera historię do wykresów"
        repo -> localDb "Operacje relacyjne"
        accountsSync -> repo "Korzysta z lokalnych danych"
        accountsSync -> powersync "Replikuje dane przez SDK"
        accountsSync -> supabase "Uwierzytelnia i wysyła dopuszczone zmiany"
        // Zależności wewnątrz firmware.
        fwPower -> fwState "Zmienia tryb zasilania / aktywności"
        fwState -> fwSampler "Uruchamia / zatrzymuje pomiary"
        fwState -> fwBLE "Zarządza reklamowaniem i połączeniem"
        fwSampler -> fwImu "Odczytuje rejestry czujnika"
        fwSampler -> fwPackets "Dostarcza wartości z czasem próbki"
        fwIdentity -> fwPackets "Dołącza identyfikator modułu"
        fwPackets -> fwBLE "Dostarcza gotowe pakiety"
        fwBLE -> mobile "Wysyła dane i zdarzenia połączenia"
        // Model wymagań jako elementy niestandardowe, niezależne od hierarchii C4.
        rq = element "Wymagania systemu GIMU" "Korzeń wymagań" "Komplet: 31 funkcjonalnych oraz 16 niefunkcjonalnych." {
            tags "ReqRoot"
        }
        rqF = element "F. Wymagania funkcjonalne" "Klasa wymagań" "Zachowania i funkcje systemu (F01-F31)." {
            tags "ReqFamilyF"
        }
        rqNF = element "NF. Wymagania niefunkcjonalne" "Klasa wymagań" "Warunki jakościowe, ograniczenia i bezpieczeństwo (NF01-NF16)." {
            tags "ReqFamilyN"
        }
        rqFDevice = element "F01-F04 · Moduły i BLE" "Grupa wymagań" "Moduły pomiarowe i komunikacja." {
            tags "ReqGroupF"
        }
        rqFApp = element "F05-F19 · Aplikacja" "Grupa wymagań" "Aplikacja mobilna." {
            tags "ReqGroupF"
        }
        rqFAnalysis = element "F20-F26 · Analiza" "Grupa wymagań" "Moduł analizy ruchu." {
            tags "ReqGroupF"
        }
        rqFCloud = element "F27-F31 · Konta i synchronizacja" "Grupa wymagań" "Konta użytkowników i synchronizacja danych." {
            tags "ReqGroupF"
        }
        rqNFPerf = element "NF01-NF08 · Wydajność" "Grupa wymagań" "Wydajność i dokładność pomiarów." {
            tags "ReqGroupN"
        }
        rqNFReliability = element "NF09-NF12 · Niezawodność" "Grupa wymagań" "Niezawodność i integralność danych." {
            tags "ReqGroupN"
        }
        rqNFMaint = element "NF13-NF14 · Kompatybilność" "Grupa wymagań" "Kompatybilność i utrzymywalność." {
            tags "ReqGroupN"
        }
        rqNFSecurity = element "NF15-NF16 · Bezpieczeństwo" "Grupa wymagań" "Bezpieczeństwo." {
            tags "ReqGroupN"
        }
        rF01 = element "F01 · Tryby pracy modułu" "Wymaganie" "System umożliwia przełączanie modułów pomiarowych pomiędzy trybem aktywnym a trybem uśpienia w celu ograniczenia zużycia energii." {
            tags "ReqF"
        }
        rF02 = element "F02 · Pomiar IMU 3D" "Wymaganie" "Moduły pomiarowe rejestrują wartości przyspieszenia i prędkości kątowej w trzech osiach za pomocą czujników IMU." {
            tags "ReqF"
        }
        rF03 = element "F03 · Transmisja BLE" "Wymaganie" "System umożliwia przesyłanie danych pomiarowych z modułów do aplikacji mobilnej za pośrednictwem Bluetooth Low Energy." {
            tags "ReqF"
        }
        rF04 = element "F04 · Identyfikacja modułu" "Wymaganie" "System umożliwia jednoznaczną identyfikację poszczególnych modułów pomiarowych w celu rozróżniania źródeł odbieranych danych." {
            tags "ReqF"
        }
        rF05 = element "F05 · Skanowanie BLE" "Wymaganie" "Aplikacja umożliwia wyszukiwanie dostępnych modułów pomiarowych znajdujących się w zasięgu Bluetooth." {
            tags "ReqF"
        }
        rF06 = element "F06 · Wiele połączeń" "Wymaganie" "Aplikacja umożliwia jednoczesne nawiązywanie i utrzymywanie połączenia z co najmniej dwoma modułami pomiarowymi." {
            tags "ReqF"
        }
        rF07 = element "F07 · Stan połączeń" "Wymaganie" "Aplikacja umożliwia wyświetlanie statusu połączenia z poszczególnymi modułami pomiarowymi oraz ich rozłączanie." {
            tags "ReqF"
        }
        rF08 = element "F08 · Synchronizacja próbek" "Wymaganie" "System odbiera dane pomiarowe z podłączonych modułów i umożliwia ich synchronizację czasową na podstawie znaczników czasu przypisanych do pomiarów." {
            tags "ReqF"
        }
        rF09 = element "F09 · Zapis lokalny" "Wymaganie" "Aplikacja umożliwia lokalne zapisywanie zarejestrowanych danych pomiarowych i wyników analizy." {
            tags "ReqF"
        }
        rF10 = element "F10 · Wykresy i zestawienia" "Wymaganie" "Aplikacja umożliwia wizualizację zarejestrowanych parametrów ruchu w formie wykresów i zestawień." {
            tags "ReqF"
        }
        rF11 = element "F11 · Historia ćwiczeń" "Wymaganie" "Aplikacja umożliwia przeglądanie historii wykonanych ćwiczeń wraz z wynikami analizy poszczególnych serii." {
            tags "ReqF"
        }
        rF12 = element "F12 · Utrata BLE" "Wymaganie" "Aplikacja wykrywa utratę połączenia z modułem pomiarowym podczas trwającej serii i informuje o tym użytkownika." {
            tags "ReqF"
        }
        rF13 = element "F13 · Tworzenie szablonów" "Wymaganie" "Aplikacja umożliwia tworzenie szablonów ćwiczeń oraz określanie parametrów ruchu podlegających analizie." {
            tags "ReqF"
        }
        rF14 = element "F14 · Konfiguracja pauzy" "Wymaganie" "Aplikacja umożliwia określenie progowego czasu trwania pauzy oraz konfigurację powiadomień dźwiękowych w ramach szablonu ćwiczenia." {
            tags "ReqF"
        }
        rF15 = element "F15 · Alarm czasu pauzy" "Wymaganie" "Aplikacja umożliwia dźwiękowe powiadamianie użytkownika o osiągnięciu wcześniej określonego czasu trwania pauzy podczas wykonywania serii ćwiczenia." {
            tags "ReqF"
        }
        rF16 = element "F16 · Podgląd na żywo" "Wymaganie" "Aplikacja umożliwia wyświetlanie wybranych parametrów ruchu i wyników bieżącej analizy w czasie rzeczywistym podczas wykonywania serii ćwiczenia." {
            tags "ReqF"
        }
        rF17 = element "F17 · Sterowanie seriami" "Wymaganie" "Aplikacja umożliwia rozpoczęcie i zakończenie ćwiczenia na podstawie wybranego szablonu oraz osobne rozpoczynanie i kończenie poszczególnych serii pomiarowych w ramach tego ćwiczenia." {
            tags "ReqF"
        }
        rF18 = element "F18 · CRUD szablonów" "Wymaganie" "Aplikacja umożliwia przeglądanie, edytowanie i usuwanie utworzonych przez użytkownika szablonów ćwiczeń." {
            tags "ReqF"
        }
        rF19 = element "F19 · Miejsca montażu" "Wymaganie" "Aplikacja umożliwia przypisywanie modułów pomiarowych do określonych miejsc ich montażu w ramach konfiguracji ćwiczenia." {
            tags "ReqF"
        }
        rF20 = element "F20 · Detekcja powtórzeń" "Wymaganie" "System umożliwia automatyczną identyfikację poszczególnych powtórzeń w ramach serii ćwiczenia na podstawie danych z modułów pomiarowych." {
            tags "ReqF"
        }
        rF21 = element "F21 · Detekcja pauz" "Wymaganie" "System umożliwia wykrywanie pauz występujących podczas wykonywania serii ćwiczenia oraz określanie czasu ich trwania." {
            tags "ReqF"
        }
        rF22 = element "F22 · Dynamika ruchu" "Wymaganie" "System umożliwia analizę dynamiki ruchu w poszczególnych seriach ćwiczenia na podstawie zarejestrowanych wartości przyspieszenia i prędkości kątowej." {
            tags "ReqF"
        }
        rF23 = element "F23 · Symetria ruchu" "Wymaganie" "System umożliwia analizę symetrii ruchu poprzez porównanie danych pochodzących z modułów pomiarowych umieszczonych w odpowiednich, porównywanych obszarach ciała." {
            tags "ReqF"
        }
        rF24 = element "F24 · Raport serii" "Wymaganie" "System umożliwia generowanie odrębnego raportu zawierającego wyniki analizy każdej zakończonej serii ćwiczenia." {
            tags "ReqF"
        }
        rF25 = element "F25 · Porównanie serii" "Wymaganie" "System umożliwia porównywanie wyników analizy wybranych serii pochodzących z tego samego lub różnych wykonań ćwiczenia." {
            tags "ReqF"
        }
        rF26 = element "F26 · Metadane próbek" "Wymaganie" "System zapisuje dane pomiarowe z zachowaniem informacji o przynależności poszczególnych pomiarów do serii oraz ich źródłach i znacznikach czasu." {
            tags "ReqF"
        }
        rF27 = element "F27 · Rejestracja i logowanie" "Wymaganie" "System umożliwia rejestrację konta użytkownika oraz logowanie i wylogowanie z aplikacji." {
            tags "ReqF"
        }
        rF28 = element "F28 · Własność danych" "Wymaganie" "System umożliwia powiązanie utworzonych szablonów ćwiczeń, zapisanych wykonań ćwiczeń oraz wyników ich analizy z kontem użytkownika." {
            tags "ReqF"
        }
        rF29 = element "F29 · Synchronizacja chmurowa" "Wymaganie" "System umożliwia synchronizację danych użytkownika zapisanych lokalnie w aplikacji mobilnej ze zdalną bazą danych Supabase." {
            tags "ReqF"
        }
        rF30 = element "F30 · Dane na innym telefonie" "Wymaganie" "Aplikacja umożliwia pobieranie wcześniej zsynchronizowanych danych użytkownika po zalogowaniu się na to samo konto na innym urządzeniu mobilnym." {
            tags "ReqF"
        }
        rF31 = element "F31 · Praca bez internetu" "Wymaganie" "Aplikacja umożliwia rejestrowanie, analizowanie i lokalne zapisywanie danych pomiarowych z poszczególnych serii bez połączenia z internetem oraz ich późniejszą synchronizację po przywróceniu połączenia." {
            tags "ReqF"
        }
        rNF01 = element "NF01 · Próbkowanie ≥100 Hz" "Wymaganie" "Moduły pomiarowe zapewniają próbkowanie danych z czujników IMU z częstotliwością co najmniej 100 Hz dla każdego aktywnego modułu oraz przekazywanie zarejestrowanych próbek do aplikacji mobilnej." {
            tags "ReqN"
        }
        rNF02 = element "NF02 · Dostarczenie ≥95%" "Wymaganie" "System zapewnia skuteczne przesłanie do aplikacji mobilnej co najmniej 95% próbek zarejestrowanych przez każdy moduł pomiarowy w określonych warunkach testowych." {
            tags "ReqN"
        }
        rNF03 = element "NF03 · Błąd synchronizacji ≤50 ms" "Wymaganie" "System zapewnia synchronizację czasową danych pochodzących z różnych modułów pomiarowych z błędem nieprzekraczającym 50 ms." {
            tags "ReqN"
        }
        rNF04 = element "NF04 · Błąd pauzy ≤5%" "Wymaganie" "System wyznacza czas trwania pauz podczas wykonywania serii ćwiczenia z błędem względnym nieprzekraczającym 5% względem wartości referencyjnej dla pauz dłuższych niż 2 s." {
            tags "ReqN"
        }
        rNF05 = element "NF05 · Raport ≤10 s" "Wymaganie" "System generuje raport z analizy zarejestrowanej serii ćwiczenia w czasie nieprzekraczającym 10 sekund od jej zakończenia." {
            tags "ReqN"
        }
        rNF06 = element "NF06 · Interakcja ≤1 s" "Wymaganie" "Aplikacja zachowuje responsywność interfejsu podczas jednoczesnego odbierania i zapisywania danych z co najmniej dwóch modułów pomiarowych, umożliwiając obsługę podstawowych funkcji sterowania serią bez opóźnień przekraczających 1 sekundę." {
            tags "ReqN"
        }
        rNF07 = element "NF07 · Podgląd ≤200 ms" "Wymaganie" "Aplikacja zapewnia aktualizację podglądu wybranych parametrów ruchu w czasie rzeczywistym, z opóźnieniem nieprzekraczającym 200 ms od wykonania pomiaru stanowiącego podstawę prezentowanych informacji." {
            tags "ReqN"
        }
        rNF08 = element "NF08 · Oszczędzanie energii" "Wymaganie" "Pobór energii przez moduły pomiarowe w trybie uśpienia jest niższy niż podczas aktywnego wykonywania pomiarów." {
            tags "ReqN"
        }
        rNF09 = element "NF09 · Odporność na utratę BLE" "Wymaganie" "Utrata połączenia Bluetooth z jednym z modułów pomiarowych nie powoduje awarii aplikacji ani utraty wcześniej zapisanych danych." {
            tags "ReqN"
        }
        rNF10 = element "NF10 · Odporność na brak sieci" "Wymaganie" "Utrata połączenia internetowego w trakcie wykonywania serii nie powoduje przerwania pomiarów, lokalnego zapisywania danych ani analizy ruchu." {
            tags "ReqN"
        }
        rNF11 = element "NF11 · Spójność i deduplikacja" "Wymaganie" "System zapewnia spójność danych pomiędzy lokalną bazą danych a bazą Supabase, zapobiegając powstawaniu zduplikowanych wykonań ćwiczeń i wyników analizy podczas ponawiania synchronizacji." {
            tags "ReqN"
        }
        rNF12 = element "NF12 · Bezpieczne przerwanie sync" "Wymaganie" "Przerwanie synchronizacji z zewnętrzną bazą danych nie powoduje utraty danych zapisanych lokalnie." {
            tags "ReqN"
        }
        rNF13 = element "NF13 · Android 15+" "Wymaganie" "Aplikacja mobilna zapewnia kompatybilność z urządzeniami działającymi pod kontrolą systemu Android w wersji 15 lub nowszej." {
            tags "ReqN"
        }
        rNF14 = element "NF14 · Modułowość" "Wymaganie" "Architektura oprogramowania zapewnia rozdzielenie modułów komunikacji Bluetooth, rejestracji danych, analizy ruchu, lokalnego przechowywania danych oraz synchronizacji z Supabase, umożliwiając ich niezależne rozwijanie i testowanie." {
            tags "ReqN"
        }
        rNF15 = element "NF15 · Izolacja danych użytkownika" "Wymaganie" "System zapewnia, że użytkownik może uzyskiwać dostęp do danych przechowywanych w Supabase wyłącznie w zakresie, do którego posiada odpowiednie uprawnienia." {
            tags "ReqN"
        }
        rNF16 = element "NF16 · HTTPS/TLS" "Wymaganie" "Komunikacja aplikacji mobilnej z usługami Supabase odbywa się za pośrednictwem szyfrowanych połączeń HTTPS/TLS." {
            tags "ReqN"
        }
        rq -> rqF "obejmuje"
        rq -> rqNF "obejmuje"
        rqF -> rqFDevice "obejmuje"
        rqF -> rqFApp "obejmuje"
        rqF -> rqFAnalysis "obejmuje"
        rqF -> rqFCloud "obejmuje"
        rqNF -> rqNFPerf "obejmuje"
        rqNF -> rqNFReliability "obejmuje"
        rqNF -> rqNFMaint "obejmuje"
        rqNF -> rqNFSecurity "obejmuje"
        rqFDevice -> rF01 "obejmuje"
        rqFDevice -> rF02 "obejmuje"
        rqFDevice -> rF03 "obejmuje"
        rqFDevice -> rF04 "obejmuje"
        rqFApp -> rF05 "obejmuje"
        rqFApp -> rF06 "obejmuje"
        rqFApp -> rF07 "obejmuje"
        rqFApp -> rF08 "obejmuje"
        rqFApp -> rF09 "obejmuje"
        rqFApp -> rF10 "obejmuje"
        rqFApp -> rF11 "obejmuje"
        rqFApp -> rF12 "obejmuje"
        rqFApp -> rF13 "obejmuje"
        rqFApp -> rF14 "obejmuje"
        rqFApp -> rF15 "obejmuje"
        rqFApp -> rF16 "obejmuje"
        rqFApp -> rF17 "obejmuje"
        rqFApp -> rF18 "obejmuje"
        rqFApp -> rF19 "obejmuje"
        rqFAnalysis -> rF20 "obejmuje"
        rqFAnalysis -> rF21 "obejmuje"
        rqFAnalysis -> rF22 "obejmuje"
        rqFAnalysis -> rF23 "obejmuje"
        rqFAnalysis -> rF24 "obejmuje"
        rqFAnalysis -> rF25 "obejmuje"
        rqFAnalysis -> rF26 "obejmuje"
        rqFCloud -> rF27 "obejmuje"
        rqFCloud -> rF28 "obejmuje"
        rqFCloud -> rF29 "obejmuje"
        rqFCloud -> rF30 "obejmuje"
        rqFCloud -> rF31 "obejmuje"
        rqNFPerf -> rNF01 "obejmuje"
        rqNFPerf -> rNF02 "obejmuje"
        rqNFPerf -> rNF03 "obejmuje"
        rqNFPerf -> rNF04 "obejmuje"
        rqNFPerf -> rNF05 "obejmuje"
        rqNFPerf -> rNF06 "obejmuje"
        rqNFPerf -> rNF07 "obejmuje"
        rqNFPerf -> rNF08 "obejmuje"
        rqNFReliability -> rNF09 "obejmuje"
        rqNFReliability -> rNF10 "obejmuje"
        rqNFReliability -> rNF11 "obejmuje"
        rqNFReliability -> rNF12 "obejmuje"
        rqNFMaint -> rNF13 "obejmuje"
        rqNFMaint -> rNF14 "obejmuje"
        rqNFSecurity -> rNF15 "obejmuje"
        rqNFSecurity -> rNF16 "obejmuje"
    }
    views {
        systemContext gimu "C1_Kontekst" {
            title "C1 · Kontekst systemu GIMU"
            description "System GIMU jako całość, jego użytkownicy oraz zewnętrzne usługi Supabase i PowerSync."
            include gimu
            include athlete
            include coach
            include supabase
            include powersync
            autoLayout lr
        }
        container gimu "C2_Kontenery" {
            title "C2 · Kontenery i granice uruchomieniowe"
            description "Firmware modułów, aplikacja Android z analizą ruchu, lokalna baza na telefonie, baza danych GIMU oraz usługi Supabase i PowerSync."
            include athlete
            include coach
            include mobile
            include localDb
            include gimuDb
            include firmware
            include supabase
            include powersync
            autoLayout lr
        }
        component mobile "C3A_Pomiar" {
            title "C3 · Android: akwizycja i sterowanie"
            description "Uruchomienie serii, BLE, czas, pomiar, zapis."
            include athlete
            include ui
            include vm
            include exercise
            include ble
            include timeAlign
            include record
            include repo
            include localDb
            include firmware
            autoLayout lr
        }
        component mobile "C3B_Analiza" {
            title "C3 · Android: analiza i raportowanie"
            description "Analiza bieżąca, raport serii, wykresy i audio."
            include athlete
            include ui
            include vm
            include record
            include analysis
            include reports
            include charts
            include audio
            include repo
            include localDb
            autoLayout lr
        }
        component mobile "C3C_Dane" {
            title "C3 · Android: dane i synchronizacja"
            description "Szablony, repozytoria, baza lokalna i zewnętrzne usługi."
            include ui
            include vm
            include templates
            include exercise
            include repo
            include accountsSync
            include localDb
            include powersync
            include supabase
            autoLayout lr
        }
        component firmware "C3D_Firmware" {
            title "C3 · Firmware: moduł IMU"
            description "Stany urządzenia, odczyt BMI270, próbkowanie, kodowanie i transmisja."
            include fwState
            include fwImu
            include fwSampler
            include fwPackets
            include fwBLE
            include fwPower
            include fwIdentity
            include mobile
            autoLayout lr
        }
        dynamic mobile "D1_Seria" {
            title "D1 · Rejestracja i analiza serii"
            description "Scenariusz typowy. Nie jest protokołem BLE i nie przesądza algorytmów detekcji."
            athlete -> ui "Inicjuje serię według szablonu"
            ui -> vm "Przekazuje polecenie"
            vm -> exercise "Rozpoczyna serię"
            exercise -> ble "Włącza strumieniowanie"
            firmware -> ble "Wysyła pakiety IMU"
            ble -> timeAlign "Odczyt próbek i znaczników"
            timeAlign -> record "Dopasowuje czas między modułami"
            record -> analysis "Przekazuje próbki do analizy"
            analysis -> reports "Buduje wyniki końcowe"
            reports -> repo "Utrwala raport"
            repo -> localDb "Zapisuje metadane i raport"
            autoLayout lr
        }
        dynamic mobile "D2_Synchronizacja" {
            title "D2 · Synchronizacja po odzyskaniu sieci"
            description "Schemat logiczny; zapis chmurowy wymaga odrębnie skonfigurowanej autoryzowanej ścieżki uploadu."
            vm -> accountsSync "Inicjuje / obserwuje stan synchronizacji"
            accountsSync -> repo "Odczytuje lokalne zmiany"
            repo -> localDb "Udostępnia rekordy i stan"
            accountsSync -> supabase "Uwierzytelnia i wysyła zatwierdzone zmiany"
            accountsSync -> powersync "Odbiera repliki zmian"
            powersync -> supabase "Czyta zmiany udostępnione przez backend"
            autoLayout lr 400 250
        }
        custom "R0_Mapa" {
            title "R0 · Mapa wymagań"
            description "Hierarchia wymagań funkcjonalnych i niefunkcjonalnych."
            include rq
            include rqF
            include rqNF
            include rqFDevice
            include rqFApp
            include rqFAnalysis
            include rqFCloud
            include rqNFPerf
            include rqNFReliability
            include rqNFMaint
            include rqNFSecurity
            autoLayout lr 400 150
        }
        custom "R1_Moduly" {
            title "R1 · Wymagania F01-F04: moduły i BLE"
            description "Sterowanie, pomiar i transmisja."
            include rqFDevice
            include rF01
            include rF02
            include rF03
            include rF04
            autoLayout tb
        }
        custom "R2_Aplikacja_A" {
            title "R2 · Wymagania F05-F12: BLE i dane"
            description "Odbiór, zapis i stan połączeń."
            include rqFApp
            include rF05
            include rF06
            include rF07
            include rF08
            include rF09
            include rF10
            include rF11
            include rF12
            autoLayout tb
        }
        custom "R3_Aplikacja_B" {
            title "R3 · Wymagania F13-F19: sesje i szablony"
            description "Konfiguracja i sterowanie wykonywaniem ćwiczeń."
            include rqFApp
            include rF13
            include rF14
            include rF15
            include rF16
            include rF17
            include rF18
            include rF19
            autoLayout tb
        }
        custom "R4_Analiza" {
            title "R4 · Wymagania F20-F26: analiza"
            description "Powtórzenia, pauzy, dynamika i raporty."
            include rqFAnalysis
            include rF20
            include rF21
            include rF22
            include rF23
            include rF24
            include rF25
            include rF26
            autoLayout tb
        }
        custom "R5_Konta" {
            title "R5 · Wymagania F27-F31: konta i sync"
            description "Uwierzytelnianie, dostęp offline i replikacja."
            include rqFCloud
            include rF27
            include rF28
            include rF29
            include rF30
            include rF31
            autoLayout tb
        }
        custom "R6_Wydajnosc_A" {
            title "R6 · Wymagania NF01-NF04: dokładność"
            description "Częstotliwość, transmisja i błędy pomiaru."
            include rqNFPerf
            include rNF01
            include rNF02
            include rNF03
            include rNF04
            autoLayout tb
        }
        custom "R7_Wydajnosc_B" {
            title "R7 · Wymagania NF05-NF08: czas i energia"
            description "Czas odpowiedzi, podgląd i pobór energii."
            include rqNFPerf
            include rNF05
            include rNF06
            include rNF07
            include rNF08
            autoLayout tb
        }
        custom "R8_Niezawodnosc" {
            title "R8 · Wymagania NF09-NF12: niezawodność"
            description "Zanik BLE i internetu oraz spójność danych."
            include rqNFReliability
            include rNF09
            include rNF10
            include rNF11
            include rNF12
            autoLayout tb
        }
        custom "R9_Utrzymywalnosc" {
            title "R9 · Wymagania NF13-NF14: zgodność"
            description "Android i modularna budowa aplikacji."
            include rqNFMaint
            include rNF13
            include rNF14
            autoLayout tb
        }
        custom "R10_Bezpieczenstwo" {
            title "R10 · Wymagania NF15-NF16: bezpieczeństwo"
            description "Kontrola dostępu i połączenia HTTPS/TLS."
            include rqNFSecurity
            include rNF15
            include rNF16
            autoLayout tb
        }
        styles {
            element "Person" {
                shape Person
                background #334155
                color #FFFFFF
                width 400
                height 300
                fontSize 24
                stroke #3C6476
                strokeWidth 2
            }
            element "Software System" {
                shape RoundedBox
                background #102A43
                color #FFFFFF
                width 450
                height 300
                fontSize 24
                stroke #3C6476
                strokeWidth 2
            }
            element "Container" {
                shape RoundedBox
                background #17627D
                color #FFFFFF
                width 450
                height 300
                fontSize 24
                stroke #3C6476
                strokeWidth 2
            }
            element "Component" {
                shape RoundedBox
                background #137E99
                color #FFFFFF
                width 450
                height 300
                fontSize 24
                stroke #3C6476
                strokeWidth 2
            }
            element "External" {
                shape RoundedBox
                background #617386
                color #FFFFFF
                width 450
                height 300
                fontSize 24
                stroke #3C6476
                strokeWidth 2
            }
            element "Database" {
                shape Cylinder
                background #335B74
                color #FFFFFF
                width 450
                height 340
                fontSize 24
                stroke #3C6476
                strokeWidth 2
            }
            element "ReqRoot" {
                shape RoundedBox
                background #112B3C
                color #FFFFFF
                width 450
                height 300
                fontSize 24
                stroke #08AFCB
                strokeWidth 2
            }
            element "ReqFamilyF" {
                shape RoundedBox
                background #077B95
                color #FFFFFF
                width 450
                height 300
                fontSize 24
                stroke #08AFCB
                strokeWidth 2
            }
            element "ReqFamilyN" {
                shape RoundedBox
                background #55647A
                color #FFFFFF
                width 450
                height 300
                fontSize 24
                stroke #08AFCB
                strokeWidth 2
            }
            element "ReqGroupF" {
                shape RoundedBox
                background #116C83
                color #FFFFFF
                width 450
                height 300
                fontSize 24
                stroke #08AFCB
                strokeWidth 2
            }
            element "ReqGroupN" {
                shape RoundedBox
                background #526274
                color #FFFFFF
                width 450
                height 300
                fontSize 24
                stroke #08AFCB
                strokeWidth 2
            }
            element "ReqF" {
                shape RoundedBox
                background #D5F8FC
                color #102A43
                width 450
                height 220
                fontSize 24
                stroke #08AFCB
                strokeWidth 2
                metadata false
                description false
            }
            element "ReqN" {
                shape RoundedBox
                background #E7EDF4
                color #1F2937
                width 450
                height 220
                fontSize 24
                stroke #08AFCB
                strokeWidth 2
                metadata false
                description false
            }
            relationship "Relationship" {
                color "#597184"
                thickness 2
                fontSize 22
                width 260
            }
        }
    }
}
