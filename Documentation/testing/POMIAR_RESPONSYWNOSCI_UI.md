# Responsywność UI podczas odbioru danych z jednego czujnika

13 grudnia 2026 wykonano pomiar na moto g84 5G (Android 15/API 35) z jednym fizycznym modułem `GIMU Device`. Aplikacja używała lokalnego backendu testowego i zwykłego źródła BLE. Przed rozpoczęciem serii ekran urządzeń pokazywał status `Aktywny · … próbek/s`. Przepływ Maestro `11-ui-latency-ten-sets.yaml` zakończył 10 krótkich serii i potwierdził zapis każdej z nich.

Do pomiaru zbudowano wariant debug z flagą `-PuiLatencyE2e=true`. Znacznik początku to wywołanie akcji `startSet()` lub `finishSet()` przez UI. Znacznik końca rejestrowano w `OnDrawListener` pierwszej klatki po skomponowaniu odpowiednio stanu przygotowania serii lub stanu kończenia serii. Oba znaczniki używają `SystemClock.elapsedRealtimeNanos()` w tym samym procesie. Wynik obejmuje reakcję aplikacji do rozpoczęcia rysowania nowego stanu; nie jest pomiarem czasu do zapisu serii, gotowości raportu ani fizycznego wyświetlenia pikseli.

| Akcja | Liczba prób | Mediana | Maksimum | Minimum |
| --- | ---: | ---: | ---: | ---: |
| Rozpocznij serię → pierwsze rysowanie przygotowania | 10 | 27,5 ms | 139,3 ms | 21,3 ms |
| Zakończ serię → pierwsze rysowanie kończenia | 10 | 23,4 ms | 32,2 ms | 17,4 ms |

Wszystkie pojedyncze obserwacje zapisano w [pliku CSV](results/ui_latency_one_sensor_2026-12-13.csv). Log źródłowy lokalnego przebiegu jest w ignorowanym katalogu `build/ui-latency-live.txt`. Pierwszy start trwał 139,3 ms; pozostałe starty mieściły się między 21,3 a 32,2 ms. Wynik dotyczy aktywnego strumienia z **jednego** modułu. NF06 wymaga interakcji poniżej 1 s przy jednoczesnym odbiorze i zapisie z **dwóch** modułów, więc ten pomiar nie rozstrzyga spełnienia całego NF06. Test dwóch modułów wyłączono z bieżącego zakresu. Próbki pochodzą z krótkich serii bez kontrolowanego ruchu czujnika; nie służą ocenie poprawności analizy ruchu.

Przebieg nie używa czasu wykonania komend Maestro jako miary opóźnienia. Maestro wywołuje akcje i sprawdza widoczne stany; wartości milisekundowe pochodzą wyłącznie ze znaczników w aplikacji. Flaga pomiarowa jest domyślnie wyłączona, a w wariancie release zawsze ma wartość `false`.
