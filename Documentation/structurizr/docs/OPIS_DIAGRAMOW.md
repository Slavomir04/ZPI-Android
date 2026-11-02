# Opis diagramów GIMU do raportu akademickiego

## 1. Metoda modelowania

Architekturę systemu przedstawiono przy pomocy modelu C4, obejmującego poziomy kontekstu (C1), kontenerów (C2) i komponentów (C3). Zastosowanie kilku poziomów abstrakcji pozwala oddzielić odpowiedzialność systemu jako całości od szczegółów aplikacji mobilnej i firmware. Diagramy C4 pokazują **strukturę i zależności logiczne**, natomiast widoki dynamiczne uzupełniają je o kolejność interakcji w wybranych scenariuszach. Słowo „kontener” w C4 oznacza osobny uruchamialny składnik oprogramowania lub magazyn danych, **a nie kontener Docker**.

Usługi Supabase i PowerSync potraktowano jako zewnętrzne systemy programowe, a nie kod tworzony przez zespół. Baza danych PostgreSQL jest natomiast kontenerem systemu GIMU: jej schemat (`app`) projektuje i utrzymuje zespół (`database/baza.sql`), a Supabase jedynie ją hostuje. Firmware pracujące na mikrokontrolerze jest osobnym kontenerem uruchomieniowym. Lokalna baza SQLite występuje jako odrębny magazyn danych, choć działa na tym samym smartfonie co aplikacja Android – podział nie sugeruje oddzielnego procesu dla bazy.

Widoki C1 i C2 opisują stan zaimplementowany (listopad 2026). Widoki C3, dynamiczne i wymagań pozostają modelem projektowym z października 2026.

Obok modelu C4 zbudowano diagramy katalogu wymagań jako niestandardowe widoki Structurizr. Obejmują one wszystkie wymagania oznaczone F01–F31 i NF01–NF16. Nie należy przedstawiać tych widoków jako formalnej notacji SysML, ponieważ Structurizr jej nie implementuje. Pełne brzmienie każdego wymagania przechowywane jest we właściwościach modelu i w katalogu `requirements_catalog.csv`.

## 2. Widok C1 – kontekst systemu

**Cel:** określenie granic GIMU, podmiotów korzystających z systemu i zewnętrznych zależności. System GIMU – moduły pomiarowe, aplikacja mobilna i baza danych – jest tu jednym elementem.

- **Osoba ćwicząca** zakłada moduły pomiarowe, prowadzi trening w aplikacji, przegląda wyniki, historię i statystyki.
- **Trener lub fizjoterapeuta** interpretuje wyniki pokazane mu przez ćwiczącego. Nie oznacza to odrębnej roli w systemie, udostępniania kont ani zdalnego nadzoru – takich funkcji nie ma w wymaganiach.
- **Supabase** loguje użytkowników (Supabase Auth) i przyjmuje zmiany wysyłane z telefonu (REST API PostgREST), które zapisuje w bazie danych GIMU.
- **PowerSync** odczytuje zmiany z bazy danych GIMU (replikacja logiczna PostgreSQL) i dostarcza je do lokalnych baz na telefonach. Tokeny użytkowników weryfikuje na podstawie Supabase Auth.

Pomiar i analiza działają bez internetu; Supabase i PowerSync są potrzebne tylko do logowania i synchronizacji. Strzałki pokazują kierunek inicjowania komunikacji, a nie fizyczną lokalizację urządzeń.

## 3. Widok C2 – kontenery

- **Firmware modułu XIAO** (C++/Arduino, ArduinoBLE, SparkFun BMI270, nRF52840) – po jednym egzemplarzu na moduł. Odczytuje akcelerometr i żyroskop BMI270 i wysyła próbki jako powiadomienia BLE GATT: ramka 17 B zawiera znacznik czasu modułu (µs), aktualną częstotliwość oraz po trzy surowe wartości przyspieszenia i prędkości kątowej. Częstotliwość nadawania (domyślnie 10 Hz) aplikacja ustawia zapisem do osobnej charakterystyki – podczas treningu 100 Hz.
- **Aplikacja Android** (Kotlin, Jetpack Compose, MVVM, Hilt) – szablony ćwiczeń, trening z podglądem na żywo, podsumowania z ręczną korektą, historia i statystyki. W tym kontenerze działa **moduł analizy ruchu**: wyrównanie zegarów modułów, licznik powtórzeń, dynamika ruchu, wykrywanie pauz i symetria lewej/prawej strony. Nie jest osobnym kontenerem, bo działa w procesie aplikacji; jego budowę pokazuje widok C3B.
- **Lokalna baza danych** (SQLite przez PowerSync SDK) – kopia danych użytkownika na telefonie: szablony, ćwiczenia z wynikiem (JSON) i surowe próbki IMU. Aplikacja zapisuje do niej także bez internetu, a zmiany czekają w kolejce wysyłki.
- **Baza danych GIMU** (PostgreSQL, schemat `app`, hosting Supabase) – dane wszystkich użytkowników: moduły (DEVICE), szablony (EXERCISE_TEMPLATE, EXERCISE_TEMPLATE_DEVICE), ćwiczenia z wynikiem (EXERCISE) i surowe próbki (DATA).

**Przepływ synchronizacji.** Aplikacja zapisuje zmiany lokalnie. PowerSync SDK wysyła je przez Supabase (PostgREST, operacje upsert/delete z kontrolą dostępu) do bazy danych GIMU. Usługa PowerSync odczytuje zmiany z bazy przez replikację logiczną i według reguł synchronizacji dostarcza każdemu telefonowi tylko jego dane oraz szablony udostępnione. Telefon łączy się z PowerSync z tokenem JWT wydanym przez Supabase Auth.

Nie rysowano osobnego serwera aplikacyjnego, bo projekt go nie ma – rolę API pełnią Supabase i PowerSync. Do testów integracyjnych zespół uruchamia lokalnie w Dockerze odpowiedniki tych usług (`backend/compose.yaml`: PostgreSQL, Supabase Auth, PowerSync).

## 4. Widoki C3 – podział odpowiedzialności

### C3A – pozyskiwanie próbek i sterowanie

`UI → ViewModel → sterowanie wykonaniem → BLE` modeluje inicjację rejestracji. Próbki płyną od firmware przez BLE do synchronizacji czasowej, rejestratora i repozytoriów danych. Rozdzielenie akwizycji od analizy ułatwia obsługę pakietów z co najmniej dwóch modułów oraz kontrolę ich kolejności i identyfikatorów. Specyfika wyrównania zegarów (offset, dryft, kalibracja) będzie ustalona w implementacji; sam timestamp nie gwarantuje spełnienia tolerancji 50 ms.

### C3B – analiza ruchu

Rejestrator przekazuje dane do modułu analitycznego, który na ich podstawie identyfikuje powtórzenia, pauzy, dynamikę i symetrię. Raport generowany jest odrębnie dla każdej serii. Podgląd i powiadomienie audio konsumują wyniki analizy, nie odczytują bezpośrednio rejestrów IMU. Wersje algorytmów, filtry i progi muszą zostać udokumentowane wraz z testami.

### C3C – dane i synchronizacja

Repozytoria izolują warstwę biznesową od szczegółów utrwalania danych. Lokalna baza SQLite (PowerSync SDK) przechowuje wszystkie dane użytkownika, w tym surowe próbki IMU jako JSON w tabeli DATA, a komponent synchronizacji obsługuje konto i wymianę danych z usługami zewnętrznymi. Zmiany są wysyłane przez Supabase (PostgREST), a odbierane przez PowerSync – szczegóły w opisie widoku C2.

### C3D – oprogramowanie modułu pomiarowego

FSM zarządza trybami pracy i inicjuje próbkowanie. Sterownik BMI270 odpowiada za odczyt sygnału przez I²C; harmonogram pomiarowy definiuje częstotliwość próbkowania. Moduł kodowania tworzy pakiety z identyfikatorem urządzenia, numerem sekwencyjnym i znacznikiem czasu. Serwer BLE odpowiada za transmisję. Dodatkowo odseparowano zarządzanie energią i tożsamość urządzenia.

Umieszczenie numeru sekwencyjnego w formacie pakietu jest **propozycją projektową**, pozwalającą mierzyć odsetek skutecznie dostarczonych próbek; specyfikacja wymagań nie narzuca sposobu kodowania. Także nazwy i granice modułów firmware są docelową propozycją architektoniczną.

## 5. Widoki dynamiczne

**D1 – wykonanie serii:** diagram kolejności operacji od uruchomienia pomiaru przez odbiór, wyrównanie i analizę próbek do trwałego zapisania raportu. Celowo pominięto szczegóły implementacyjne kolejek i protokołów, które nie zostały jeszcze zatwierdzone.

**D2 – synchronizacja:** ukazuje wymianę danych po odzyskaniu internetu i osobne role Supabase i PowerSync. To schemat logiczny, nie szczegółowy projekt protokołu uploadu. Przechowywanie danych binarnych jest poza tym widokiem i wymaga własnego projektu technicznego.

## 6. Diagramy wymagań

**R0** przedstawia podział na rodzinę funkcjonalną (F) i niefunkcjonalną (NF), a następnie na osiem obszarów. **R1–R5** obejmują kolejno: firmware i BLE; funkcje Androida dotyczące BLE i danych; funkcje konfiguracji i sterowania ćwiczeniem; analizę ruchu; konta i synchronizację. **R6–R10** obejmują kolejno: precyzję akwizycji; wymagania czasowe i energetyczne; niezawodność; zgodność i utrzymywalność; bezpieczeństwo.

Każdy wymóg występuje dokładnie w jednym szczegółowym widoku. Numery F/NF pozostają stabilnymi identyfikatorami odniesienia przy dalszych zmianach dokumentacji. Plik CSV określa proponowaną metodę weryfikacji i elementy architektury powiązane z wymaganiem. Są to **powiązania projektowe (traceability)**, nie dowody realizacji wymagań.

## 7. Zgodność z wymaganiami i ograniczenia

Przyjęto następujące kryteria (stan projektowy): 100 Hz/moduł, ≥95% dostarczonych próbek, błąd synchronizacji ≤50 ms, względny błąd czasu pauzy ≤5% dla pauz >2 s, raport ≤10 s, obsługa minimum dwóch modułów, podgląd ≤200 ms, opóźnienie reakcji UI ≤1 s, działanie Android 15+, rozdzielenie modułów oprogramowania oraz poufność danych z kontrolą dostępu. Sam model architektury pokazuje miejsca realizacji tych kryteriów; ich spełnienie będzie udowodnione dopiero wynikami badań w punkcie 9 raportu.

## 8. Jak cytować diagramy w raporcie

Przykład podpisów: „Rys. 7.1. Diagram kontekstu systemu GIMU (C4, poziom C1, opracowanie własne)”; „Rys. 7.2. Diagram kontenerów systemu GIMU (C4, poziom C2, opracowanie własne)”; „Rys. 6.1. Klasyfikacja wymagań systemu GIMU (widok niestandardowy Structurizr, opracowanie własne)”; „Rys. 6.2. Wymagania funkcjonalne F20–F26 (opracowanie własne)”.

Dla wymagań nie stosuj podpisu „diagram SysML”, ponieważ widoki przedstawiają hierarchię wymagań w autorskiej notacji opartej na Structurizr.
