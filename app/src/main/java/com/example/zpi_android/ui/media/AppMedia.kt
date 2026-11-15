package com.example.zpi_android.ui.media

import androidx.annotation.RawRes
import com.example.zpi_android.R

/**
 * Jedno miejsce z mediami aplikacji: który plik do czego służy.
 *
 * Android trzyma media w zasobach według typu, więc „folder na media” to konwencja nazw:
 * - dźwięki: `res/raw/sfx_<zdarzenie>.wav|ogg`,
 * - obrazy (np. instrukcja założenia modułu): `res/drawable-nodpi/guide_<temat>_<n>.webp`.
 *
 * Podmiana pliku na inny o tej samej nazwie nie wymaga zmian w kodzie. Oryginały w pełnej jakości
 * i informacje o licencjach są w `Documentation/media/`.
 */
object AppMedia {

    /** Krótkie sygnały dźwiękowe treningu. */
    object Sounds {
        /** Piknięcie na każdą z ostatnich sekund odliczania przed serią. */
        @RawRes val COUNTDOWN_TICK: Int = R.raw.sfx_countdown_tick

        /** Początek kalibracji – „stój nieruchomo”. */
        @RawRes val CALIBRATION_START: Int = R.raw.sfx_calibration_start

        /** Koniec kalibracji – można zaczynać ruch. */
        @RawRes val CALIBRATION_DONE: Int = R.raw.sfx_calibration_done

        /** Przekroczenie progowego czasu pauzy. */
        @RawRes val PAUSE_ALERT: Int = R.raw.sfx_pause_alert
    }
}
