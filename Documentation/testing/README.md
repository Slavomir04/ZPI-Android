# Uruchamianie testów i pomiar pokrycia frontendu

Scenariusze E2E na telefonie i ich wyniki opisuje [raport Maestro](MAESTRO.md).
Dokumentację API generowaną przez Dokka opisuje [instrukcja Dokka](DOKKA.md).
Materiał do rozdziału pracy o testach aplikacji jest w [szkicu 8.4](ROZDZIAL_8_4_SZKIC.md).
Metodę i wyniki pomiaru czasu reakcji UI zawiera [raport responsywności](POMIAR_RESPONSYWNOSCI_UI.md).

Zakres pomiaru określa [plan testów](PLAN_TESTOW_APLIKACJI.md). Obejmuje wszystkie wykonywalne linie pakietu `ui` oraz `MainActivity`, również w klasach, których testy nie uruchomiły. Raporty powstają dla wariantu `debug` i używają JaCoCo 0.8.16.

Polecenia PowerShell należy wykonywać w katalogu głównym repozytorium. Gradle Wrapper korzysta z JDK wskazanego przez `gradle/gradle-daemon-jvm.properties`. SDK Androida powinno być skonfigurowane w `local.properties`.

## Testy JVM i raport pokrycia

```powershell
.\gradlew.bat :app:frontendUnitCoverageReport --console=plain
```

Zadanie uruchamia pełny zestaw `testDebugUnitTest` i tworzy raport dla całego zakresu frontendu. Powtórne wywołanie może wykorzystać aktualne wyniki Gradle, jeżeli kod, konfiguracja i dane wejściowe pozostały takie same. Testy JVM nie wymagają telefonu ani Dockera. Zakres nowych testów ViewModeli i wynik pomiaru opisuje [raport etapu 5](TESTY_JEDNOSTKOWE.md).

| Artefakt | Ścieżka od katalogu repozytorium |
| --- | --- |
| Wyniki testów JVM | `app/build/reports/tests/testDebugUnitTest/index.html` |
| Wyniki testów JVM w XML | `app/build/test-results/testDebugUnitTest/TEST-*.xml` |
| Pokrycie JVM w HTML | `app/build/reports/frontendCoverage/unit/html/index.html` |
| Pokrycie JVM w XML | `app/build/reports/frontendCoverage/unit/coverage.xml` |

## Telefon lub emulator i backend

Istniejące testy w `androidTest` obejmują repozytoria, backend i analizę ONNX. Wymagają urządzenia z Androidem API 35 lub nowszym. Zestaw integracyjny wymaga działającego lokalnego backendu opisanego w [instrukcji backendu](../../backend/README.md).

Do pomiaru początkowego przygotowano lokalny projekt Docker `gimu-coverage` z własnym wolumenem danych. Jego konfiguracja znajduje się w ignorowanym przez Git `backend/.env`.

```powershell
docker compose -p gimu-coverage -f backend/compose.yaml up -d --wait
docker compose -p gimu-coverage -f backend/compose.yaml ps
```

W `local.properties` należy ustawić `TEST_SUPABASE_URL`, `TEST_SUPABASE_ANON_KEY`, `TEST_POWERSYNC_URL` i `TEST_KEY` zgodnie z uruchomionym backendem. `TEST_KEY` dla istniejących testów administracyjnych musi być tokenem JWT z rolą `service_role`, akceptowanym przez lokalną bramę i Auth. Sekrety pozostają w plikach lokalnych.

Dla telefonu po USB należy włączyć debugowanie, zaakceptować komputer i przekierować porty. Jeżeli `adb` nie jest w `PATH`, zmienna poniżej wskazuje standardową lokalizację SDK na Windows.

```powershell
$adb = "$env:LOCALAPPDATA\Android\Sdk\platform-tools\adb.exe"
& $adb devices -l
$env:ANDROID_SERIAL = 'ZT322JVSDD'
& $adb -s $env:ANDROID_SERIAL reverse tcp:54321 tcp:54321
& $adb -s $env:ANDROID_SERIAL reverse tcp:8080 tcp:8080
```

Wartość `ANDROID_SERIAL` należy dostosować do urządzenia z listy. Wybór jest istotny przy jednocześnie uruchomionym emulatorze i podłączonym telefonie. Telefon używa adresów `TEST_SUPABASE_URL=http://127.0.0.1:54321` i `TEST_POWERSYNC_URL=http://127.0.0.1:8080`. Po ponownym podłączeniu telefonu przekierowania mogą wymagać odtworzenia. Emulator Android Studio może używać `10.0.2.2` jako adresu komputera.

`BackendConnectionTest` sprawdza zarówno konfigurację `TEST_*`, jak i adresy `SUPABASE_*`/`POWERSYNC_URL` aplikacji. Jeżeli aplikacja ma konfigurację chmurową, dwa testy połączenia wymagają dostępu do tych usług. Pozostałe testy integracyjne wymagają lokalnych adresów `TEST_*` i tworzą tam dane testowe.

## Łączny raport i próg 90%

```powershell
.\gradlew.bat :app:frontendCoverageReport --console=plain
```

Zadanie uruchamia testy JVM oraz `connectedDebugAndroidTest`, a następnie łączy dane JaCoCo z obu zestawów. Wyniki znajdują się w `app/build/reports/frontendCoverage/combined/html/index.html` i `app/build/reports/frontendCoverage/combined/coverage.xml`.

```powershell
.\gradlew.bat :app:verifyFrontendCoverage --console=plain
```

Zadanie weryfikujące zależy od łącznego raportu i wymaga co najmniej 90% pokrycia linii. Kod wyjścia różny od zera przy niższym pokryciu jest oczekiwanym wynikiem kontroli progu. Raport HTML/XML pozwala odróżnić niskie pokrycie od błędu wykonania testów. Wyniki testów Androida są zapisywane przez AGP w `app/build/outputs/androidTest-results/connected/` i `app/build/reports/androidTests/connected/`.

Do pełnego pomiaru używamy całego zestawu bez filtrów klas i metod. Parametr `-PphaseDetectorOnly=true` oraz argumenty instrumentacji `class`/`notClass` ograniczają wykonanie i wymagają jawnego oznaczenia takiego raportu jako częściowego.

Przy potrzebie całkowicie świeżego pomiaru można wykonać `clean` przed generowaniem raportu. Usuwa to poprzednie artefakty w `build`, więc raporty stanowiące dowód konkretnego pomiaru należy wcześniej zachować.

## Zasady konfiguracji

Klasy do analizy pochodzą z publicznego API artefaktów AGP `ScopedArtifact.CLASSES` dla projektu. Filtr obejmuje `ui/**/*.class`, `MainActivity.class` i klasy zagnieżdżone aktywności, z wyłączeniem generowanych klas Hilt. Zachowuje lambdy i funkcje Compose. JaCoCo obsługuje filtrowanie syntetycznych instrukcji Kotlin/Compose. Nazwy źródeł bibliotek inline mogą pojawić się w raporcie bez wykonywalnych linii i nie zwiększają wtedy mianownika.

Oba zestawy używają tej samej wersji JaCoCo. Raport łączy plik `.exec` testów JVM oraz pliki `.ec` testów Androida z tego samego buildu. Próg jest liczony dla całości frontendu, a HTML zawiera podział na pakiety i pliki. Aktualizacja wersji kompilatora lub narzędzia pokrycia wymaga ponownego sprawdzenia zakresu i liczby linii.

Konfiguracja opiera się na flagach `enableUnitTestCoverage` i `enableAndroidTestCoverage` AGP oraz zadaniach raportowania JaCoCo. Dokumentacja producentów opisuje [pomiar pokrycia Androida](https://developer.android.com/studio/test/coverage-report) i [obsługę Kotlin/Compose w JaCoCo](https://www.jacoco.org/jacoco/trunk/doc/changes.html).

## Raport diagnostyczny po nieudanych testach

Jeżeli pełny przebieg testów zakończył się błędami, ale zapisał kompletne dane pokrycia, można wygenerować raport do diagnozy z tych danych.

```powershell
.\gradlew.bat :app:verifyFrontendCoverage -x :app:testDebugUnitTest -x :app:connectedDebugAndroidTest --console=plain
```

To polecenie pomija ponowne wykonanie testów. Wymaga zachowanych danych `.exec` i `.ec` z aktualnego kodu oraz wyników testów, których dotyczą. Wynik należy opisać wraz z niepowodzeniami poprzedniego przebiegu. Do weryfikacji odbiorczej należy używać zwykłego `verifyFrontendCoverage`, które uruchamia testy i propaguje ich błędy. Pomiar początkowy z takim raportem diagnostycznym opisano w [wynikach etapu 4](POMIAR_POCZATKOWY.md).
