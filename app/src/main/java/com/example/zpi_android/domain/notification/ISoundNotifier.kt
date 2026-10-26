package com.example.zpi_android.domain.notification

/** Powiadomienia dźwiękowe w trakcie treningu – interfejs, żeby ViewModel nie zależał od API audio Androida. */
interface ISoundNotifier {
    /** Sygnał o przekroczeniu progowego czasu pauzy. */
    fun playPauseAlert()
}
