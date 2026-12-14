# Etap 5 — testy jednostkowe logiki frontendu

Pomiar wykonano 12 grudnia 2026 r. na branchu `test/frontend-coverage-e2e`, z bazą `91d41e56b057090fdc316aeefd0654360bb3b149` i lokalnymi zmianami etapów 1–5. Wyniki dotyczą roboczego drzewa, nie samego commita bazowego. Późniejszy pełny przebieg potwierdził 90,96% pokrycia frontendu na aktualnym kodzie; wynik jest w [raporcie etapu 6](TESTY_COMPOSE.md).

## Zakres i wynik JVM

Dodano 67 testów w 11 klasach. Pełny zestaw JVM zawiera **279 testów: 279 zaliczonych, 0 błędów, 0 pominiętych**.

| Klasa nowych testów | Liczba | Sprawdzane zachowania |
| --- | ---: | --- |
| AuthViewModelsTest | 11 | Logowanie, rejestracja, reset hasła, błędne dane, blokada równoczesnych żądań i ponowienie |
| AppSessionViewModelTest | 3 | Stan konta, wylogowanie, oczekujące zmiany i błąd wylogowania |
| ExerciseTemplatesViewModelTest | 4 | Lista, własność, wyszukiwanie, sortowanie, usuwanie i błędy repozytorium |
| TemplateEditorValidationTest | 7 | Limity pól i serii, walidacja, ustawienia pomiaru, kopiowanie i zapis |
| HistoryViewModelTest | 5 | Stronicowanie, deduplikacja, wyszukiwanie, usunięte szablony i błędy |
| ExerciseHistoryTest | 3 | Filtry historii, znaki specjalne wyszukiwania, liczniki i korekty |
| ExerciseSummaryViewModelTest | 8 | Raport, wybór serii, walidacja korekt, brak danych i błędy zapisu/wykresów |
| MainScreenViewModelTest | 3 | Podsumowanie historii, moduły, szybki start i błędy danych |
| StatisticsViewModelTest | 3 | Agregacja, zakres czasu, wybór szablonu i błędy danych |
| DeviceConnectionViewModelTest | 9 | Uprawnienia, skanowanie, limit modułów, timeout, utrata i ponowienie połączenia |
| TrainingViewModelTest | 11 | Dostępność treningu, przygotowanie, zapis/odrzucenie serii, korekty, zakończenie, utrata modułu i wielokrotne akcje |

Wspólne `FrontendFixtures` używają MockK 1.14.11 oraz przepływów z kontrolowanymi danymi. `ViewModelTestRule` zarządza dispatcherem Main i cyklem życia ViewModeli. Testy cyklicznego zegara BLE czyszczą ViewModel przed zakończeniem `runTest`, aby nie pozostawiać nieskończonego zadania w schedulerze.

Testy `TrainingViewModel` zastępują sesję analizy kontrolowanym obiektem przez MockK. Sprawdzają reakcje ViewModelu i zapis danych; nie są dowodem poprawności ONNX, transmisji BLE ani opóźnień na rzeczywistym sprzęcie. Te obszary mają odrębne testy integracyjne i scenariusze sprzętowe.

## Poprawki potwierdzone testami regresji

1. `LoginViewModel`: reset hasła ignoruje kolejne wywołanie podczas trwającego żądania. Nowy test przed poprawką wykazywał podwójne wywołanie repozytorium.
2. `TrainingViewModel`: aktywne przygotowanie blokuje ponowny start serii, także podczas otwierania sesji. Zapis zakończenia treningu ignoruje powtórzenie w stanie `SAVING` i `FINISHED`. Oba testy przed poprawką kończyły się niepowodzeniem.
3. `ExerciseTemplateQueries`: walidacja wymaganych modułów pomija rekordy z `deleted_at`, aby nie pozwalać na powiązanie szablonu z usuniętym modułem. Regresję sprawdza istniejący test integracyjny `shouldRejectMissingOrDeletedDevicesWithoutChangingTemplateAndLinks`.

Pełny przebieg na telefonie ujawnił sprzeczne oczekiwanie w `PowerSyncRepositoryObservationTest.shouldAcceptExistingDeletedDeviceAndRejectMissingDeviceOrTemplateTakeover`: test akceptował usunięty moduł. Ujednolicono kontrakt zapisu do aktywnych modułów, doprecyzowano KDoc interfejsu repozytorium i zmieniono ten test na `shouldRejectDeletedOrMissingDeviceAndTemplateTakeoverWithoutChangingTemplate`. Test zachowuje sprawdzenie własności i dodatkowo potwierdza brak zmian szablonu oraz powiązań po odrzuconym zapisie. Nie usunięto ani nie pominięto testu.

## Pokrycie

Pełny pomiar JVM: **1450/4721 linii, czyli 30,71% całego frontendu**. Pomiar początkowy JVM wynosił 530/4719, czyli 11,23%. Dwie dodatkowe linie mianownika wynikają ze zmian w kodzie produkcyjnym; zakres pomiaru pozostaje taki sam.

Pliki 11 ViewModeli mają łącznie 1098/1145 pokrytych linii (**95,90%**). To pomocniczy podzbiór raportu, a nie wynik wymagania 90% frontendu. Kod ekranów Compose, nawigacja i `MainActivity` pozostają w głównym mianowniku.

| Plik źródłowy | Pokryte linie | Wszystkie linie |
| --- | ---: | ---: |
| LoginViewModel.kt | 45 | 49 |
| RegisterViewModel.kt | 37 | 39 |
| AppSessionViewModel.kt | 33 | 35 |
| ExerciseTemplatesViewModel.kt | 62 | 65 |
| TemplateEditorViewModel.kt | 222 | 226 |
| HistoryViewModel.kt | 85 | 85 |
| ExerciseSummaryViewModel.kt | 73 | 77 |
| MainScreenViewModel.kt | 51 | 51 |
| StatisticsViewModel.kt | 47 | 47 |
| DeviceConnectionViewModel.kt | 245 | 255 |
| TrainingViewModel.kt | 198 | 216 |

## Odtworzenie pomiaru

```powershell
.\gradlew.bat :app:frontendUnitCoverageReport
```

Raport testów: `app/build/reports/tests/testDebugUnitTest/index.html`. Raport JaCoCo: `app/build/reports/frontendCoverage/unit/html/index.html` oraz `app/build/reports/frontendCoverage/unit/coverage.xml`. Testy JVM nie wymagają telefonu ani Dockera.

Testy na telefonie oraz łączny pomiar wymagają konfiguracji opisanej w [instrukcji](README.md). [Pomiar początkowy](POMIAR_POCZATKOWY.md) pozostaje historycznym zapisem etapu 4.

## Weryfikacja na telefonie i raport łączny

Pełny zestaw `connectedDebugAndroidTest` wykonano na moto g84 5G, Android 15/API 35 (`ZT322JVSDD`), z lokalnym backendem Docker `gimu-coverage` i przekierowanymi portami 54321/8080. Wynik: **118 testów, 117 zaliczonych, 1 niezaliczony, 0 pominiętych**. Oba testy odrzucania usuniętych modułów zaliczono; pełne klasy testów repozytorium szablonów (14) oraz obserwacji PowerSync (54) przechodzą.

Pozostałe niepowodzenie to `BackendConnectionTest.testAppSupabaseConnection`: skonfigurowany zewnętrzny Supabase zwraca HTTP 401 dla `/rest/v1/`, podczas gdy test oczekuje HTTP 200. Odczyt odpowiedzi z komputera potwierdził komunikat `Secret API key required`. Testy lokalnego Supabase i obu endpointów PowerSync przechodzą. Przyczyna po stronie konfiguracji/kontraktu chmurowego endpointu pozostaje do rozstrzygnięcia; nie zmieniono oczekiwania testu na 401 ani nie podstawiono klucza administracyjnego do aplikacji.

Raporty: `app/build/reports/androidTests/connected/debug/index.html` oraz `app/build/outputs/androidTest-results/connected/debug/TEST-moto g84 5G - 15.xml`.

Z kompletnych danych JVM i Androida wygenerowano raport diagnostyczny:

```powershell
.\gradlew.bat :app:verifyFrontendCoverage -x :app:testDebugUnitTest -x :app:connectedDebugAndroidTest
```

Łączny wynik: **1451/4721 linii (30,74%)**. Raporty: `app/build/reports/frontendCoverage/combined/html/index.html` i `app/build/reports/frontendCoverage/combined/coverage.xml`. Kontrola progu zakończyła się oczekiwanym błędem `lines covered ratio is 0.30, but expected minimum is 0.90`. Jest to raport diagnostyczny po pełnym przebiegu z jednym niepowodzeniem, nie zaliczenie odbioru. Zwykłe zadanie `verifyFrontendCoverage` nadal wymaga przejścia testów i osiągnięcia 90%.

## Dalszy zakres

Wymaganie 90% całego frontendu nie jest jeszcze spełnione. Kolejny etap obejmuje testy ekranów Compose i nawigacji. Scenariusze Maestro, pomiary NF na sprzęcie, uzupełnienie rozdziału 8.4 i Dokka pozostają do wykonania. Wynik testów jednostkowych nie zmienia automatycznie statusu scenariuszy odbiorczych MOB/PERF/REL/SEC.
