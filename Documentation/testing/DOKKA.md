# Dokumentacja kodu Androida — Dokka

Projekt ma skonfigurowaną Dokka 2.2.0 w `app/build.gradle.kts`. Dokumentację HTML wygenerowano 13 grudnia 2026 poleceniem:

```powershell
.\gradlew.bat :app:dokkaGenerateHtml --console=plain
```

Wynik otwiera się lokalnie w `app/build/dokka/html/index.html`. Zadanie zakończyło się powodzeniem bez ostrzeżeń o odnośnikach KDoc. HTML w katalogu `build` jest artefaktem generowanym; po zmianach kodu lub KDoc należy uruchomić zadanie ponownie.

Punkty wejścia do dokumentacji kodu:

| Obszar | Główne API |
| --- | --- |
| Czujniki i próbki | `IBleSensorManager`, `ImuData` |
| Analiza danych | `IModuleService`, `DeadLiftSession` |
| Trening i zapis | `TrainingViewModel`, `IExerciseRepository`, `IExerciseTemplateRepository` |

Dokka opisuje API i komentarze KDoc. Wyniki testów i poziom pokrycia są osobnymi raportami: [pełny pomiar](TESTY_COMPOSE.md) i [E2E](MAESTRO.md). Dla opisów scenariuszy użytkownika oraz wymagań odsyła się do [planu testów](PLAN_TESTOW_APLIKACJI.md).
