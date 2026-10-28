package com.example.zpi_android.domain.module.symmetry

import com.example.zpi_android.data.ImuData
import com.example.zpi_android.domain.exercise.BodySide
import com.example.zpi_android.domain.exercise.SideAssignment
import com.example.zpi_android.domain.module.IModule

/*
 * Kontrakt modułu symetrii między UI a analizą ruchu.
 *
 * Moduł to zwykły IModule<ImuData, SymmetryState>, rejestrowany w ModuleService tak jak licznik powtórzeń.
 * Dostaje próbki obu modułów (lewego i prawego z [SideAssignment]) i po każdym ZAKOŃCZONYM powtórzeniu
 * dopisuje jego wynik do [SymmetryState.reps]. UI pokazuje ostatni wynik na poziomicy aż do następnego.
 *
 * Wynik powtórzenia: symetria 0–100 % (100 = idealnie) + strona przeważająca (null = pełna symetria).
 * Liczone z przyspieszenia. Średnia = zwykła średnia procentów bez względu na stronę.
 *
 * Domyślnie działa TestSymmetryModule (wyraźnie oznaczony jako test). Inny moduł podłącza się,
 * zmieniając powiązanie ISymmetryModuleFactory w di/SymmetryModuleBinding.kt – nic więcej w UI.
 */

/** Wynik jednego zakończonego powtórzenia: symetria 0–100 % i strona przeważająca (`null` = pełna symetria). */
data class RepSymmetry(
    /** Numer powtórzenia w serii, od 1. */
    val repNumber: Int,
    /** Symetria powtórzenia, 0–100 % (100 = idealnie). */
    val symmetryPercent: Int,
    /** Strona przeważająca; `null` = pełna symetria. */
    val dominantSide: BodySide?,
)

/** Stan modułu symetrii: wyniki kolejnych zakończonych powtórzeń serii. */
data class SymmetryState(
    /** Wyniki kolejnych zakończonych powtórzeń. */
    val reps: List<RepSymmetry> = emptyList(),
    /** `true` = wynik modułu testowego – UI oznacza go „TEST” i nie przedstawia jako analizy produkcyjnej. */
    val isTestResult: Boolean,
    /** Wersja algorytmu – zapisywana z wynikiem, żeby stare wyniki dało się odróżnić po zmianie algorytmu. */
    val algorithmVersion: String,
) {
    /** Ostatnie zakończone powtórzenie albo `null`, gdy jeszcze żadnego nie było. */
    val lastRep: RepSymmetry? get() = reps.lastOrNull()
}

/** Tworzy moduł symetrii dla danej pary modułów (nowa instancja na każdą serię). */
fun interface ISymmetryModuleFactory {
    /** Tworzy moduł symetrii dla przypisania stron [assignment]. */
    fun create(assignment: SideAssignment): IModule<ImuData, SymmetryState>
}
