# Backend lokalny i połączenie z Androida

Polecenia poniżej uruchamiaj z katalogu głównego projektu `zpi-android`.
Wymagane są Docker Compose oraz telefon lub emulator z Androidem 15 (API 35) lub nowszym.

## Uruchomienie backendu

Przygotuj `backend/.env` z wartościami wymaganymi przez `compose.yaml`:
`POSTGRES_PASSWORD`, `AUTH_DB_PASSWORD`, `REST_DB_PASSWORD`, `SYNC_DB_PASSWORD`,
`SYNC_STORAGE_PASSWORD`, `JWT_SECRET`, `SUPABASE_ANON_KEY`,
`SUPABASE_SERVICE_ROLE_KEY`, `test_key`, `HOST` i `PUBLIC_HOST`.
Klucze JWT `anon` i `service_role` muszą być podpisane tym samym `JWT_SECRET`,
którego używają Auth, PostgREST i PowerSync. `test_key` jest dodatkowym kluczem
administracyjnym bramy, przeznaczonym do lokalnych testów integracyjnych.

Dla emulatora lub telefonu podłączonego przez `adb reverse` ustaw:

```dotenv
HOST=127.0.0.1
PUBLIC_HOST=127.0.0.1
```

```powershell
docker compose -f backend/compose.yaml up -d --wait
docker compose -f backend/compose.yaml ps
```

Supabase (Auth i REST przez bramę) działa na porcie `54321`, PowerSync na `8080`.
PostgreSQL jest dostępny tylko z komputera na `127.0.0.1:54322`.

## Wartości w `local.properties`

Plik znajduje się w katalogu głównym projektu. Zachowaj istniejący wpis `sdk.dir`.
Adresy podawaj z perspektywy urządzenia, na którym działa aplikacja.

Przykład dla emulatora Android Studio i backendu uruchomionego na tym samym komputerze:

```properties
SUPABASE_URL=http://10.0.2.2:54321
SUPABASE_ANON_KEY=<SUPABASE_ANON_KEY z backend/.env>
POWERSYNC_URL=http://10.0.2.2:8080

TEST_SUPABASE_URL=http://10.0.2.2:54321
TEST_SUPABASE_ANON_KEY=<SUPABASE_ANON_KEY z backend/.env>
TEST_POWERSYNC_URL=http://10.0.2.2:8080
TEST_KEY=<test_key z backend/.env>
```

| Wpis | Zastosowanie |
| --- | --- |
| `SUPABASE_URL`, `SUPABASE_ANON_KEY`, `POWERSYNC_URL` | Konfiguracja aplikacji w `BuildConfig` i testy `testApp*`. |
| `TEST_SUPABASE_URL`, `TEST_SUPABASE_ANON_KEY`, `TEST_POWERSYNC_URL` | Osobna konfiguracja backendu testowego przekazywana jako argumenty instrumentacji; testy `testLocal*`. |
| `TEST_KEY` | Klucz administracyjny używany przez pozostałe testy integracyjne do przygotowania danych. `BackendConnectionTest` go nie potrzebuje. |

`SUPABASE_*` może wskazywać inne środowisko niż `TEST_*`. Dla zdalnego Supabase
podaj URL projektu HTTPS i jego klucz `anon`, a dla PowerSync adres odpowiedniej instancji.
Do pól `*_ANON_KEY` wpisuj wyłącznie klucz publiczny `anon`, nigdy `service_role` ani `test_key`.
`local.properties` i `backend/.env` są ignorowane przez Git.

Istniejący skrypt może przepisać **obie** konfiguracje z `backend/.env`:

```powershell
python scripts/configure_integration_tests.py backend/.env local.properties --host 10.0.2.2
```

Skrypt nadpisuje także konfigurację aplikacji `SUPABASE_*` i `POWERSYNC_URL`.
Po zmianie `local.properties` wykonaj Gradle Sync i ponownie zbuduj aplikację oraz APK testów.

## Emulator, telefon przez USB i telefon w Wi-Fi

| Urządzenie | Host w obu zestawach URL-i w `local.properties` | `HOST` w `backend/.env` |
| --- | --- | --- |
| Emulator Android Studio | `10.0.2.2` | `127.0.0.1` |
| Telefon przez USB z `adb reverse` | `127.0.0.1` | `127.0.0.1` |
| Telefon w tej samej sieci Wi-Fi | IP komputera, np. `192.168.1.14` | `0.0.0.0` lub IP interfejsu komputera |

### Emulator

`10.0.2.2` prowadzi do komputera hosta. `127.0.0.1` i `localhost` prowadzą do samego
emulatora, chyba że skonfigurowano `adb reverse`.

### Telefon przez USB

Włącz debugowanie USB i przekieruj oba porty:

```powershell
adb reverse tcp:54321 tcp:54321
adb reverse tcp:8080 tcp:8080
```

Ustaw `SUPABASE_URL` i `TEST_SUPABASE_URL` na `http://127.0.0.1:54321`,
a `POWERSYNC_URL` i `TEST_POWERSYNC_URL` na `http://127.0.0.1:8080`.
Przekierowania mogą wymagać ponownego ustawienia po rozłączeniu lub restarcie urządzenia.
Jeżeli podłączono kilka urządzeń, dodaj `adb -s <serial>`.

### Telefon w Wi-Fi

Telefon i komputer muszą być w tej samej sieci, bez izolacji klientów.
Dla przykładowego IP komputera `192.168.1.14` ustaw w `backend/.env`:

```dotenv
HOST=0.0.0.0
PUBLIC_HOST=192.168.1.14
```

Ponownie uruchom `docker compose -f backend/compose.yaml up -d --wait`.
Ustaw oba URL-e Supabase na `http://192.168.1.14:54321`, a oba URL-e PowerSync
na `http://192.168.1.14:8080`. Dopuść porty TCP `54321` i `8080` w zaporze komputera
dla sieci prywatnej. `0.0.0.0` służy do nasłuchiwania serwera; w aplikacji wpisz IP komputera.

## Wariant debug i uprawnienia

Do lokalnego backendu HTTP używaj wariantu **debug** w Android Studio (Build Variants).
Samo podłączenie debuggera nie jest wymagane; zwykłe Run wariantu debug wystarczy.

Manifest debug zawiera `ACCESS_LOCAL_NETWORK` oraz konfigurację dopuszczającą HTTP
w `app/src/debug/res/xml/local_network_security_config.xml`. Obecnie dozwolone hosty
to `10.0.2.2`, `127.0.0.1`, `localhost` i `192.168.1.14`.
Jeżeli komputer ma inny adres LAN, dodaj go do istniejącego `domain-config`:

```xml
<domain includeSubdomains="false">192.168.1.20</domain>
```

Na Androidzie 17 (API 37) aplikacja z obecnym `targetSdk=37` potrzebuje także zgody
użytkownika na dostęp do sieci lokalnej. Przy uruchamianiu aplikacji zezwól na ten dostęp.
`BackendConnectionTest` nadaje to uprawnienie przez instrumentację na API 37+ w debug,
więc nie wymaga wcześniejszego otwarcia ekranu aplikacji.
Wariant release nie zawiera lokalnych wyjątków debug; dla zdalnego backendu używaj HTTPS.

## Test połączenia z urządzenia

Uruchom klasę `BackendConnectionTest` w Android Studio, wybierając telefon lub emulator,
albo wykonaj:

```powershell
.\gradlew.bat :app:connectedDebugAndroidTest "-Pandroid.testInstrumentationRunnerArguments.class=com.example.zpi_android.data.integration.BackendConnectionTest"
```

Testy wykonują żądania HTTP w procesie Androida na wybranym urządzeniu:

- `testLocalSupabaseConnection` sprawdza `TEST_SUPABASE_URL` i `TEST_SUPABASE_ANON_KEY`.
- `testAppSupabaseConnection` sprawdza `SUPABASE_URL` i `SUPABASE_ANON_KEY` z `BuildConfig` aplikacji.
- `testLocalPowerSyncConnection` i `testAppPowerSyncConnection` sprawdzają odpowiedni adres PowerSync.

Supabase musi odpowiedzieć HTTP **200** na `/auth/v1/health`, `/auth/v1/settings`
i `/rest/v1/`. Żądania zawierają klucz `anon` i profil REST `app`, zgodny z aplikacją.
PowerSync musi odpowiedzieć HTTP **200** na `/probes/readiness`.
Każde żądanie ma limit 10 sekund; przekierowania oraz błędy 4xx/5xx powodują niepowodzenie.
Testy tylko odczytują stan usług: nie tworzą kont ani danych i nie sprawdzają pełnej synchronizacji.

Przy błędzie sprawdź URL i status HTTP w wyniku testu:

- Brak wartości: uzupełnij wskazany wpis i przebuduj APK-i.
- Timeout / connection refused: sprawdź host widziany przez urządzenie, kontenery, porty, zaporę i `adb reverse`.
- Cleartext not permitted: wybierz debug i dodaj właściwy host do konfiguracji sieciowej debug.
- Permission denied: sprawdź zgodę na sieć lokalną na API 37+.
- HTTP 401/403: sprawdź klucz `anon`, jego zgodność z backendem i konfigurację bramy.
- HTTP 404/5xx: sprawdź adres bazowy i stan usług; PowerSync 503 oznacza brak gotowości.

Pozostałe testy dziedziczące po `LocalBackendIntegrationTest` dopuszczają obecnie tylko
`10.0.2.2`, `127.0.0.1` i `localhost`; na telefonie uruchamiaj je przez `adb reverse`.
Ograniczenie to nie dotyczy `BackendConnectionTest`.

Dokumentacja Androida: [sieć emulatora](https://developer.android.com/studio/run/emulator-networking-address),
[konfiguracja bezpieczeństwa sieci](https://developer.android.com/privacy-and-security/security-config),
[uprawnienie do sieci lokalnej](https://developer.android.com/privacy-and-security/local-network-permission).

## Testy RLS i usuwania kaskadowego

Skrypt SQL oraz runner Pythona znajdują się w `backend/tests`.
Instrukcja połączenia z lokalnym PostgreSQL i zewnętrznym Supabase:
[backend/tests/README.md](tests/README.md).
