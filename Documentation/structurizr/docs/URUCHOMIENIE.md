# Uruchomienie lokalne i współpraca zespołu

## A. Po rozpakowaniu na macOS

1. Uruchom Docker Desktop.
2. Wejdź do właściwego katalogu, np. `cd ~/GIMU/ZPI-Android/docs/structurizr`.
3. Sprawdź `ls` – w tym katalogu powinien znajdować się plik `workspace.dsl` i `compose.yaml`.
4. Uruchom `docker compose up` (lub `./start.sh`).
5. Otwórz `http://localhost:8080` w przeglądarce.
6. Wybierz `Diagrams`. Obejrzyj C1, C2, C3, D1, D2 oraz R0–R10.
7. Gdy edytujesz `workspace.dsl` w Android Studio, zapisz plik i odśwież przeglądarkę.
8. Zatrzymaj serwer przez `Ctrl+C`.

## B. Sprawdzanie poprawności

Z folderu `docs/structurizr`:

```bash
./validate.sh
```

lub bezpośrednio:

```bash
docker run --rm -v "$PWD:/usr/local/structurizr" \
  structurizr/structurizr validate -workspace /usr/local/structurizr/workspace.dsl
```

Jeśli obraz Dockera nie został pobrany, Docker pobierze go przy pierwszym uruchomieniu. Komenda `validate` służy do walidacji struktury modelu, nie do potwierdzenia prawdziwości opisu i osiągnięcia parametrów testowych.

## C. Wiele komputerów / repozytorium

Każdy student klonuje repozytorium. Po `git pull` otrzymuje aktualny model i może uruchomić własny podgląd lokalny. Do wspólnego oglądania bez instalacji można wykorzystać publikację statyczną – wymaga to jednak etapu eksportu i hostowania wyników. Nie udostępniaj `localhost:8080` jako linku do innego komputera: jest to adres prywatny bieżącego urządzenia.

## D. Gdy port 8080 jest zajęty

Zmień hostową część mapowania w `compose.yaml` z `127.0.0.1:8080:8080` na np. `127.0.0.1:8081:8080`, potem uruchom `docker compose up` i otwórz `http://localhost:8081`.

## E. Co zapisać do Git

Wersjonuj plik `workspace.dsl`, `requirements_catalog.csv`, dokumentację oraz konfigurację Docker. Jeżeli wyłączysz `autoLayout` i użyjesz ręcznego edytora, zapisz także powstały `workspace.json`, ponieważ przechowuje wizualny układ. Przy zespołowej edycji wybierzcie jedną osobę do zatwierdzania konfliktujących zmian tego pliku.

## F. Typowe problemy

- `Cannot connect to the Docker daemon`: uruchom Docker Desktop i sprawdź `docker info`.
- `workspace.dsl` nie aktualizuje się: sprawdź zamontowany katalog i odśwież stronę.
- Pusty domyślny diagram: najczęściej wskazano niewłaściwy folder z plikiem `workspace.dsl`.
- `Operation not permitted` podczas kopiowania z `Downloads`: użyj Findera (przeciągnij katalog) albo nadaj Terminalowi dostęp do `Downloads` w ustawieniach macOS; ewentualnie przenieś plik z `Downloads` przez Finder do katalogu projektu.
- Przy zmianach układu: nie zostawiaj `autoLayout` w widokach, które mają zachowywać ręczne położenia.
