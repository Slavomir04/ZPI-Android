package com.example.zpi_android.domain.exercise

import kotlinx.serialization.Serializable

/**
 * Przypisanie modułów GIMU do stron ciała w ćwiczeniu z pomiarem symetrii.
 *
 * Ustalane na ekranie przygotowania (przed ćwiczeniem) i zapisywane razem z wynikami,
 * żeby po latach było wiadomo, który strumień próbek był lewy, a który prawy.
 */
@Serializable
data class SideAssignment(
    /** Identyfikator modułu na lewej stronie. */
    val leftDeviceId: String,
    /** Identyfikator modułu na prawej stronie. */
    val rightDeviceId: String,
    /** Sposób wskazania prawego modułu. */
    val method: Method,
) {
    init {
        require(leftDeviceId != rightDeviceId) { "Lewy i prawy moduł muszą być różne" }
    }

    /** Sposób wskazania prawego modułu. */
    @Serializable
    enum class Method {
        /** Użytkownik nacisnął przycisk na prawym module (wymaga obsługi przycisku w firmware). */
        DEVICE_BUTTON,
        /** Naciśnięcie przycisku zasymulowane w trybie testowym. */
        SIMULATED_BUTTON,
        /** Użytkownik wskazał prawy moduł ręcznie w aplikacji. */
        MANUAL,
        /** Użytkownik potrząsnął prawym modułem (rozpoznane z danych IMU – działa bez przycisku w firmware). */
        SHAKE,
    }

    /** Strona ciała modułu; `null`, gdy moduł nie należy do przypisania. */
    fun sideOf(deviceId: String): BodySide? = when (deviceId) {
        leftDeviceId -> BodySide.LEFT
        rightDeviceId -> BodySide.RIGHT
        else -> null
    }

    /** Zamienia strony; ręczna zamiana zmienia sposób wskazania na [Method.MANUAL]. */
    fun swapped(): SideAssignment = copy(leftDeviceId = rightDeviceId, rightDeviceId = leftDeviceId, method = Method.MANUAL)
}

/** Strona ciała. */
@Serializable
enum class BodySide { LEFT, RIGHT }
