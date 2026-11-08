# Instrukcja: nagrywanie surowych próbek z modułu GIMU

Cel: zebrać prawdziwe dane z modułu, na których sprawdzimy i dostroimy motion tracker
(prędkość, bezruch/ZUPT, pauzy, powtórzenia). Nagrania trafią potem do testów jako dane wzorcowe.

---

## 1. Przygotowanie (raz)

| Co | Jak |
|---|---|
| Firmware | Wersja z pakietem **18 B** (`main.c` z commita `23db359` = `main_doxygen.c`). **Nie** aktualny `main.c` z `master` (niedokończone paczkowanie). Płytka w Arduino IDE: pakiet **Seeed nRF52 mbed-enabled Boards** → **Seeed XIAO BLE (nRF52840)**. |
| Aplikacja | Build **debug** z Android Studio (panel nagrywania jest tylko w debug). Telefon z Androidem 15+. |
| Uchwyt | Moduł zamocowany **sztywno**, tak jak w docelowym montażu (sztanga / kij / gryf). Nie trzymamy go luźno w dłoni – wtedy rejestrujemy drżenie ręki, nie ruch sztangi. |
| Notatka o montażu | Zapisz raz: na czym moduł jest zamocowany, **która oś / strona modułu patrzy w górę**, czy złącze USB jest w lewo / w prawo. Zrób telefonem zdjęcie montażu. |
| Miarka | Do zmierzenia wysokości ruchu (np. „sztanga z podłogi do wysokości bioder = 62 cm”). |

**Bez uchwytu można już teraz nagrać tylko test `bezruch`** (moduł leży na stole) – reszta ma sens dopiero z montażem.

---

## 2. Przed każdym nagraniem

1. Zakładka **Czujniki** → połącz moduł („czujnik”).
2. Poczekaj, aż diagnostyka modułu pokaże **ok. 60+ Hz** (zwykle 90–98). Na starcie moduł nadaje 10 Hz – aplikacja sama przestawia go na 100 Hz w ciągu kilku sekund. **Nagranie przy 10 Hz jest bezużyteczne.**
3. Przewiń na dół do panelu **„Nagrywanie surowych próbek”**.
4. Wybierz **etykietę** testu (chipy nad przyciskiem).

## 3. Obsługa panelu w trakcie

- **„● Nagrywaj …”** – start. Od tej chwili zapisuje się wszystko, co przysyła moduł.
- **„Następny odcinek”** – naciskaj w chwili **zmiany zachowania** (np. koniec bezruchu → start powtórzeń). Numer odcinka trafia do każdej próbki (kolumna `marker`), dzięki temu wiemy, co się działo w którym fragmencie.
  Wygodnie: druga osoba trzyma telefon i naciska, Ty wykonujesz ruch. Sam(a) – naciśnij tuż przed zmianą, a w notatce zapisz „marker spóźniony ~1 s”.
- **„Zatrzymaj i udostępnij”** – koniec + od razu okno udostępniania pliku.
- Nagrywanie trwa także po wyjściu z ekranu Czujniki (np. do treningu).

---

## 4. Testy – co i po co

Każdy test **zaczyna się i kończy 3 s bezruchu** w pozycji startowej – tracker kalibruje się na bezruchu, a na końcu sprawdzamy, czy prędkość wróciła do zera.

### T1 `bezruch` – szum czujnika (można już teraz, bez uchwytu)
- Moduł leży nieruchomo na stole (nie dotykaj stołu), **60 s**.
- Odcinki: tylko `0`.
- Po co: rzeczywisty szum i przesunięcie zera akcelerometru i żyroskopu → progi wykrywania bezruchu i ZUPT.
- Opcjonalnie powtórz z modułem obróconym na inny bok (osobny plik, w notatce: „bokiem”).

### T2 `powolne` – kontrolowane, wolne powtórzenia
- 3 s bezruchu → **5 powtórzeń**, każde ok. **3 s** (≈1,5 s w górę, 1,5 s w dół), bez zatrzymywania na górze i dole → 3 s bezruchu.
- Odcinki: `0` bezruch → `1` powtórzenia → `2` bezruch.
- Zmierz i zapisz **wysokość ruchu** (dół → góra) w cm.
- Po co: podstawowa weryfikacja prędkości (znak, rząd wielkości, powrót do zera).

### T3 `szybkie` – dynamiczne powtórzenia
- 3 s bezruchu → **5 szybkich powtórzeń** w sposób ciągły (touch-and-go, bez pauz) → 3 s bezruchu.
- Odcinki: `0` → `1` → `2`. Zapisz wysokość ruchu.
- Po co: najtrudniejszy przypadek dla trackera (brak bezruchu między powtórzeniami = brak ZUPT), sprawdzenie nasycenia ±4 g.

### T4 `z-pauzami` – pauzy na dole i na górze
- 3 s bezruchu → **5 powtórzeń**, w każdym zatrzymanie **ok. 1 s na górze i ok. 1 s na dole** → 3 s bezruchu.
- Odcinki: `0` → `1` → `2`.
- Po co: wykrywanie pauz i ZUPT w trakcie serii (reset prędkości w każdej pauzie).

### T5 `rozlaczenie` – utrata połączenia w trakcie ruchu
- 3 s bezruchu → powtórzenia → w trakcie **wyłącz zasilanie modułu** (odłącz baterię / kabel) → po ok. 5 s włącz → w aplikacji połącz ponownie → kilka powtórzeń → 3 s bezruchu.
- Odcinki: `0` bezruch → `1` powtórzenia → `2` po ponownym połączeniu.
- Po co: zachowanie trackera po przerwie (ponowna kalibracja, restart zegara modułu).

### T6 `inne` – opcjonalnie, „brzydkie” przypadki
- Odłożenie sztangi z uderzeniem o podłogę, poprawienie chwytu, przejście kilku kroków ze sztangą.
- Po co: fałszywe powtórzenia / pauzy, nasycenie przy uderzeniu.

---

## 5. Notatka do każdego pliku

Do każdego nagrania dopisz (np. w wiadomości albo w pliku `opis.txt` obok CSV):

```
plik: gimu_powolne_20261110_181203.csv
montaż: kij od szczotki, moduł na środku, złącze USB w lewo, strona z czujnikiem do góry
wysokość ruchu: 62 cm
odcinki: 0 = bezruch, 1 = 5 powtórzeń, 2 = bezruch
uwagi: marker 1 naciśnięty ~1 s za późno; 3. powtórzenie krótsze
```

---

## 6. Zgranie plików z telefonu na Maca

### Sposób A – udostępnianie (najprostszy)
Po **„Zatrzymaj i udostępnij”** otwiera się systemowe okno – wybierz np.:
- **Gmail** → wyślij do siebie → pobierz załącznik na Macu,
- **Dysk Google** → zapisz do folderu → pobierz na Macu.

Ostatnie nagranie można udostępnić ponownie przyciskiem **„Udostępnij”** w panelu.

### Sposób B – kabel + adb (wszystkie nagrania naraz)
Telefon podłączony do Maca z włączonym debugowaniem USB:

```bash
# jeśli brak polecenia adb:
export PATH="$PATH:$HOME/Library/Android/sdk/platform-tools"

# lista nagrań
adb shell run-as com.example.zpi_android ls cache/recordings

# pobranie wszystkich do folderu ~/gimu_nagrania
mkdir -p ~/gimu_nagrania && cd ~/gimu_nagrania
for f in $(adb shell run-as com.example.zpi_android ls cache/recordings | tr -d '\r'); do
  adb exec-out run-as com.example.zpi_android cat "cache/recordings/$f" > "$f"
done
ls -la
```

Alternatywa w Android Studio: *View → Tool Windows → Device Explorer* → `/data/data/com.example.zpi_android/cache/recordings/` → prawy klik → *Save As*.

**Ważne:** pliki leżą w katalogu *cache* aplikacji – Android może go wyczyścić przy braku miejsca, a odinstalowanie aplikacji usuwa je na pewno. Zgrywaj nagrania od razu po sesji.

---

## 7. Format pliku (dla ciekawych)

```
# GIMU raw samples v1
# label=powolne
# recorded_at=2026-11-10T18:12:03+01:00
device_id,controller_timestamp_us,reception_timestamp_us,refresh_hz,accel_range_raw,gyro_range_raw,accel_x,accel_y,accel_z,gyro_x,gyro_y,gyro_z,marker
```

- Wartości surowe (LSB), jak w pakiecie BLE. Firmware: `accel_range_raw = 1` (±4 g → 8192 LSB/g), `gyro_range_raw = 1` (±1000 °/s → 32,768 LSB/(°/s)).
- `controller_timestamp_us` – zegar modułu (`micros()`, 32 bit, przekręca się co ~71,6 min); `reception_timestamp_us` – zegar telefonu.
- Wczytanie w Pythonie: `pandas.read_csv(plik, comment="#")`; w aplikacji / testach: `RawSamplesCsv.read(...)`.

---

## 8. Gdy coś nie działa

| Objaw | Co zrobić |
|---|---|
| Modułu nie widać w skanowaniu (ani w nRF Connect) | Wgraj firmware ponownie (pkt 1). Serial Monitor 115200 po resecie: `BLE: blad` → zły pakiet płytki (bez *mbed*); `BMI270: blad` → połączenia I²C. |
| Moduł widać w nRF Connect, nie w aplikacji | Rozłącz się w nRF Connect (moduł obsługuje jedno połączenie), sprawdź uprawnienie „Urządzenia w pobliżu”. |
| Diagnostyka pokazuje ~10 Hz | Poczekaj kilka sekund; jeśli zostaje – rozłącz i połącz ponownie. |
| Panelu nagrywania nie ma | To build release albo `ENABLE_SIMULATED_GIMU=false` w `local.properties`. |
| „Brak próbek – połącz moduł” w trakcie nagrywania | Moduł się rozłączył – połącz ponownie; nagrywanie trwa dalej. |
