# Frontend na interfejsie Sławka (16.11.2026)

Co frontend bierze z silnika faz i co z tego robi. Dotyczy wersji 1 (same zadania frontendu).

## Co bierzemy z interfejsu `IPhaseDetectorModule`

- `update(próbki)` → `getState().phase`: REST / OUTBOUND / RETURN. Próbki podajemy pojedynczo i po każdej sprawdzamy
  fazę – przy paczce byłaby widoczna tylko ostatnia.
- `calibrate()`: wołane na koniec 5 s bezruchu przed serią (ekran przygotowania serii).
- Nic poza interfejsem – implementacja to `BMI270HmmPhaseDetector` (model z assets), podpięta w `di/PhaseEngineBinding.kt`.

## Co z tego liczymy (`PhaseSegmenter`, `PhaseMovementModule`)

- **Powtórzenie** = pełny cykl ruchu: np. pauza (góra) → w dół → pauza (dół) → w górę → pauza (góra).
  Kierunek startu nie ma znaczenia (przysiad zaczyna w górze, martwy ciąg na dole). Krótsze niż 0,4 s – pomijane.
- **Pauza** = bezruch na dole (REST po RETURN) ≥ 1 s. Wyprost w górze i bezruch przed pierwszym ruchem się nie liczą.
- **Prędkość** = tracker z przyspieszenia; ZUPT przy wejściu w REST (`IMotionModule.zeroVelocityUpdate()`), a po serii
  zerowanie na początku i końcu każdego odcinka REST.
- Czas zmiany fazy = czas modułu próbki, po której silnik ją zgłosił (zgodny z czasami prędkości i wykresów).
- Silnik analizuje jeden moduł: pomiarowy, a przy symetrii lewy.
- Gdy silnik nie wystartuje albo kalibracja się nie uda: czerwony napis „Silnik faz niedostępny”, licznik stoi.

## Ustawienia zaawansowane

Usunięte z edytora i ekran „Testuj ustawienia” usunięty. Pole `advanced` w JSON-ie szablonu zostaje i stroi tracker prędkości.
