package com.example.zpi_android.domain.notification

/** Powiadomienia dźwiękowe w trakcie treningu – interfejs, żeby ViewModel nie zależał od API audio Androida. */
interface ISoundNotifier {
    /** Sygnał o przekroczeniu progowego czasu pauzy. */
    fun playPauseAlert()

    /** Piknięcie odliczania przed serią (ostatnie sekundy). */
    fun playCountdownTick()

    /** Początek kalibracji: użytkownik ma stać nieruchomo. */
    fun playCalibrationStart()

    /** Koniec kalibracji: można zaczynać ruch. */
    fun playCalibrationDone()
}
