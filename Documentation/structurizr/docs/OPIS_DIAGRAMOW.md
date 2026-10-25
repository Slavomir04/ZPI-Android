# Opis diagramów GIMU do raportu akademickiego

## 1. Metoda modelowania

Architekturę systemu przedstawiono przy pomocy modelu C4, obejmującego poziomy kontekstu (C1), kontenerów (C2) i komponentów (C3). Zastosowanie kilku poziomów abstrakcji pozwala oddzielić odpowiedzialność systemu jako całości od szczegółów aplikacji mobilnej i firmware. Diagramy C4 pokazują **strukturę i zależności logiczne**, natomiast widoki dynamiczne uzupełniają je o kolejność interakcji w wybranych scenariuszach. Słowo „kontener” w C4 oznacza osobny uruchamialny składnik oprogramowania lub magazyn danych, **a nie kontener Docker**.

Elementy infrastruktury zewnętrznej (Supabase i PowerSync) potraktowano jako zewnętrzne systemy programowe, a nie kod tworzony przez zespół. Firmware pracujące na mikrokontrolerze jest osobnym kontenerem uruchomieniowym. Lokalna baza SQLite i magazyn plików występują jako odrębne zasoby logiczne, choć działają na tym samym smartfonie co aplikacja Android. Podział ten nie sugeruje oddzielnego procesu dla bazy SQLite.

Obok modelu C4 zbudowano diagramy katalogu wymagań jako niestandardowe widoki Structurizr. Obejmują one wszystkie wymagania oznaczone F01–F31 i NF01–NF16. Nie należy przedstawiać tych widoków jako formalnej notacji SysML, ponieważ Structurizr jej nie implementuje. Pełne brzmienie każdego wymagania przechowywane jest we właściwościach modelu i w katalogu `requirements_catalog.csv`.

## 2. Widok C1 – kontekst systemu

**Cel:** określenie granic GIMU, podmiotów korzystających z niego i zewnętrznych zależności. Osoba ćwicząca korzysta z aplikacji mobilnej w celu konfiguracji szablonów, rejestrowania serii, przeglądania analiz i porównywania wyników. Trener lub fizjoterapeuta może interpretować wyniki okazane mu przez ćwiczącego. Nie zakłada to jednak wdrożenia odrębnej roli trenera, udostępniania kont czy zdalnego nadzoru podopiecznych – takich funkcji nie ma w zatwierdzonych wymaganiach.

GIMU integruje się z Supabase (tożsamość użytkownika, dane relacyjne, ewentualne pliki) i PowerSync (synchronizacja relacyjna). Krytyczna funkcja pomiaru działa niezależnie od tych usług, kiedy brak połączenia z internetem. Strzałki pokazują zależności logiczne, a nie fizyczną lokalizację urządzeń.

## 3. Widok C2 – kontenery

**Android:** Kotlin, Jetpack Compose, MVVM; komunikacja BLE, zarządzanie ćwiczeniem i seriami, bieżące analizy oraz historia. **Firmware:** C++/Arduino na modułach XIAO BLE; sterowanie stanami, odczyt IMU, datowanie próbek i wysyłanie pakietów. **SQLite/Room:** metadane użytkownika, szablony, wykonania, serie i raporty. **Pliki lokalne:** potencjalny magazyn danych IMU o dużej objętości; sposób serializacji i synchronizacji pozostaje decyzją projektową.

Nie rysowano osobnego serwera aplikacyjnego Spring, ponieważ nie jest on przyjętym elementem projektu. Supabase i PowerSync pokazano jako systemy zarządzane przez zewnętrznych dostawców. Ich wewnętrzna infrastruktura nie należy do zakresu implementacyjnego zespołu.

## 4. Widoki C3 – podział odpowiedzialności

### C3A – pozyskiwanie próbek i sterowanie

`UI → ViewModel → sterowanie wykonaniem → BLE` modeluje inicjację rejestracji. Próbki płyną od firmware przez BLE do synchronizacji czasowej, rejestratora i repozytoriów danych. Rozdzielenie akwizycji od analizy ułatwia obsługę pakietów z co najmniej dwóch modułów oraz kontrolę ich kolejności i identyfikatorów. Specyfika wyrównania zegarów (offset, dryft, kalibracja) będzie ustalona w implementacji; sam timestamp nie gwarantuje spełnienia tolerancji 50 ms.

### C3B – analiza ruchu

Rejestrator przekazuje dane do modułu analitycznego, który na ich podstawie identyfikuje powtórzenia, pauzy, dynamikę i symetrię. Raport generowany jest odrębnie dla każdej serii. Podgląd i powiadomienie audio konsumują wyniki analizy, nie odczytują bezpośrednio rejestrów IMU. Wersje algorytmów, filtry i progi muszą zostać udokumentowane wraz z testami.

### C3C – dane i synchronizacja

Repozytoria izolują warstwę biznesową od szczegółów utrwalania danych. Room/SQLite przechowuje dane podstawowe lokalnie, a komponent synchronizacji obsługuje konto i wymianę danych z usługami zewnętrznymi. Należy zdecydować, które rekordy synchronizuje PowerSync, jak implementowany jest autoryzowany upload zmian do Supabase i w jaki sposób utrzymywana jest spójność z ewentualnymi plikami IMU w Storage. Diagram nie zakłada, że usługa PowerSync automatycznie przesyła binarne dane pomiarowe.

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
