# Założenia projektowe i decyzje do zamknięcia

## Decyzje już przyjęte

| Obszar | Przyjęte rozwiązanie | Uzasadnienie projektowe |
|---|---|---|
| Moduły | Seeed XIAO BLE (nRF52840) z czujnikiem BMI270 | Niewielki moduł z BLE i wejściem I²C do IMU. |
| Firmware | Arduino i C++ | Kontrola sprzętu, komunikacji BLE i harmonogramu pomiarów. |
| Aplikacja | Android 15+, Kotlin i Jetpack Compose | Wspólna docelowa platforma, deklaratywne UI. |
| Architektura UI | MVVM + wydzielone repozytoria / przypadki użycia | Separacja UI, logiki i źródeł danych. |
| Baza lokalna | Room / SQLite | Odczyt historii i analiza bez internetu. |
| Backend zewnętrzny | Supabase (Auth i PostgreSQL; Storage planowany) | Konta i zdalne dane bez własnego serwera backendowego. |
| Mechanizm synchronizacji | PowerSync | Model offline-first dla części relacyjnej danych. |

## Otwarte kwestie wymagające zatwierdzenia

1. **Model przechowywania danych IMU.** Binarne pliki czy rekordy relacyjne; format serializacji, kompresja, lokalny cache, retencja i ewentualna kopia w Supabase Storage.
2. **Integracja PowerSync z Room.** Sprawdzenie zgodności wersji oraz tego, czy jedna baza SQLite jest bezpiecznie współdzielona przez obie warstwy; API integracyjne należy potwierdzić przy implementacji.
3. **Write path PowerSync/Supabase.** Ustalenie upload hook / autoryzowanej ścieżki zmian i uprawnień RLS; sama usługa PowerSync nie zastępuje dowolnego API zapisu.
4. **Mechanizm synchronizacji czasowej modułów.** Identyfikacja wspólnej podstawy czasu; kalibracja offsetu, dryft i próbkowanie dla NF03.
5. **Protokół transmisji.** Format pakietu BLE, timestamp, numeracja próbek, liczba bajtów, MTU, buffering i postępowanie po utracie połączenia.
6. **Algorytm analizy.** Filtracja, wzorce detekcji powtórzeń/pauz, parametry dynamiki i definicja symetrii – uzależnione od ćwiczeń i pozycji modułów.
7. **Zasady raportowania.** Format obiektu raportu, wersja algorytmu i sposób prezentacji porównań serii.
8. **Testy odbiorcze.** Metoda liczenia próbek utraconych, warunki odległości BLE, pomiar 50 ms między modułami i opóźnienia 200 ms (wspólne zegary), liczba i długość serii.
9. **Obudowa i mocowanie.** Dobór finalnego sposobu montażu na ciele/sprzęcie, bezpieczeństwo użytkowania.
10. **Uprawnienia dostępu trenera.** Obecne wymagania nie przewidują dedykowanego współdzielenia konta lub raportów z fizjoterapeutą. Jeśli pojawi się ta funkcja, dopisać wymaganie, role i przepływ danych.

## Granice diagramów

Widoki opisują stan docelowy, **nie** stan zrealizowany. Komponenty stanowią propozycję podziału odpowiedzialności. Diagramy nie wymuszają struktury pakietów Kotlin ani oddzielnych procesów systemowych. Nie jest to kompletny UML klas, projekt fizyczny bazy, oficjalna notacja SysML ani dowód bezpieczeństwa.
