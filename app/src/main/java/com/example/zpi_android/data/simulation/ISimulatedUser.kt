package com.example.zpi_android.data.simulation

/**
 * Symulowany ćwiczący: reaguje na polecenia aplikacji tak, jak zrobiłby to człowiek.
 *
 * Bez tego symulator „ćwiczy” według własnego zegara i nie posłuchałby np. polecenia „stój nieruchomo”
 * przed serią, więc kalibracji nie dałoby się przejść na emulatorze. Prawdziwych modułów to nie dotyczy.
 */
interface ISimulatedUser {
    /**
     * „Stój nieruchomo” przez [durationMs]: symulowane moduły z [deviceIds] nadają bezruch, a potem ich ruch
     * zaczyna się od początku przebiegu (krótki bezruch, potem powtórzenia). Inne identyfikatory są pomijane.
     */
    fun holdStill(deviceIds: Set<String>, durationMs: Long)
}
