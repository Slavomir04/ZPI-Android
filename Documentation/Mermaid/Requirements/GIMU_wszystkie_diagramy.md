# GIMU — diagramy wymagań (Mermaid / SysML)

Wersja polskojęzyczna oparta na **31 wymaganiach funkcjonalnych** i **16 wymaganiach niefunkcjonalnych** projektu.

- Węzły mają **pełny tytuł** (nazwa w cudzysłowie) i **szczegółowy opis** (`text`).
- Pola `risk` oraz `verifymethod` usunięto, ponieważ nie ma formalnej oceny ryzyka i nie jest potrzebna w tym schemacie.
- Słowa kluczowe Mermaid (`requirementDiagram`, `requirement`, `functionalRequirement`, `id`, `text`, `contains`, `traces`) muszą zostać po angielsku.
- `contains` na diagramie oznacza **zawiera**, a `traces` oznacza **jest powiązane z**.
- Jednym plikiem `.mmd` jest jeden diagram. Wstawiaj do podglądu po jednym pliku.

## Spis plików

- `00_F_przeglad.mmd`
- `00_NF_przeglad.mmd`
- `01_F_moduly_pomiarowe.mmd`
- `02_F_aplikacja_mobilna.mmd`
- `03_F_analiza_ruchu.mmd`
- `04_F_konta_synchronizacja.mmd`
- `05_NF_wydajnosc.mmd`
- `06_NF_niezawodnosc.mmd`
- `07_NF_kompatybilnosc.mmd`
- `08_NF_bezpieczenstwo.mmd`
- `09_powiazania_F_NF.mmd`

## Kody źródłowe

### 00_F_przeglad.mmd

```mermaid
requirementDiagram
    direction LR
    %% Nazwy wymagań są ich tytułami, pole text zawiera opis.
    %% Identyfikatory odsyłają do ostatecznej specyfikacji GIMU.

    requirement "Wymagania funkcjonalne systemu GIMU" {
        id: "F"
        text: "System umożliwia współpracę modułów pomiarowych z aplikacją mobilną, analizę ćwiczeń i serii oraz obsługę kont i synchronizacji danych."
    }

    requirement "Moduły pomiarowe i komunikacja" {
        id: "F1-F4"
        text: "Wymagania dotyczące rejestrowania danych z czujników IMU, transmisji Bluetooth Low Energy, rozpoznawania modułów pomiarowych oraz przełączania trybów ich pracy."
    }

    requirement "Aplikacja mobilna" {
        id: "F5-F19"
        text: "Wymagania obejmują obsługę połączeń z modułami, konfigurację szablonów, zarządzanie ćwiczeniami i seriami, podgląd bieżących wyników oraz historię pomiarów."
    }

    requirement "Moduł analizy ruchu" {
        id: "F20-F26"
        text: "Wymagania obejmują wykrywanie powtórzeń i pauz, analizę dynamiki oraz symetrii ruchu, generowanie raportów dla serii i porównywanie wyników."
    }

    requirement "Konta użytkowników i synchronizacja danych" {
        id: "F27-F31"
        text: "Wymagania dotyczące rejestracji i logowania, powiązania danych z kontem, przechowywania lokalnego, pracy bez internetu oraz synchronizacji z Supabase."
    }

    %% contains oznacza relację zawierania (słowo kluczowe Mermaid).
    "Wymagania funkcjonalne systemu GIMU" - contains -> "Moduły pomiarowe i komunikacja"
    "Wymagania funkcjonalne systemu GIMU" - contains -> "Aplikacja mobilna"
    "Wymagania funkcjonalne systemu GIMU" - contains -> "Moduł analizy ruchu"
    "Wymagania funkcjonalne systemu GIMU" - contains -> "Konta użytkowników i synchronizacja danych"
```

### 00_NF_przeglad.mmd

```mermaid
requirementDiagram
    direction LR
    %% Nazwy wymagań są ich tytułami, pole text zawiera opis.
    %% Identyfikatory odsyłają do ostatecznej specyfikacji GIMU.

    requirement "Wymagania niefunkcjonalne systemu GIMU" {
        id: "NF"
        text: "System spełnia wymagania dotyczące wydajności, dokładności pomiarów, niezawodności, kompatybilności oprogramowania oraz bezpieczeństwa danych."
    }

    requirement "Wydajność i dokładność pomiarów" {
        id: "NF1-NF8"
        text: "Wymagania określają częstotliwość próbkowania, skuteczność transmisji danych, dokładność synchronizacji i pomiaru pauz, czasy reakcji aplikacji oraz oszczędność energii."
    }

    requirement "Niezawodność i integralność danych" {
        id: "NF9-NF12"
        text: "Wymagania określają zachowanie aplikacji przy utracie Bluetooth i internetu oraz ochronę danych lokalnych i ich spójność podczas synchronizacji z Supabase."
    }

    requirement "Kompatybilność i utrzymywalność" {
        id: "NF13-NF14"
        text: "Wymagania określają minimalną wersję systemu Android oraz podział aplikacji na niezależne, możliwe do rozwijania i testowania moduły."
    }

    requirement "Bezpieczeństwo" {
        id: "NF15-NF16"
        text: "Wymagania dotyczą kontroli uprawnień dostępu do danych użytkownika przechowywanych w Supabase oraz szyfrowania komunikacji pomiędzy aplikacją i usługami zdalnymi."
    }

    %% contains oznacza relację zawierania (słowo kluczowe Mermaid).
    "Wymagania niefunkcjonalne systemu GIMU" - contains -> "Wydajność i dokładność pomiarów"
    "Wymagania niefunkcjonalne systemu GIMU" - contains -> "Niezawodność i integralność danych"
    "Wymagania niefunkcjonalne systemu GIMU" - contains -> "Kompatybilność i utrzymywalność"
    "Wymagania niefunkcjonalne systemu GIMU" - contains -> "Bezpieczeństwo"
```

### 01_F_moduly_pomiarowe.mmd

```mermaid
requirementDiagram
    direction TB
    %% Pełne polskie tytuły i opisy wymagań.
    %% Pola oceny ryzyka i metody weryfikacji pominięto celowo.

    requirement "Moduły pomiarowe i komunikacja" {
        id: "F1-F4"
        text: "Wymagania dotyczące rejestrowania danych z czujników IMU, transmisji Bluetooth Low Energy, rozpoznawania modułów pomiarowych oraz przełączania trybów ich pracy."
    }

    functionalRequirement "Tryb aktywny i tryb uśpienia" {
        id: "F1"
        text: "System umożliwia przełączanie modułów pomiarowych pomiędzy trybem aktywnym a trybem uśpienia w celu ograniczenia zużycia energii."
    }

    functionalRequirement "Rejestrowanie danych przez czujniki IMU" {
        id: "F2"
        text: "Moduły pomiarowe rejestrują wartości przyspieszenia i prędkości kątowej w trzech osiach za pomocą czujników IMU."
    }

    functionalRequirement "Przesyłanie danych przez Bluetooth Low Energy" {
        id: "F3"
        text: "System umożliwia przesyłanie danych pomiarowych z modułów do aplikacji mobilnej za pośrednictwem Bluetooth Low Energy."
    }

    functionalRequirement "Jednoznaczna identyfikacja modułów" {
        id: "F4"
        text: "System umożliwia jednoznaczną identyfikację poszczególnych modułów pomiarowych w celu rozróżniania źródeł odbieranych danych."
    }

    %% Hierarchia wymagań: kategoria zawiera wymagania szczegółowe.
    "Moduły pomiarowe i komunikacja" - contains -> "Tryb aktywny i tryb uśpienia"
    "Moduły pomiarowe i komunikacja" - contains -> "Rejestrowanie danych przez czujniki IMU"
    "Moduły pomiarowe i komunikacja" - contains -> "Przesyłanie danych przez Bluetooth Low Energy"
    "Moduły pomiarowe i komunikacja" - contains -> "Jednoznaczna identyfikacja modułów"
```

### 02_F_aplikacja_mobilna.mmd

```mermaid
requirementDiagram
    direction TB
    %% Pełne polskie tytuły i opisy wymagań.
    %% Pola oceny ryzyka i metody weryfikacji pominięto celowo.

    requirement "Aplikacja mobilna" {
        id: "F5-F19"
        text: "Wymagania obejmują obsługę połączeń z modułami, konfigurację szablonów, zarządzanie ćwiczeniami i seriami, podgląd bieżących wyników oraz historię pomiarów."
    }

    functionalRequirement "Wyszukiwanie modułów pomiarowych" {
        id: "F5"
        text: "Aplikacja umożliwia wyszukiwanie dostępnych modułów pomiarowych znajdujących się w zasięgu Bluetooth."
    }

    functionalRequirement "Jednoczesne połączenie z wieloma modułami" {
        id: "F6"
        text: "Aplikacja umożliwia jednoczesne nawiązywanie i utrzymywanie połączenia z co najmniej dwoma modułami pomiarowymi."
    }

    functionalRequirement "Wyświetlanie i zarządzanie połączeniami" {
        id: "F7"
        text: "Aplikacja umożliwia wyświetlanie statusu połączenia z poszczególnymi modułami pomiarowymi oraz ich rozłączanie."
    }

    functionalRequirement "Odbiór i synchronizacja czasowa danych" {
        id: "F8"
        text: "System odbiera dane pomiarowe z podłączonych modułów i umożliwia ich synchronizację czasową na podstawie znaczników czasu przypisanych do pomiarów."
    }

    functionalRequirement "Lokalny zapis danych pomiarowych i wyników" {
        id: "F9"
        text: "Aplikacja umożliwia lokalne zapisywanie zarejestrowanych danych pomiarowych i wyników analizy."
    }

    functionalRequirement "Wizualizacja zarejestrowanych parametrów" {
        id: "F10"
        text: "Aplikacja umożliwia wizualizację zarejestrowanych parametrów ruchu w formie wykresów i zestawień."
    }

    functionalRequirement "Historia wykonanych ćwiczeń" {
        id: "F11"
        text: "Aplikacja umożliwia przeglądanie historii wykonanych ćwiczeń wraz z wynikami analizy poszczególnych serii."
    }

    functionalRequirement "Wykrywanie utraty połączenia" {
        id: "F12"
        text: "Aplikacja wykrywa utratę połączenia z modułem pomiarowym podczas trwającej serii i informuje o tym użytkownika."
    }

    functionalRequirement "Tworzenie szablonów ćwiczeń" {
        id: "F13"
        text: "Aplikacja umożliwia tworzenie szablonów ćwiczeń oraz określanie parametrów ruchu podlegających analizie."
    }

    functionalRequirement "Konfiguracja progowego czasu pauzy" {
        id: "F14"
        text: "Aplikacja umożliwia określenie progowego czasu trwania pauzy oraz konfigurację powiadomień dźwiękowych w ramach szablonu ćwiczenia."
    }

    functionalRequirement "Powiadomienia dźwiękowe o pauzach" {
        id: "F15"
        text: "Aplikacja umożliwia dźwiękowe powiadamianie użytkownika o osiągnięciu wcześniej określonego czasu trwania pauzy podczas wykonywania serii ćwiczenia."
    }

    functionalRequirement "Podgląd ruchu w czasie rzeczywistym" {
        id: "F16"
        text: "Aplikacja umożliwia wyświetlanie wybranych parametrów ruchu i wyników bieżącej analizy w czasie rzeczywistym podczas wykonywania serii ćwiczenia."
    }

    functionalRequirement "Rozpoczynanie i kończenie ćwiczeń oraz serii" {
        id: "F17"
        text: "Aplikacja umożliwia rozpoczęcie i zakończenie ćwiczenia na podstawie wybranego szablonu oraz osobne rozpoczynanie i kończenie poszczególnych serii pomiarowych w ramach tego ćwiczenia."
    }

    functionalRequirement "Zarządzanie szablonami ćwiczeń" {
        id: "F18"
        text: "Aplikacja umożliwia przeglądanie, edytowanie i usuwanie utworzonych przez użytkownika szablonów ćwiczeń."
    }

    functionalRequirement "Przypisywanie modułów do miejsc montażu" {
        id: "F19"
        text: "Aplikacja umożliwia przypisywanie modułów pomiarowych do określonych miejsc ich montażu w ramach konfiguracji ćwiczenia."
    }

    %% Hierarchia wymagań: kategoria zawiera wymagania szczegółowe.
    "Aplikacja mobilna" - contains -> "Wyszukiwanie modułów pomiarowych"
    "Aplikacja mobilna" - contains -> "Jednoczesne połączenie z wieloma modułami"
    "Aplikacja mobilna" - contains -> "Wyświetlanie i zarządzanie połączeniami"
    "Aplikacja mobilna" - contains -> "Odbiór i synchronizacja czasowa danych"
    "Aplikacja mobilna" - contains -> "Lokalny zapis danych pomiarowych i wyników"
    "Aplikacja mobilna" - contains -> "Wizualizacja zarejestrowanych parametrów"
    "Aplikacja mobilna" - contains -> "Historia wykonanych ćwiczeń"
    "Aplikacja mobilna" - contains -> "Wykrywanie utraty połączenia"
    "Aplikacja mobilna" - contains -> "Tworzenie szablonów ćwiczeń"
    "Aplikacja mobilna" - contains -> "Konfiguracja progowego czasu pauzy"
    "Aplikacja mobilna" - contains -> "Powiadomienia dźwiękowe o pauzach"
    "Aplikacja mobilna" - contains -> "Podgląd ruchu w czasie rzeczywistym"
    "Aplikacja mobilna" - contains -> "Rozpoczynanie i kończenie ćwiczeń oraz serii"
    "Aplikacja mobilna" - contains -> "Zarządzanie szablonami ćwiczeń"
    "Aplikacja mobilna" - contains -> "Przypisywanie modułów do miejsc montażu"
```

### 03_F_analiza_ruchu.mmd

```mermaid
requirementDiagram
    direction TB
    %% Pełne polskie tytuły i opisy wymagań.
    %% Pola oceny ryzyka i metody weryfikacji pominięto celowo.

    requirement "Moduł analizy ruchu" {
        id: "F20-F26"
        text: "Wymagania obejmują wykrywanie powtórzeń i pauz, analizę dynamiki oraz symetrii ruchu, generowanie raportów dla serii i porównywanie wyników."
    }

    functionalRequirement "Automatyczna identyfikacja powtórzeń" {
        id: "F20"
        text: "System umożliwia automatyczną identyfikację poszczególnych powtórzeń w ramach serii ćwiczenia na podstawie danych z modułów pomiarowych."
    }

    functionalRequirement "Wykrywanie i pomiar pauz" {
        id: "F21"
        text: "System umożliwia wykrywanie pauz występujących podczas wykonywania serii ćwiczenia oraz określanie czasu ich trwania."
    }

    functionalRequirement "Analiza dynamiki ruchu" {
        id: "F22"
        text: "System umożliwia analizę dynamiki ruchu w poszczególnych seriach ćwiczenia na podstawie zarejestrowanych wartości przyspieszenia i prędkości kątowej."
    }

    functionalRequirement "Analiza symetrii ruchu" {
        id: "F23"
        text: "System umożliwia analizę symetrii ruchu poprzez porównanie danych pochodzących z modułów pomiarowych umieszczonych w odpowiednich, porównywanych obszarach ciała."
    }

    functionalRequirement "Raporty z poszczególnych serii" {
        id: "F24"
        text: "System umożliwia generowanie odrębnego raportu zawierającego wyniki analizy każdej zakończonej serii ćwiczenia."
    }

    functionalRequirement "Porównywanie wyników serii" {
        id: "F25"
        text: "System umożliwia porównywanie wyników analizy wybranych serii pochodzących z tego samego lub różnych wykonań ćwiczenia."
    }

    functionalRequirement "Przypisanie danych do serii i źródła" {
        id: "F26"
        text: "System zapisuje dane pomiarowe z zachowaniem informacji o przynależności poszczególnych pomiarów do serii oraz ich źródłach i znacznikach czasu."
    }

    %% Hierarchia wymagań: kategoria zawiera wymagania szczegółowe.
    "Moduł analizy ruchu" - contains -> "Automatyczna identyfikacja powtórzeń"
    "Moduł analizy ruchu" - contains -> "Wykrywanie i pomiar pauz"
    "Moduł analizy ruchu" - contains -> "Analiza dynamiki ruchu"
    "Moduł analizy ruchu" - contains -> "Analiza symetrii ruchu"
    "Moduł analizy ruchu" - contains -> "Raporty z poszczególnych serii"
    "Moduł analizy ruchu" - contains -> "Porównywanie wyników serii"
    "Moduł analizy ruchu" - contains -> "Przypisanie danych do serii i źródła"
```

### 04_F_konta_synchronizacja.mmd

```mermaid
requirementDiagram
    direction TB
    %% Pełne polskie tytuły i opisy wymagań.
    %% Pola oceny ryzyka i metody weryfikacji pominięto celowo.

    requirement "Konta użytkowników i synchronizacja danych" {
        id: "F27-F31"
        text: "Wymagania dotyczące rejestracji i logowania, powiązania danych z kontem, przechowywania lokalnego, pracy bez internetu oraz synchronizacji z Supabase."
    }

    functionalRequirement "Rejestracja i uwierzytelnianie użytkownika" {
        id: "F27"
        text: "System umożliwia rejestrację konta użytkownika oraz logowanie i wylogowanie z aplikacji."
    }

    functionalRequirement "Powiązanie danych z kontem użytkownika" {
        id: "F28"
        text: "System umożliwia powiązanie utworzonych szablonów ćwiczeń, zapisanych wykonań ćwiczeń oraz wyników ich analizy z kontem użytkownika."
    }

    functionalRequirement "Synchronizacja lokalnych danych z Supabase" {
        id: "F29"
        text: "System umożliwia synchronizację danych użytkownika zapisanych lokalnie w aplikacji mobilnej ze zdalną bazą danych Supabase."
    }

    functionalRequirement "Pobieranie danych na innym urządzeniu" {
        id: "F30"
        text: "Aplikacja umożliwia pobieranie wcześniej zsynchronizowanych danych użytkownika po zalogowaniu się na to samo konto na innym urządzeniu mobilnym."
    }

    functionalRequirement "Rejestrowanie serii bez połączenia internetowego" {
        id: "F31"
        text: "Aplikacja umożliwia rejestrowanie, analizowanie i lokalne zapisywanie danych pomiarowych z poszczególnych serii bez połączenia z internetem oraz ich późniejszą synchronizację po przywróceniu połączenia."
    }

    %% Hierarchia wymagań: kategoria zawiera wymagania szczegółowe.
    "Konta użytkowników i synchronizacja danych" - contains -> "Rejestracja i uwierzytelnianie użytkownika"
    "Konta użytkowników i synchronizacja danych" - contains -> "Powiązanie danych z kontem użytkownika"
    "Konta użytkowników i synchronizacja danych" - contains -> "Synchronizacja lokalnych danych z Supabase"
    "Konta użytkowników i synchronizacja danych" - contains -> "Pobieranie danych na innym urządzeniu"
    "Konta użytkowników i synchronizacja danych" - contains -> "Rejestrowanie serii bez połączenia internetowego"
```

### 05_NF_wydajnosc.mmd

```mermaid
requirementDiagram
    direction TB
    %% Pełne polskie tytuły i opisy wymagań.
    %% Pola oceny ryzyka i metody weryfikacji pominięto celowo.

    requirement "Wydajność i dokładność pomiarów" {
        id: "NF1-NF8"
        text: "Wymagania określają częstotliwość próbkowania, skuteczność transmisji danych, dokładność synchronizacji i pomiaru pauz, czasy reakcji aplikacji oraz oszczędność energii."
    }

    performanceRequirement "Próbkowanie czujników z częstotliwością 100 Hz" {
        id: "NF1"
        text: "Moduły pomiarowe zapewniają próbkowanie danych z czujników IMU z częstotliwością co najmniej 100 Hz dla każdego aktywnego modułu oraz przekazywanie zarejestrowanych próbek do aplikacji mobilnej."
    }

    performanceRequirement "Skuteczność transmisji danych pomiarowych" {
        id: "NF2"
        text: "System zapewnia skuteczne przesłanie do aplikacji mobilnej co najmniej 95% próbek zarejestrowanych przez każdy moduł pomiarowy w określonych warunkach testowych."
    }

    performanceRequirement "Dokładność synchronizacji czasowej" {
        id: "NF3"
        text: "System zapewnia synchronizację czasową danych pochodzących z różnych modułów pomiarowych z błędem nieprzekraczającym 50 ms."
    }

    performanceRequirement "Dokładność pomiaru czasu pauz" {
        id: "NF4"
        text: "System wyznacza czas trwania pauz podczas wykonywania serii ćwiczenia z błędem względnym nieprzekraczającym 5% względem wartości referencyjnej dla pauz dłuższych niż 2 sekundy."
    }

    performanceRequirement "Czas generowania raportu serii" {
        id: "NF5"
        text: "System generuje raport z analizy zarejestrowanej serii ćwiczenia w czasie nieprzekraczającym 10 sekund od jej zakończenia."
    }

    performanceRequirement "Responsywność interfejsu aplikacji" {
        id: "NF6"
        text: "Aplikacja zachowuje responsywność interfejsu podczas jednoczesnego odbierania i zapisywania danych z co najmniej dwóch modułów pomiarowych, umożliwiając obsługę podstawowych funkcji sterowania serią bez opóźnień przekraczających 1 sekundę."
    }

    performanceRequirement "Opóźnienie podglądu w czasie rzeczywistym" {
        id: "NF7"
        text: "Aplikacja zapewnia aktualizację podglądu wybranych parametrów ruchu w czasie rzeczywistym, z opóźnieniem nieprzekraczającym 200 ms od wykonania pomiaru stanowiącego podstawę prezentowanych informacji."
    }

    performanceRequirement "Ograniczenie poboru energii w trybie uśpienia" {
        id: "NF8"
        text: "Pobór energii przez moduły pomiarowe w trybie uśpienia jest niższy niż podczas aktywnego wykonywania pomiarów."
    }

    %% Hierarchia wymagań: kategoria zawiera wymagania szczegółowe.
    "Wydajność i dokładność pomiarów" - contains -> "Próbkowanie czujników z częstotliwością 100 Hz"
    "Wydajność i dokładność pomiarów" - contains -> "Skuteczność transmisji danych pomiarowych"
    "Wydajność i dokładność pomiarów" - contains -> "Dokładność synchronizacji czasowej"
    "Wydajność i dokładność pomiarów" - contains -> "Dokładność pomiaru czasu pauz"
    "Wydajność i dokładność pomiarów" - contains -> "Czas generowania raportu serii"
    "Wydajność i dokładność pomiarów" - contains -> "Responsywność interfejsu aplikacji"
    "Wydajność i dokładność pomiarów" - contains -> "Opóźnienie podglądu w czasie rzeczywistym"
    "Wydajność i dokładność pomiarów" - contains -> "Ograniczenie poboru energii w trybie uśpienia"
```

### 06_NF_niezawodnosc.mmd

```mermaid
requirementDiagram
    direction TB
    %% Pełne polskie tytuły i opisy wymagań.
    %% Pola oceny ryzyka i metody weryfikacji pominięto celowo.

    requirement "Niezawodność i integralność danych" {
        id: "NF9-NF12"
        text: "Wymagania określają zachowanie aplikacji przy utracie Bluetooth i internetu oraz ochronę danych lokalnych i ich spójność podczas synchronizacji z Supabase."
    }

    requirement "Odporność na utratę połączenia Bluetooth" {
        id: "NF9"
        text: "Utrata połączenia Bluetooth z jednym z modułów pomiarowych nie powoduje awarii aplikacji ani utraty wcześniej zapisanych danych."
    }

    requirement "Działanie podczas utraty połączenia internetowego" {
        id: "NF10"
        text: "Utrata połączenia internetowego w trakcie wykonywania serii nie powoduje przerwania pomiarów, lokalnego zapisywania danych ani analizy ruchu."
    }

    requirement "Spójność synchronizowanych danych" {
        id: "NF11"
        text: "System zapewnia spójność danych pomiędzy lokalną bazą danych a bazą Supabase, zapobiegając powstawaniu zduplikowanych wykonań ćwiczeń i wyników analizy podczas ponawiania synchronizacji."
    }

    requirement "Odporność na przerwanie synchronizacji" {
        id: "NF12"
        text: "Przerwanie synchronizacji z zewnętrzną bazą danych nie powoduje utraty danych zapisanych lokalnie."
    }

    %% Hierarchia wymagań: kategoria zawiera wymagania szczegółowe.
    "Niezawodność i integralność danych" - contains -> "Odporność na utratę połączenia Bluetooth"
    "Niezawodność i integralność danych" - contains -> "Działanie podczas utraty połączenia internetowego"
    "Niezawodność i integralność danych" - contains -> "Spójność synchronizowanych danych"
    "Niezawodność i integralność danych" - contains -> "Odporność na przerwanie synchronizacji"
```

### 07_NF_kompatybilnosc.mmd

```mermaid
requirementDiagram
    direction TB
    %% Pełne polskie tytuły i opisy wymagań.
    %% Pola oceny ryzyka i metody weryfikacji pominięto celowo.

    requirement "Kompatybilność i utrzymywalność" {
        id: "NF13-NF14"
        text: "Wymagania określają minimalną wersję systemu Android oraz podział aplikacji na niezależne, możliwe do rozwijania i testowania moduły."
    }

    designConstraint "Zgodność z systemem Android" {
        id: "NF13"
        text: "Aplikacja mobilna zapewnia kompatybilność z urządzeniami działającymi pod kontrolą systemu Android w wersji 15 lub nowszej."
    }

    designConstraint "Modułowość architektury oprogramowania" {
        id: "NF14"
        text: "Architektura oprogramowania zapewnia rozdzielenie modułów komunikacji Bluetooth, rejestracji danych, analizy ruchu, lokalnego przechowywania danych oraz synchronizacji z Supabase, umożliwiając ich niezależne rozwijanie i testowanie."
    }

    %% Hierarchia wymagań: kategoria zawiera wymagania szczegółowe.
    "Kompatybilność i utrzymywalność" - contains -> "Zgodność z systemem Android"
    "Kompatybilność i utrzymywalność" - contains -> "Modułowość architektury oprogramowania"
```

### 08_NF_bezpieczenstwo.mmd

```mermaid
requirementDiagram
    direction TB
    %% Pełne polskie tytuły i opisy wymagań.
    %% Pola oceny ryzyka i metody weryfikacji pominięto celowo.

    requirement "Bezpieczeństwo" {
        id: "NF15-NF16"
        text: "Wymagania dotyczą kontroli uprawnień dostępu do danych użytkownika przechowywanych w Supabase oraz szyfrowania komunikacji pomiędzy aplikacją i usługami zdalnymi."
    }

    requirement "Kontrola dostępu do danych użytkownika" {
        id: "NF15"
        text: "System zapewnia, że użytkownik może uzyskiwać dostęp do danych przechowywanych w Supabase wyłącznie w zakresie, do którego posiada odpowiednie uprawnienia."
    }

    requirement "Szyfrowanie komunikacji z Supabase" {
        id: "NF16"
        text: "Komunikacja aplikacji mobilnej z usługami Supabase odbywa się za pośrednictwem szyfrowanych połączeń HTTPS/TLS."
    }

    %% Hierarchia wymagań: kategoria zawiera wymagania szczegółowe.
    "Bezpieczeństwo" - contains -> "Kontrola dostępu do danych użytkownika"
    "Bezpieczeństwo" - contains -> "Szyfrowanie komunikacji z Supabase"
```

### 09_powiazania_F_NF.mmd

```mermaid
requirementDiagram
    direction LR
    %% Powiązania funkcji systemu z odpowiednimi wymaganiami jakościowymi.
    %% traces oznacza śledzenie powiązania pomiędzy wymaganiami.

    functionalRequirement "F1 — Tryb aktywny i tryb uśpienia" {
        id: "F1"
        text: "System umożliwia przełączanie modułów pomiarowych pomiędzy trybem aktywnym a trybem uśpienia w celu ograniczenia zużycia energii."
    }

    functionalRequirement "F2 — Rejestrowanie danych przez czujniki IMU" {
        id: "F2"
        text: "Moduły pomiarowe rejestrują wartości przyspieszenia i prędkości kątowej w trzech osiach za pomocą czujników IMU."
    }

    functionalRequirement "F3 — Przesyłanie danych przez Bluetooth Low Energy" {
        id: "F3"
        text: "System umożliwia przesyłanie danych pomiarowych z modułów do aplikacji mobilnej za pośrednictwem Bluetooth Low Energy."
    }

    functionalRequirement "F8 — Odbiór i synchronizacja czasowa danych" {
        id: "F8"
        text: "System odbiera dane pomiarowe z podłączonych modułów i umożliwia ich synchronizację czasową na podstawie znaczników czasu przypisanych do pomiarów."
    }

    functionalRequirement "F12 — Wykrywanie utraty połączenia" {
        id: "F12"
        text: "Aplikacja wykrywa utratę połączenia z modułem pomiarowym podczas trwającej serii i informuje o tym użytkownika."
    }

    functionalRequirement "F16 — Podgląd ruchu w czasie rzeczywistym" {
        id: "F16"
        text: "Aplikacja umożliwia wyświetlanie wybranych parametrów ruchu i wyników bieżącej analizy w czasie rzeczywistym podczas wykonywania serii ćwiczenia."
    }

    functionalRequirement "F17 — Rozpoczynanie i kończenie ćwiczeń oraz serii" {
        id: "F17"
        text: "Aplikacja umożliwia rozpoczęcie i zakończenie ćwiczenia na podstawie wybranego szablonu oraz osobne rozpoczynanie i kończenie poszczególnych serii pomiarowych w ramach tego ćwiczenia."
    }

    functionalRequirement "F21 — Wykrywanie i pomiar pauz" {
        id: "F21"
        text: "System umożliwia wykrywanie pauz występujących podczas wykonywania serii ćwiczenia oraz określanie czasu ich trwania."
    }

    functionalRequirement "F24 — Raporty z poszczególnych serii" {
        id: "F24"
        text: "System umożliwia generowanie odrębnego raportu zawierającego wyniki analizy każdej zakończonej serii ćwiczenia."
    }

    functionalRequirement "F27 — Rejestracja i uwierzytelnianie użytkownika" {
        id: "F27"
        text: "System umożliwia rejestrację konta użytkownika oraz logowanie i wylogowanie z aplikacji."
    }

    functionalRequirement "F29 — Synchronizacja lokalnych danych z Supabase" {
        id: "F29"
        text: "System umożliwia synchronizację danych użytkownika zapisanych lokalnie w aplikacji mobilnej ze zdalną bazą danych Supabase."
    }

    functionalRequirement "F31 — Rejestrowanie serii bez połączenia internetowego" {
        id: "F31"
        text: "Aplikacja umożliwia rejestrowanie, analizowanie i lokalne zapisywanie danych pomiarowych z poszczególnych serii bez połączenia z internetem oraz ich późniejszą synchronizację po przywróceniu połączenia."
    }

    performanceRequirement "NF1 — Próbkowanie czujników z częstotliwością 100 Hz" {
        id: "NF1"
        text: "Moduły pomiarowe zapewniają próbkowanie danych z czujników IMU z częstotliwością co najmniej 100 Hz dla każdego aktywnego modułu oraz przekazywanie zarejestrowanych próbek do aplikacji mobilnej."
    }

    performanceRequirement "NF2 — Skuteczność transmisji danych pomiarowych" {
        id: "NF2"
        text: "System zapewnia skuteczne przesłanie do aplikacji mobilnej co najmniej 95% próbek zarejestrowanych przez każdy moduł pomiarowy w określonych warunkach testowych."
    }

    performanceRequirement "NF3 — Dokładność synchronizacji czasowej" {
        id: "NF3"
        text: "System zapewnia synchronizację czasową danych pochodzących z różnych modułów pomiarowych z błędem nieprzekraczającym 50 ms."
    }

    performanceRequirement "NF4 — Dokładność pomiaru czasu pauz" {
        id: "NF4"
        text: "System wyznacza czas trwania pauz podczas wykonywania serii ćwiczenia z błędem względnym nieprzekraczającym 5% względem wartości referencyjnej dla pauz dłuższych niż 2 sekundy."
    }

    performanceRequirement "NF5 — Czas generowania raportu serii" {
        id: "NF5"
        text: "System generuje raport z analizy zarejestrowanej serii ćwiczenia w czasie nieprzekraczającym 10 sekund od jej zakończenia."
    }

    performanceRequirement "NF6 — Responsywność interfejsu aplikacji" {
        id: "NF6"
        text: "Aplikacja zachowuje responsywność interfejsu podczas jednoczesnego odbierania i zapisywania danych z co najmniej dwóch modułów pomiarowych, umożliwiając obsługę podstawowych funkcji sterowania serią bez opóźnień przekraczających 1 sekundę."
    }

    performanceRequirement "NF7 — Opóźnienie podglądu w czasie rzeczywistym" {
        id: "NF7"
        text: "Aplikacja zapewnia aktualizację podglądu wybranych parametrów ruchu w czasie rzeczywistym, z opóźnieniem nieprzekraczającym 200 ms od wykonania pomiaru stanowiącego podstawę prezentowanych informacji."
    }

    performanceRequirement "NF8 — Ograniczenie poboru energii w trybie uśpienia" {
        id: "NF8"
        text: "Pobór energii przez moduły pomiarowe w trybie uśpienia jest niższy niż podczas aktywnego wykonywania pomiarów."
    }

    requirement "NF9 — Odporność na utratę połączenia Bluetooth" {
        id: "NF9"
        text: "Utrata połączenia Bluetooth z jednym z modułów pomiarowych nie powoduje awarii aplikacji ani utraty wcześniej zapisanych danych."
    }

    requirement "NF10 — Działanie podczas utraty połączenia internetowego" {
        id: "NF10"
        text: "Utrata połączenia internetowego w trakcie wykonywania serii nie powoduje przerwania pomiarów, lokalnego zapisywania danych ani analizy ruchu."
    }

    requirement "NF11 — Spójność synchronizowanych danych" {
        id: "NF11"
        text: "System zapewnia spójność danych pomiędzy lokalną bazą danych a bazą Supabase, zapobiegając powstawaniu zduplikowanych wykonań ćwiczeń i wyników analizy podczas ponawiania synchronizacji."
    }

    requirement "NF12 — Odporność na przerwanie synchronizacji" {
        id: "NF12"
        text: "Przerwanie synchronizacji z zewnętrzną bazą danych nie powoduje utraty danych zapisanych lokalnie."
    }

    requirement "NF15 — Kontrola dostępu do danych użytkownika" {
        id: "NF15"
        text: "System zapewnia, że użytkownik może uzyskiwać dostęp do danych przechowywanych w Supabase wyłącznie w zakresie, do którego posiada odpowiednie uprawnienia."
    }

    requirement "NF16 — Szyfrowanie komunikacji z Supabase" {
        id: "NF16"
        text: "Komunikacja aplikacji mobilnej z usługami Supabase odbywa się za pośrednictwem szyfrowanych połączeń HTTPS/TLS."
    }

    "F2 — Rejestrowanie danych przez czujniki IMU" - traces -> "NF1 — Próbkowanie czujników z częstotliwością 100 Hz"
    "F3 — Przesyłanie danych przez Bluetooth Low Energy" - traces -> "NF2 — Skuteczność transmisji danych pomiarowych"
    "F8 — Odbiór i synchronizacja czasowa danych" - traces -> "NF3 — Dokładność synchronizacji czasowej"
    "F21 — Wykrywanie i pomiar pauz" - traces -> "NF4 — Dokładność pomiaru czasu pauz"
    "F24 — Raporty z poszczególnych serii" - traces -> "NF5 — Czas generowania raportu serii"
    "F17 — Rozpoczynanie i kończenie ćwiczeń oraz serii" - traces -> "NF6 — Responsywność interfejsu aplikacji"
    "F16 — Podgląd ruchu w czasie rzeczywistym" - traces -> "NF7 — Opóźnienie podglądu w czasie rzeczywistym"
    "F1 — Tryb aktywny i tryb uśpienia" - traces -> "NF8 — Ograniczenie poboru energii w trybie uśpienia"
    "F12 — Wykrywanie utraty połączenia" - traces -> "NF9 — Odporność na utratę połączenia Bluetooth"
    "F31 — Rejestrowanie serii bez połączenia internetowego" - traces -> "NF10 — Działanie podczas utraty połączenia internetowego"
    "F29 — Synchronizacja lokalnych danych z Supabase" - traces -> "NF11 — Spójność synchronizowanych danych"
    "F31 — Rejestrowanie serii bez połączenia internetowego" - traces -> "NF12 — Odporność na przerwanie synchronizacji"
    "F27 — Rejestracja i uwierzytelnianie użytkownika" - traces -> "NF15 — Kontrola dostępu do danych użytkownika"
    "F29 — Synchronizacja lokalnych danych z Supabase" - traces -> "NF16 — Szyfrowanie komunikacji z Supabase"
```
