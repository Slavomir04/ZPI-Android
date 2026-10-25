# GIMU – model architektury i diagramy wymagań (Structurizr)

**Status:** model projektowy, przygotowany na podstawie fiszki GIMU i specyfikacji 31 wymagań funkcjonalnych oraz 16 niefunkcjonalnych. Nie jest raportem zakończonej implementacji ani potwierdzeniem spełnienia wymagań. Data: 24.10.2026.

## Szybki start (macOS / Android Studio)

1. Zainstaluj i uruchom **Docker Desktop**. Upewnij się, że `docker info` działa.
2. Skopiuj cały ten katalog `structurizr/` do `docs/structurizr/` w katalogu głównym repozytorium projektu Android Studio. Nie kopiuj samego `workspace.dsl`.
3. Otwórz terminal Android Studio w katalogu `docs/structurizr/` i wykonaj:

```bash
docker compose up
```

4. Otwórz w przeglądarce **http://localhost:8080** i wybierz *Diagrams*.
5. Zakończ pracę: `Ctrl+C` w terminalu. Do walidacji pliku DSL wykorzystaj skrypt `./validate.sh`.

**Alternatywa bez Compose** – uruchom z folderu `docs/structurizr`:

```bash
docker run --rm -it -p 127.0.0.1:8080:8080 \
  -v "$PWD:/usr/local/structurizr" \
  structurizr/structurizr local
```

**Sprawdzanie poprawności DSL** (bez uruchamiania UI):

```bash
docker run --rm -v "$PWD:/usr/local/structurizr" \
  structurizr/structurizr validate -workspace /usr/local/structurizr/workspace.dsl
```

Z katalogu Android Studio można również odpalić `./start.sh` albo `./validate.sh` (po `chmod +x` jeśli Git nie zachował trybu wykonywalnego).

## Struktura katalogu

```text
repo-android/
  app/ ...
  docs/
    structurizr/
      workspace.dsl             # jedyne źródło modelu i widoków
      compose.yaml              # uruchomienie przez Docker Compose
      start.sh                  # uruchomienie z terminala
      validate.sh               # walidacja przez oficjalny parser
      requirements_catalog.csv  # 47 wymagań + identyfikatory, testy, przypisanie do komponentów
      docs/
        OPIS_DIAGRAMOW.md        # opisy do raportu (C4 i wymagania)
        DECYZJE_I_OTWARTE_KWESTIE.md
        URUCHOMIENIE.md
      README.md
```

## Diagramy

- **C1** – kontekst systemu: użytkownicy, GIMU, Supabase i PowerSync.
- **C2** – kontenery: Android, firmware, lokalne SQLite i pliki, systemy zewnętrzne.
- **C3A, C3B, C3C** – komponenty Androida: pomiar, analiza, przechowywanie i synchronizacja.
- **C3D** – komponenty firmware: stany urządzenia, odczyt IMU, pakiety i BLE.
- **D1, D2** – scenariusze dynamiczne serii i synchronizacji.
- **R0** – mapa wymagań.
- **R1–R5** – pełne 31 wymagań funkcjonalnych (F01–F31).
- **R6–R10** – pełne 16 wymagań niefunkcjonalnych (NF01–NF16).

**Uwaga metodologiczna:** Structurizr ma natywne widoki C4, ale nie ma dedykowanego typu widoku SysML `requirementDiagram`. Tutaj wymagania opisano jako **custom elements / custom views** z identyfikatorami. To formalny diagram klasyfikacji wymagań w Structurizr, **nie** diagram wymagań SysML. Pełne opisy wymagań są w właściwości `description` każdego elementu i w pliku CSV. Powiązanie wymaganie → element architektury jest w CSV.

## Współpraca i kontrola wersji

Commitujcie `workspace.dsl`, pliki dokumentacji i CSV do repozytorium GitHub. Każdy zespół uruchamia **swoją** instancję na swoim komputerze pod `localhost:8080`. `localhost` nie jest wspólnym serwerem. Jeśli ktoś zmieni DSL i wyśle commit, inni wykonują `git pull` i odświeżają przeglądarkę.

Możecie w edytorze ręcznie rozsuwać kształty. Narzędzie lokalne może zapisywać pozycje do `workspace.json`. Jeśli współdzielicie ręczny układ, commitujcie również `workspace.json` i unikajcie równoczesnych edycji layoutu przez kilka osób. Przy `autoLayout` pozycje będą wyliczane automatycznie; aby utrwalić manualne położenia, usuńcie `autoLayout` z wybranego widoku przed edycją.

**Jeśli potrzebujecie oglądania diagramów bez Docker Desktop:** generujcie statyczną witrynę Structurizr lub publikujcie PNG/SVG w dokumentacji repozytorium/GitHub Pages. Wtedy po zmianie DSL trzeba ponownie wygenerować i opublikować pliki. Natomiast zwykłe otwarcie `workspace.dsl` w Android Studio daje kod, nie widok graficzny.

## Źródła dokumentacji Structurizr

- https://docs.structurizr.com/local/quickstart
- https://docs.structurizr.com/dsl/cookbook/custom-view/
- https://docs.structurizr.com/dsl/language
- https://docs.structurizr.com/validate
- https://docs.structurizr.com/getting-started/local-server
