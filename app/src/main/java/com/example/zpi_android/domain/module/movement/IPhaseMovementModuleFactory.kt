package com.example.zpi_android.domain.module.movement

/**
 * Tworzy moduł powtórzeń i pauz z faz ruchu ([PhaseMovementModule]) na jedną serię.
 * Powiązanie z silnikiem Sławka: di/PhaseEngineBinding.kt.
 */
fun interface IPhaseMovementModuleFactory {
    /** @param measuringDeviceId moduł analizowany przez silnik faz (`null` = pierwszy, który przyśle próbkę) */
    fun create(measuringDeviceId: String?): PhaseMovementModule
}
