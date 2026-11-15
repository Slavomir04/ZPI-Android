-- DATA: usunięcie starych surowych próbek IMU (tylko dane, bez zmian w schemacie).
--
-- Od tej wersji aplikacja zapisuje w DATA.imu_samples punkty wykresów serii (obiekt JSON ExerciseCharts),
-- a nie surowe próbki. Starsze wiersze mają tam jeszcze tablicę próbek – ten skrypt ją usuwa.
-- Wykresy starszych ćwiczeń nie znikają: rysują się ze śladów zapisanych w EXERCISE.result.
--
-- NIEODWRACALNE. Uruchomić dopiero, gdy wszyscy w zespole mają nową wersję aplikacji
-- (starsza wersja dopisałaby nowe surowe próbki).

-- Ile wierszy i ile miejsca dotyczy (sprawdzenie przed):
SELECT COUNT(*) AS wiersze, pg_size_pretty(SUM(pg_column_size(imu_samples))) AS rozmiar
FROM app."DATA"
WHERE json_typeof(imu_samples) = 'array';

-- Usunięcie (pusty obiekt = brak wykresów w DATA):
UPDATE app."DATA" SET imu_samples = '{}'::json
WHERE json_typeof(imu_samples) = 'array';
