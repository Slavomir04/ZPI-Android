# Media aplikacji

Media używane w aplikacji leżą w zasobach Androida, a ich spis i przeznaczenie jest w jednym pliku:
`app/src/main/java/com/example/zpi_android/ui/media/AppMedia.kt`.

Ten folder (`Documentation/media/`) jest na **oryginały** (pełna jakość, do dokumentacji i na ZPI Day) oraz na
informacje o licencjach. Do aplikacji trafiają wersje skompresowane.

## Gdzie co leży

| Rodzaj | W aplikacji | Nazwa | Format |
|---|---|---|---|
| Dźwięki | `app/src/main/res/raw/` | `sfx_<zdarzenie>` | `.wav` albo `.ogg`, mono, krótkie (do ~0,5 s) |
| Obrazy instrukcji | `app/src/main/res/drawable-nodpi/` | `guide_<temat>_<n>` | `.webp`, ok. 1080 px szerokości, do ~200 kB |
| Oryginały | `Documentation/media/<rodzaj>/` | dowolna | dowolny |

Android wymaga nazw z małych liter, cyfr i `_` (bez spacji, myślników i polskich znaków).

## Podmiana dźwięku

Wrzuć nowy plik o **tej samej nazwie** do `app/src/main/res/raw/` i usuń stary. Jeśli zmieniasz format
(np. `.wav` → `.ogg`), stary plik musi zniknąć, bo dwa pliki o tej samej nazwie i innym rozszerzeniu to błąd builda.
Kod się nie zmienia.

## Dźwięki

| Plik | Kiedy gra | Źródło | Licencja |
|---|---|---|---|
| `sfx_countdown_tick` | ostatnie 3 s odliczania przed serią | wygenerowany (ton 1000 Hz) | własny |
| `sfx_calibration_start` | początek kalibracji („stój nieruchomo”) | wygenerowany (660 → 880 Hz) | własny |
| `sfx_calibration_done` | koniec kalibracji, start serii | wygenerowany (2 × 1320 Hz + 1760 Hz) | własny |
| `sfx_pause_alert` | przekroczenie progu pauzy | wygenerowany (3 × 880 Hz) | własny |

Po podmianie dopisz źródło i licencję. Polecane źródła prostych sygnałów:
- Pixabay Sound Effects – licencja Pixabay, bez wymogu podawania autora;
- freesound.org – tylko pliki z licencją CC0 (inne wymagają podania autora);
- Mixkit – darmowa licencja Mixkit.

## Obrazy

| Plik | Gdzie | Źródło |
|---|---|---|
| (do dodania) `guide_single_module_1` … | instrukcja założenia pojedynczego modułu | zdjęcia zespołu |
