# Etap 6 — testy ekranów Compose i nawigacji

Testy uruchomiono na moto g84 5G (Android 15/API 35). Dziewięć klas obejmuje **28 testów UI**: formularze konta, szablony i edytor, historię, statystyki, raporty i korekty serii, Bluetooth, trening oraz przejścia przez `MainActivity`. Wynik filtrowanego przebiegu: **28/28 zaliczonych**.

Testy ekranów podają kontrolowane stany i sprawdzają widoczność, dostępność oraz akcje użytkownika. `NavigationTest` używa Hilt i testowych repozytoriów do sprawdzenia przejść między ekranami, logowania, tworzenia szablonu, otwierania raportu i wylogowania.

Po połączeniu pełnych testów JVM z testami UI raport JaCoCo wskazał początkowo **4321/4721 linii (91,53%)** całego frontendu, według zakresu z [planu](PLAN_TESTOW_APLIKACJI.md). Pierwszy pomiar miał filtr pakietu UI, a późniejszy pełny przebieg bez filtra potwierdził ten sam wynik. Po dodaniu instrumentacji do pomiaru responsywności ponowiono pełny przebieg 13 grudnia 2026 na lokalnym backendzie. **Aktualny wynik to 4326/4756 linii (90,96%), 279/279 testów JVM, 146/146 testów Androida i zaliczone `:app:verifyFrontendCoverage`**. Wcześniejszy błąd HTTP 401 dotyczył połączenia z zewnętrznym Supabase; w pełnym przebiegu aplikacja i testy korzystały z lokalnego backendu.

```powershell
$env:ANDROID_SERIAL = 'ZT322JVSDD'
.\gradlew.bat :app:frontendCoverageReport '-Pandroid.testInstrumentationRunnerArguments.package=com.example.zpi_android.ui'
```

Raporty: `app/build/reports/frontendCoverage/combined/html/index.html`, `app/build/reports/frontendCoverage/combined/coverage.xml` i `app/build/reports/androidTests/connected/debug/index.html`. Do odbioru użyto zwykłego `:app:verifyFrontendCoverage` bez filtra. Polecenie i wymagane ustawienia lokalnego backendu opisuje [instrukcja uruchomienia](README.md).
