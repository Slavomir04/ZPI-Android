package com.example.zpi_android.domain.module

import com.example.zpi_android.domain.exercise.AdvancedTrackingSettings
import com.example.zpi_android.domain.module.modules.motion.velocity.VelocityTrackerSettings
import com.example.zpi_android.domain.module.movement.PauseModule
import com.example.zpi_android.domain.module.movement.RepCounterModule
import kotlin.math.roundToLong

/*
 * Przełożenie ustawień zaawansowanych z szablonu ([AdvancedTrackingSettings]) na parametry modułów analizy.
 * W treningu korzysta z nich tracker prędkości; licznik progowy i detektor pauz zostały jako kod pomocniczy (testy).
 */

/**
 * Tracker prędkości liczy bezruch z **surowego** przyspieszenia (‖a‖ − g), a pauzy i powtórzenia z **wygładzonego**
 * ([com.example.zpi_android.domain.module.movement.MotionSignal]), które ma mniejszy szum. Ten sam suwak „tolerancja bezruchu”
 * ustawia więc tracker proporcjonalnie: przy domyślnych 0,6 m/s² dla pauz tracker dostaje swoje domyślne 0,35 m/s².
 */
private const val TRACKER_STILLNESS_RATIO = 0.35 / 0.6

/**
 * Float → Double „po dziesiętnemu”: 0.2f to w Double 0.20000000298…, a tracker liczy w Double.
 * Przez tekst dostajemy dokładnie 0.2 – domyślne suwaki dają wtedy dokładnie domyślny tracker.
 */
private fun Float.toExactDouble(): Double = toString().toDouble()

/** Parametry trackera prędkości dla tych ustawień. */
fun AdvancedTrackingSettings.velocityTrackerSettings(): VelocityTrackerSettings {
    val defaults = VelocityTrackerSettings()
    val stillAcceleration = stillnessToleranceMs2.toExactDouble() * TRACKER_STILLNESS_RATIO
    val stillDuration = stillnessMinSeconds.toExactDouble()
    return defaults.copy(
        stillAccelerationToleranceMs2 = stillAcceleration,
        stillAngularVelocityToleranceDps = stillnessRotationDps.toExactDouble(),
        stillDurationSeconds = stillDuration,
        longStillDurationSeconds = maxOf(defaults.longStillDurationSeconds, stillDuration),
        maxVelocityUncertaintyMs = velocityUncertaintyLimitMs.toExactDouble(),
        // Martwa strefa szumu musi zostać poniżej progu bezruchu także przy bardzo czułym ustawieniu.
        accelerationDeadbandMs2 = minOf(defaults.accelerationDeadbandMs2, stillAcceleration / 2),
    )
}

/** Licznik powtórzeń dla tych ustawień. */
fun AdvancedTrackingSettings.repCounterModule(): RepCounterModule = RepCounterModule(
    movementThreshold = repStartThresholdMs2,
    restThreshold = stillnessToleranceMs2,
    minRestMillis = (repEndRestSeconds * 1_000).roundToLong(),
    minMovementMillis = (repMinDurationSeconds * 1_000).roundToLong(),
)

/** Detektor pauz dla tych ustawień. */
fun AdvancedTrackingSettings.pauseModule(): PauseModule = PauseModule(
    stillnessThreshold = stillnessToleranceMs2,
    movementThreshold = repStartThresholdMs2,
)
