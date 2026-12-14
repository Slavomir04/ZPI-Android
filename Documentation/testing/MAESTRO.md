# Etap 7 — Maestro E2E

Przepływy w `.maestro/` sprawdzają logowanie i walidację, utworzenie szablonu, trening z odtwarzanym nagraniem IMU, połączenie z jednym fizycznym czujnikiem oraz przejścia przez historię, statystyki, urządzenia i instrukcję montażu. Są to scenariusze aplikacji uruchomionej bez podstawiania ViewModeli. Scenariusze wymagające konta używają lokalnego Supabase/PowerSync i osobnego konta testowego. Synchronizacja między dwiema instalacjami nie została jeszcze sprawdzona.

## Przygotowanie telefonu

Przepływy wykonano na telefonie z Maestro 2.12.1. CLI pobrano tymczasowo do ignorowanego katalogu `build/maestro-cli/maestro/bin/maestro.bat`; przy nowym stanowisku można skorzystać z [instrukcji instalacji Maestro](https://docs.maestro.dev/get-started/quickstart.md). Sprawdź `maestro --version` i `adb devices`.

Backend lokalny uruchamia się według [instrukcji projektu](../../backend/README.md). Aplikacja używana przez Maestro musi mieć `SUPABASE_URL`, `SUPABASE_ANON_KEY` i `POWERSYNC_URL` wskazujące ten backend; samo `TEST_*` konfiguruje jedynie testy instrumentowane. Przy telefonie po USB użyj `http://127.0.0.1:54321` i `http://127.0.0.1:8080` oraz `adb reverse` dla obu portów. Klucz w aplikacji ma być publicznym kluczem `anon`, nigdy kluczem administracyjnym.

```powershell
$env:ANDROID_SERIAL = 'ZT322JVSDD'
adb -s $env:ANDROID_SERIAL reverse tcp:54321 tcp:54321
adb -s $env:ANDROID_SERIAL reverse tcp:8080 tcp:8080
.\gradlew.bat :app:installDebug
& './build/maestro-cli/maestro/bin/maestro.bat' test .maestro/01-auth-validation.yaml
```

Test konta używa nowego, unikalnego adresu e-mail w `E2E_EMAIL`, hasła `E2E_PASSWORD` o długości co najmniej ośmiu znaków i unikalnej nazwy `E2E_TEMPLATE_NAME`. Backend projektu ma włączone automatyczne potwierdzanie kont (`GOTRUE_MAILER_AUTOCONFIRM=true`). Przekazuj wartości przez parametry Maestro; nie zapisuj hasła w repozytorium. Przepływ `02-account-template.yaml` tworzy konto i szablon. Przepływ `03-login-history-devices.yaml` loguje się na to samo konto i wymaga wykonania `02` wcześniej.

```powershell
& './build/maestro-cli/maestro/bin/maestro.bat' test -e E2E_EMAIL='unikalny-adres@example.com' -e E2E_PASSWORD='haslo-testowe' -e E2E_TEMPLATE_NAME='Trening 2026-12-13-01' .maestro/02-account-template.yaml
& './build/maestro-cli/maestro/bin/maestro.bat' test -e E2E_EMAIL='unikalny-adres@example.com' -e E2E_PASSWORD='haslo-testowe' .maestro/03-login-history-devices.yaml
```

## Wynik wykonania — 13 grudnia 2026

| Przepływ | Wynik | Sprawdzone kroki |
| --- | --- | --- |
| `01-auth-validation.yaml` | ZALICZONY | Nawigacja między logowaniem, odzyskiwaniem hasła i rejestracją |
| `02-account-template.yaml` | ZALICZONY | Rejestracja nowego konta, utworzenie i odczyt szablonu |
| `03-login-history-devices.yaml` | ZALICZONY | Ponowne logowanie, historia, statystyki, urządzenia i instrukcja montażu |

Środowisko: moto g84 5G, Android 15/API 35, Maestro 2.12.1, commit bazowy `91d41e5` z lokalnymi zmianami testów, lokalny backend `gimu-coverage` i przekierowanie portów ADB. Scenariusze 02 i 03 użyły tego samego jednorazowego konta w wydzielonym backendzie. Hasła nie zapisano w repozytorium. Logi i artefakty lokalnego przebiegu są w ignorowanym katalogu `build/maestro-home/.maestro/tests/`; ostatnie udane przebiegi to `2026-12-13_020526` i `2026-12-13_020646` (czas narzędzia). Pierwsza próba scenariusza 02 zatrzymała się na przycisku zasłoniętym klawiaturą; po dodaniu `hideKeyboard` pełny przebieg przeszedł.

Podstawowe przepływy 01–03 nie potwierdzają skanowania i łączenia modułów BLE, wykonywania serii, podglądu analizy na żywo, raportu po serii, synchronizacji między instalacjami ani pomiarów opóźnień i responsywności. Samo otwarcie pustej historii i statystyk nie weryfikuje liczb w raportach.

## Trening z odtwarzanym nagraniem IMU

Wariant debug można zbudować z `-PimuReplayE2e=true`. Wtedy `IBleSensorManager` dostarcza jedno wirtualne połączenie i próbki do zwykłego `ModuleService`, detektora faz, `DeadLiftSession` oraz zapisu treningu. Bez tej flagi debug używa rzeczywistego BLE; wariant release zawsze ma ją wyłączoną. Źródłem jest pierwszych 430 próbek nagrania `dead_lift_8_wiki` z `app/src/sharedTest/resources/deadlift_hmm_reference.json`, zapisanych w `app/src/debug/assets/imu_replay_e2e.csv`. Próbki mają częstotliwość odtwarzania 10 Hz i zakresy BMI270 zapisane w referencji; plik CSV ma SHA-256 `4a686a4329a85654447cc77e6b95efa1a3e1905a586e8fd8383cd3c777de082a`. Po końcu nagranie powtarza się. Ponieważ start serii zależy od czasu obsługi interfejsu, liczba powtórzeń w krótkiej serii może się różnić.

Ustaw lokalne adresy aplikacji w `local.properties`, zgodnie z opisem wyżej, i przekieruj porty ADB. Gdy jednocześnie działa emulator, instaluj APK na wybranym urządzeniu, ponieważ `:app:installDebug` próbuje instalacji na wszystkich podłączonych urządzeniach.

```powershell
.\gradlew.bat :app:assembleDebug '-PimuReplayE2e=true'
$adb = "$env:LOCALAPPDATA\Android\Sdk\platform-tools\adb.exe"
& $adb -s ZT322JVSDD install -r app/build/outputs/apk/debug/app-debug.apk
& './build/maestro-cli/maestro/bin/maestro.bat' test -e E2E_EMAIL='nowy-adres@example.com' -e E2E_PASSWORD='haslo-testowe' -e E2E_TEMPLATE_NAME='Replay 01' .maestro/04-imu-replay-training.yaml
```

Scenariusz 04 tworzy konto i szablon, rozpoczyna serię, odbiera analizowane próbki, zapisuje serię i kończy trening. Wywołuje scenariusz 05, który sprawdza ekran raportu i obecność treningu w historii. W przebiegu na moto g84 5G (Android 15/API 35) scenariusz 04 przeszedł do zakończenia treningu, a uruchomiony bezpośrednio po nim 05 przeszedł w całości. Podsumowanie serii pokazało jedno automatycznie wykryte powtórzenie i wykres przyspieszenia. Pierwsza próba 04 zapisała serię, lecz zatrzymała się na niewidocznym bez przewinięcia przycisku; po dodaniu przewijania przebieg 04 przeszedł. Logi są w lokalnym `build/maestro-home/.maestro/tests/`.

Replay nie sprawdza radiowego skanowania, łączenia dwóch modułów, utraty łącza, symetrii dwóch źródeł ani zgodności wykrytych powtórzeń z pełną referencją nagrania. Osobny [pomiar responsywności UI](POMIAR_RESPONSYWNOSCI_UI.md) wykonano później na jednym fizycznym module. W testowanym fragmencie replay wykres prędkości był niedostępny, ponieważ część ruchów nie została zmierzona; nie należy raportować jego poprawności jako zaliczonej.

## Jeden fizyczny czujnik BLE

Na moto g84 5G (Android 15/API 35) w zwykłym wariancie debug aplikacja wykryła moduł pod nazwą `GIMU Device`. Scenariusz `06-ble-one-device.yaml` zakończył się wynikiem **ZALICZONY**: skanowanie wykryło moduł, po „Połącz” UI pokazał `Połączone moduły (1/2)` i status `Aktywny · … próbek/s`, a po „Rozłącz” wrócił do `Połączone moduły (0/2)`. Osobny scenariusz `07-ble-connect-stream-disconnect.yaml`, rozpoczynający się od już wykrytego urządzenia, również przeszedł. Testy wykonały się na fizycznym czujniku, bez źródła replay. Lokalne wyniki Maestro znajdują się w `build/maestro-home/.maestro/tests/`.

Scenariusz `08-physical-one-device-training.yaml` również zakończył się wynikiem **ZALICZONY** na tym samym czujniku: ponowne skanowanie i połączenie, aktywny odbiór próbek, rozpoczęcie i zakończenie serii, ekran „Seria 1 zapisana”, zakończenie treningu, otwarcie raportu oraz obecność treningu w historii. Ten przebieg potwierdza ścieżkę zapisu z fizycznym modułem; nie weryfikuje liczby powtórzeń względem oznaczonego nagrania ani parametrów dynamiki. Test dwóch modułów i próbę nagłej utraty łącza wyłączono z bieżącego zakresu.

## Nieprawidłowe działania użytkownika

Scenariusz `14-invalid-actions.yaml` zakończył się wynikiem **ZALICZONY** na moto g84 5G z lokalnym backendem i zwykłym wariantem debug. Sprawdził komunikat przy zapisie szablonu bez nazwy, powrót z formularza bez zapisu, ekran treningu bez połączonego modułu, odrzucenie błędnego hasła oraz walidację niepoprawnego adresu e-mail. Przebieg jest w `build/maestro-home/.maestro/tests/2026-12-13_135313/` (czas narzędzia). Maestro identyfikuje tekst przycisku Compose jako osobny węzeł, dlatego sprawdzenie wyłączonego stanu przycisku opiera się na testach Compose UI i hierarchii zapisanej podczas przebiegu; sam scenariusz E2E sprawdza widoczny komunikat „Brak połączonego modułu”. Próby z dwoma modułami i nagłą utratą połączenia są poza uzgodnionym zakresem.
