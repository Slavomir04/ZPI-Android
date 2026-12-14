# Pomiar początkowy testów i pokrycia frontendu

## Konfiguracja pomiaru

Pomiar wykonano 12 grudnia 2026 r. na branchu `test/frontend-coverage-e2e`, dla kodu aplikacji z commita `91d41e56b057090fdc316aeefd0654360bb3b149` i lokalnej konfiguracji pokrycia w `app/build.gradle.kts`. Użyto Gradle 9.6.0, AGP 9.4.1, Kotlin 2.3.21, JDK 25 i JaCoCo 0.8.16. Wariant aplikacji to `debug`.

Testy instrumentacyjne wykonano na telefonie Motorola moto g84 5G z Androidem 15 / API 35. Lokalny backend działał jako projekt Docker `gimu-coverage`, z PostgreSQL, Supabase Auth/PostgREST i PowerSync. Telefon łączył się przez USB z przekierowaniem portów 54321 i 8080. Konfiguracja `TEST_*` wskazywała backend lokalny. Testy połączenia `testApp*` korzystały z istniejącej konfiguracji chmurowej aplikacji.

Wcześniejsza próba na emulatorze zakończyła się błędem instalacji APK z powodu niewystarczającego miejsca. Dane do łącznego raportu pochodzą z późniejszego pełnego przebiegu na telefonie.

## Wyniki wykonania

| Zestaw | Wykonane | Zaliczone | Niepowodzenia | Pominięte |
| --- | ---: | ---: | ---: | ---: |
| Testy JVM | 212 | 212 | 0 | 0 |
| Testy instrumentacyjne Androida | 118 | 116 | 2 | 0 |
| Łącznie | 330 | 328 | 2 | 0 |

Testy JVM uruchomiono w bieżącej sesji z instrumentacją JaCoCo. Późniejsze zadanie łączone wykorzystało ich aktualne wyniki Gradle. Wszystkie 118 testów Androida wykonano na telefonie. W obecnym zestawie znajdują się testy jednostkowe logiki UI, testy domeny, repozytoriów i integracji, a także dwa przykładowe testy projektu. Brakuje testów interakcji ekranów Compose oraz scenariuszy Maestro.

| Klasa testów Androida | Wykonane | Niepowodzenia |
| --- | ---: | ---: |
| `ExampleInstrumentedTest` | 1 | 0 |
| `BackendConnectionTest` | 4 | 1 |
| `PowerSyncDeviceRepositoryIntegrationTest` | 6 | 0 |
| `PowerSyncExerciseRepositoryIntegrationTest` | 15 | 0 |
| `PowerSyncExerciseTemplateRepositoryIntegrationTest` | 14 | 1 |
| `PowerSyncSyncRepositoryIntegrationTest` | 4 | 0 |
| `SupabaseAuthRepositoryIntegrationTest` | 17 | 0 |
| `PowerSyncRepositoryObservationTest` | 54 | 0 |
| `BMI270HmmPhaseDetectorInstrumentedTest` | 3 | 0 |

## Pokrycie frontendu

Mianownik obejmuje wykonywalne linie 51 plików w `ui` oraz `MainActivity.kt`, zgodnie z [planem](PLAN_TESTOW_APLIKACJI.md). Sprawdzono obecność wszystkich 52 plików źródłowych w raporcie. Nie wykluczono ekranów, ViewModeli ani nawigacji z zerowym pokryciem.

| Pomiar | Pokryte linie | Wszystkie linie | Pokrycie |
| --- | ---: | ---: | ---: |
| JVM | 530 | 4719 | 11,23% |
| JVM i Android łącznie | 556 | 4719 | **11,78%** |

Do progu 90% przy obecnym mianowniku wymagane jest pokrycie co najmniej 4248 linii. Brakuje 3692 linii względem wyniku łącznego. Jest to stan początkowy przed dopisaniem testów.

| Obszar | Pokryte / wszystkie linie | Pokrycie |
| --- | ---: | ---: |
| `MainActivity` | 0 / 5 | 0,00% |
| `ui/auth` | 18 / 244 | 7,38% |
| `ui/common` | 0 / 251 | 0,00% |
| `ui/common/charts` | 13 / 185 | 7,03% |
| `ui/common/components` | 0 / 238 | 0,00% |
| `ui/deviceconnection` | 30 / 533 | 5,63% |
| `ui/exercise` | 22 / 317 | 6,94% |
| `ui/exercise/editor` | 177 / 470 | 37,66% |
| `ui/exercise/mounting` | 0 / 65 | 0,00% |
| `ui/exercise/summary` | 46 / 699 | 6,58% |
| `ui/exercise/training` | 80 / 849 | 9,42% |
| `ui/history` | 64 / 279 | 22,94% |
| `ui/mainscreen` | 22 / 290 | 7,59% |
| `ui/statistics` | 84 / 253 | 33,20% |
| `ui/theme` | 0 / 41 | 0,00% |

Priorytetem kolejnego etapu są ViewModele logowania, rejestracji, sesji aplikacji, urządzeń, listy szablonów, treningu, historii, podsumowania, statystyk i dashboardu. Raport wykazuje zerowe pokrycie wielu z nich. `TemplateEditorViewModel.kt` ma 177 pokrytych linii z 226. Ekrany oraz nawigacja wymagają w następnej kolejności testów Compose UI.

## Wykryte niepowodzenia

### BASE-01 — odpowiedź HTTP 401 z chmurowego Supabase

`BackendConnectionTest.testAppSupabaseConnection` oczekuje HTTP 200 na endpointach konfiguracji aplikacji. Żądanie do `/rest/v1/` skonfigurowanego chmurowego Supabase zwróciło HTTP 401. Lokalny test połączenia Supabase przeszedł, podobnie jak oba testy połączenia PowerSync.

Wynik wskazuje problem dostępu do chmurowego REST przy aktualnej konfiguracji. Sam kod HTTP nie rozstrzyga, czy przyczyną jest klucz, uprawnienie czy ustawienia usługi. Do sprawdzenia pozostają konfiguracja `SUPABASE_ANON_KEY` i uprawnienia API po stronie chmury. Testu nie wyłączono i nie zastąpiono jego oczekiwanego wyniku.

### BASE-02 — szablon przyjmuje urządzenie oznaczone jako usunięte

`PowerSyncExerciseTemplateRepositoryIntegrationTest.shouldRejectMissingOrDeletedDevicesWithoutChangingTemplateAndLinks` nie otrzymał oczekiwanego `IllegalArgumentException`.

Przegląd kodu wskazał, że `ExerciseTemplateQueries.findExistingDeviceIds` sprawdza identyfikatory przez `WHERE id IN (...)`, bez warunku `deleted_at IS NULL`. Istniejący rekord usuniętego logicznie urządzenia spełnia tę walidację, a repozytorium dopuszcza go przy zapisie szablonu. Test oczekuje odrzucenia urządzenia oraz zachowania wcześniejszego szablonu i jego powiązań.

Miejsce wymagające poprawki znajduje się w [ExerciseTemplateQueries.kt](../../app/src/main/java/com/example/zpi_android/data/powersync/exercise/queries/ExerciseTemplateQueries.kt). W etapie pomiaru początkowego zapisano problem i jego przyczynę. Wynik 116/118 zachowuje stan badanego kodu.

## Raportowanie i kontrola progu

Pełne wywołanie `:app:frontendUnitCoverageReport :app:verifyFrontendCoverage` zakończyło się niepowodzeniem zadania `connectedDebugAndroidTest` z powodu dwóch testów. Standardowa ścieżka propaguje ten błąd i zatrzymuje zależne raportowanie.

Do pomiaru diagnostycznego wykorzystano kompletne dane wykonania `.exec` z JVM i `.ec` z telefonu, bez zmian kodu pomiędzy testami a raportowaniem. Polecenie poniżej wygenerowało łączny raport oraz sprawdziło próg na zachowanych danych.

```powershell
.\gradlew.bat :app:verifyFrontendCoverage -x :app:testDebugUnitTest -x :app:connectedDebugAndroidTest --console=plain
```

Kontrola progu prawidłowo zakończyła się błędem `Rule violated ... lines covered ratio is 0.11, but expected minimum is 0.90`. Komunikat JaCoCo przedstawia skrócony współczynnik, natomiast dokładne liczniki raportu to 556/4719. Pominięcie ponownego uruchomienia testów służyło wyłącznie analizie zebranego przebiegu. Dwa niepowodzenia testów pozostają częścią wyniku.

Lokalne artefakty znajdują się pod poniższymi ścieżkami od katalogu repozytorium. Katalog `build` jest ignorowany przez Git i kolejne wykonania mogą zastąpić jego zawartość. Niniejszy dokument utrwala podsumowanie tego pomiaru.

| Artefakt | Ścieżka |
| --- | --- |
| Raport testów JVM | `app/build/reports/tests/testDebugUnitTest/index.html` |
| Raport testów Androida | `app/build/reports/androidTests/connected/debug/index.html` |
| Wyniki Androida w XML | `app/build/outputs/androidTest-results/connected/debug/TEST-moto g84 5G - 15.xml` |
| Raport pokrycia JVM | `app/build/reports/frontendCoverage/unit/html/index.html` |
| Raport łącznego pokrycia | `app/build/reports/frontendCoverage/combined/html/index.html` |
| Liczniki łącznego pokrycia XML | `app/build/reports/frontendCoverage/combined/coverage.xml` |

Polecenia odtworzenia pomiaru oraz wymagania środowiska zawiera [instrukcja uruchamiania](README.md).
