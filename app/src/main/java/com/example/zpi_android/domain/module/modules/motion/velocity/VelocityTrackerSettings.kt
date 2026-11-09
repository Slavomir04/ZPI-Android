package com.example.zpi_android.domain.module.modules.motion.velocity

import kotlinx.serialization.Serializable

/**
 * Parametry [VelocityMotionModule] – w jednym miejscu, z wartościami domyślnymi.
 *
 * To podstawa pod „ustawienia zaawansowane” w szablonie (etap 5): suwaki zmieniają te liczby,
 * a dostrojenie po nagraniach z prawdziwego modułu to zmiana wartości domyślnych, nie logiki.
 *
 * Wartości domyślne są dobrane na symulatorze (patrz testy `VelocityMotionModuleTest`) –
 * **do weryfikacji na nagraniach z modułu zamocowanego na sztandze**.
 */
@Serializable
data class VelocityTrackerSettings(
    /**
     * Bezruch: maksymalne odchylenie długości wektora przyspieszenia od grawitacji (m/s²).
     * Niezależne od orientacji modułu. Większa wartość = łatwiej uznać chwilę za pauzę (także drżenie rąk).
     */
    val stillAccelerationToleranceMs2: Double = 0.35,
    /** Bezruch: maksymalna prędkość kątowa po odjęciu dryfu żyroskopu (°/s). */
    val stillAngularVelocityToleranceDps: Double = 4.0,
    /** Ile musi trwać bezruch, żeby wyzerować prędkość (ZUPT) – gdy prędkość już jest bliska zera (s). */
    val stillDurationSeconds: Double = 0.2,
    /**
     * ZUPT po krótkim bezruchu tylko, gdy szacowana prędkość jest mniejsza niż ta wartość (m/s).
     * Chroni przed wyzerowaniem prędkości w środku powtórzenia, gdy sztanga chwilę jedzie ze stałą prędkością
     * (przyspieszenie ≈ 0 wygląda wtedy jak bezruch).
     */
    val zeroVelocityGateMs: Double = 0.3,
    /** Bezruch dłuższy niż ten czas zeruje prędkość zawsze, nawet przy dużej szacowanej prędkości (s). */
    val longStillDurationSeconds: Double = 0.8,
    /** Czas nieruchomego trzymania na starcie potrzebny do kalibracji (kierunek grawitacji, dryf żyroskopu) (s). */
    val calibrationDurationSeconds: Double = 0.5,
    /** Przyspieszenia liniowe poniżej tej wartości traktujemy jako szum i nie całkujemy (m/s²). */
    val accelerationDeadbandMs2: Double = 0.05,
    /**
     * Gdy szacowana niepewność prędkości przekroczy tę wartość, status zmienia się na UNRELIABLE (m/s).
     * Niepewność rośnie w trakcie ruchu bez przerwy i zeruje się w każdym bezruchu.
     */
    val maxVelocityUncertaintyMs: Double = 1.0,
    /** Model niepewności: błąd przyspieszenia po kalibracji (m/s²). */
    val accelerationErrorMs2: Double = 0.1,
    /** Model niepewności: błąd prędkości kątowej po kalibracji (°/s) – przechył wycieka grawitacją do przyspieszenia. */
    val angularVelocityErrorDps: Double = 0.5,
    /** Przerwa między próbkami dłuższa niż ta wartość (zgubione pakiety, zerwane połączenie) przerywa śledzenie (s). */
    val maxSampleGapSeconds: Double = 0.5,
    /** Stała czasowa korekty przechyłu i dryfu żyroskopu w bezruchu (s). */
    val tiltCorrectionTimeConstantSeconds: Double = 0.3,
) {
    init {
        require(
            listOf(
                stillAccelerationToleranceMs2, stillAngularVelocityToleranceDps, stillDurationSeconds, zeroVelocityGateMs,
                longStillDurationSeconds, calibrationDurationSeconds, maxVelocityUncertaintyMs, maxSampleGapSeconds,
                tiltCorrectionTimeConstantSeconds,
            ).all { it.isFinite() && it > 0.0 },
        ) { "Progi i czasy muszą być dodatnie" }
        require(
            listOf(accelerationDeadbandMs2, accelerationErrorMs2, angularVelocityErrorDps).all { it.isFinite() && it >= 0.0 },
        ) { "Szum i błędy nie mogą być ujemne" }
        require(longStillDurationSeconds >= stillDurationSeconds) { "Długi bezruch nie może być krótszy niż zwykły" }
        require(accelerationDeadbandMs2 < stillAccelerationToleranceMs2) { "Martwa strefa musi być mniejsza niż próg bezruchu" }
    }
}
