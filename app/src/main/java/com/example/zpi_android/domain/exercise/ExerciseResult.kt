package com.example.zpi_android.domain.exercise

import kotlinx.serialization.Serializable

/*
 * Wynik wykonanego ćwiczenia – zawartość kolumny EXERCISE.result_json. Zawartość JSON-a definiuje
 * aplikacja, repozytorium tylko go zapisuje i odczytuje.
 *
 * Relacja: użytkownik → ćwiczenie (EXERCISE) → serie (sets) → wyniki pomiarowe (powtórzenia, pauzy, symetria, przebieg).
 * Surowe próbki zostają w DATA.imu_samples; tu są tylko wyniki analizy i dane do wykresów (kilkadziesiąt KB),
 * więc korekta serii nie przepisuje megabajtów próbek.
 *
 * Zasady:
 * - wartości wykryte automatycznie i poprawione ręcznie są trzymane osobno (`detectedReps` / `correctedReps`);
 *   wszystkie agregaty liczą się przez [SetRecord.effectiveReps] i [SetRecord.effectiveWeightKg];
 * - `null` = parametr nie był mierzony – UI pokazuje wtedy „brak danych”, a nie zero;
 * - [ExerciseResult.template] to kopia nazwy i ustawień szablonu z chwili ćwiczenia, żeby wynik dał się
 *   zinterpretować po zmianie albo usunięciu szablonu;
 * - wyniki symetrii z modułu testowego mają `isTestResult = true` i UI tak je oznacza.
 */

/** Wynik wykonanego ćwiczenia: kopia szablonu, przypisanie stron i kolejne serie. */
@Serializable
data class ExerciseResult(
    /** Wersja formatu wyniku – pozwala odczytać wyniki zapisane w starszym formacie. */
    val version: Int = CURRENT_VERSION,
    /** Kopia nazwy i ustawień szablonu z chwili ćwiczenia. */
    val template: TemplateSnapshot,
    /** Przypisanie modułów do stron; `null` w ćwiczeniu bez symetrii. */
    val sideAssignment: SideAssignment? = null,
    /**
     * Moduł wybrany do pomiaru w ćwiczeniu bez symetrii (gdy połączonych było kilka);
     * `null` w ćwiczeniu z symetrią i w wynikach zapisanych przed wprowadzeniem wyboru.
     */
    val measuringDeviceId: String? = null,
    /** Czy w ćwiczeniu użyto symulowanych modułów (dane testowe, nie pomiar). */
    val simulated: Boolean = false,
    /** Początek ćwiczenia (ms od epoki Unix). */
    val startedAtEpochMs: Long,
    /** `null` = ćwiczenie jeszcze trwa. */
    val finishedAtEpochMs: Long? = null,
    /** Wykonane serie, w kolejności. */
    val sets: List<SetRecord> = emptyList(),
) {
    /** Stałe formatu wyniku. */
    companion object {
        /** Bieżąca wersja formatu [ExerciseResult]. */
        const val CURRENT_VERSION = 1
    }
}

/** Kopia szablonu z chwili wykonania ćwiczenia. */
@Serializable
data class TemplateSnapshot(
    /** Identyfikator szablonu. */
    val templateId: String,
    /** Nazwa szablonu. */
    val name: String,
    /** Mierzone parametry. */
    val settings: TrackingSettingsStep,
    /** Zaplanowane serie. */
    val plannedSets: List<SetStep>,
)

/** Wynik jednej serii. Czasy `…OffsetMs` liczone od początku serii. */
@Serializable
data class SetRecord(
    /** Numer serii w ćwiczeniu, od 1. */
    val setNumber: Int,
    /** Planowana liczba powtórzeń; `null` = plan bez liczby powtórzeń. */
    val plannedReps: Int? = null,
    /** Planowany ciężar (kg); `null` = plan bez ciężaru. */
    val plannedWeightKg: Double? = null,
    /** Liczba powtórzeń wykryta przez analizę; `null` = nie wykrywano. */
    val detectedReps: Int? = null,
    /** Ręczna korekta liczby powtórzeń; `null` = brak korekty. */
    val correctedReps: Int? = null,
    /** Ręczna korekta ciężaru; `null` = ciężar z planu. */
    val correctedWeightKg: Double? = null,
    /** Początek serii (ms od epoki Unix). */
    val startedAtEpochMs: Long,
    /** Czas trwania serii (ms). */
    val durationMs: Long,
    /** Wykryte pauzy (tylko gdy pomiar pauz był włączony). */
    val pauses: List<PauseRecord>? = null,
    /** Maksymalne przyspieszenie ruchu w serii, m/s²; `null` = nie mierzono. */
    val peakAccelerationMs2: Float? = null,
    /** Kolejne powtórzenia z czasem i szczytowym przyspieszeniem. */
    val reps: List<RepRecord> = emptyList(),
    /** Symetria powtórzeń; `null` = nie mierzono. */
    val symmetry: SymmetryRecord? = null,
    /** Uproszczony przebieg przyspieszenia do wykresu. */
    val trace: TraceRecord? = null,
    /** Zakres znaczników odbioru (µs) próbek tej serii w DATA.imu_samples – do późniejszej ponownej analizy. */
    val sampleRange: SampleRange? = null,
    /** Przerwy w połączeniu z modułami w trakcie serii; pusta = połączenie bez przerw (także w starszych wynikach). */
    val connectionGaps: List<ConnectionGapRecord> = emptyList(),
    /** Szczytowa prędkość pionowa (w górę) w serii, m/s; `null` = nie mierzono (także starsze wyniki). */
    val peakVelocityMs: Float? = null,
    /** Średnia z prędkości koncentrycznych powtórzeń, m/s; `null` = nie mierzono / brak powtórzeń z prędkością. */
    val meanConcentricVelocityMs: Float? = null,
    /** Przebieg prędkości pionowej do wykresu; `null` = nie mierzono. */
    val velocityTrace: VelocityTraceRecord? = null,
    /**
     * Ile ms od początku zapisu serii trwała kalibracja przed ruchem. Czasy powtórzeń, pauz i ślady liczone są
     * od początku kalibracji, więc pierwsze [calibrationOffsetMs] ms wykresu to bezruch. 0 = brak (starsze wyniki).
     */
    val calibrationOffsetMs: Long = 0,
) {
    /** Powtórzenia do agregacji: korekta ma pierwszeństwo przed wykrytymi. */
    val effectiveReps: Int? get() = correctedReps ?: detectedReps

    /** Ciężar do agregacji: korekta ma pierwszeństwo przed planem. */
    val effectiveWeightKg: Double? get() = correctedWeightKg ?: plannedWeightKg

    /** Podniesiony ciężar serii = powtórzenia × ciężar (kg). `null`, gdy brakuje którejś wartości. */
    val volumeKg: Double?
        get() {
            val reps = effectiveReps ?: return null
            val weight = effectiveWeightKg ?: return null
            return reps * weight
        }

    /** Łączny czas pauz w serii (ms); `null` = nie mierzono. */
    val totalPauseMs: Long? get() = pauses?.sumOf { it.durationMs }

    /** Czy liczba powtórzeń została ręcznie zmieniona względem wykrytej. */
    val isRepsCorrected: Boolean get() = correctedReps != null && correctedReps != detectedReps
    /** Czy ciężar został ręcznie zmieniony względem planu. */
    val isWeightCorrected: Boolean get() = correctedWeightKg != null && correctedWeightKg != plannedWeightKg
}

/** Zakończone powtórzenie: czasy od początku serii (ms) i szczytowe przyspieszenie (m/s²). */
@Serializable
data class RepRecord(
    /** Numer powtórzenia w serii, od 1. */
    val number: Int,
    /** Początek powtórzenia (ms od początku serii). */
    val startOffsetMs: Long,
    /** Koniec powtórzenia (ms od początku serii). */
    val endOffsetMs: Long,
    /** Szczytowe przyspieszenie liniowe w powtórzeniu (m/s²). */
    val peakAccelerationMs2: Float,
    /** Szczytowa prędkość w górę w powtórzeniu (m/s); `null` = nie mierzono albo brak wiarygodnych danych. */
    val peakVelocityMs: Float? = null,
    /** Średnia prędkość fazy w górę (koncentrycznej) (m/s); `null` = nie mierzono / brak ruchu w górę. */
    val meanConcentricVelocityMs: Float? = null,
)

/**
 * Przebieg prędkości pionowej serii: średnia w kolejnych przedziałach [intervalMs] (m/s, w górę dodatnia).
 *
 * @property intervalMs długość przedziału (ms)
 * @property values kolejne wartości (m/s); przedział bez wiarygodnych danych = 0
 */
@Serializable
data class VelocityTraceRecord(val intervalMs: Int, val values: List<Float>)

/**
 * Przerwa w połączeniu z modułem w trakcie serii – pomiary z tego fragmentu są niepełne
 * (bez jednego modułu albo – gdy był jedyny – bez danych).
 */
@Serializable
data class ConnectionGapRecord(
    /** Moduł, z którym utracono połączenie. */
    val deviceId: String,
    /** Początek przerwy (ms od początku serii). */
    val startOffsetMs: Long,
    /** Czas trwania przerwy (ms). */
    val durationMs: Long,
    /** `true` – moduł wrócił w trakcie serii; `false` – seria skończyła się bez niego. */
    val restored: Boolean,
)

/** Wykryta pauza: początek liczony od początku serii i czas trwania (ms). */
@Serializable
data class PauseRecord(
    /** Początek pauzy (ms od początku serii). */
    val startOffsetMs: Long,
    /** Czas trwania pauzy (ms). */
    val durationMs: Long,
)

/**
 * Symetria serii. Symetria powtórzenia: 0–100 % (100 = identycznie) + strona przeważająca.
 * Średnia = zwykła średnia procentów, bez względu na stronę (90 % L i 90 % P daje 90 %).
 */
@Serializable
data class SymmetryRecord(
    /** Wersja algorytmu, który policzył wynik. */
    val algorithmVersion: String,
    /** `true` = wynik modułu testowego – UI oznacza go „TEST”. */
    val isTestResult: Boolean,
    /** Wyniki kolejnych powtórzeń. */
    val reps: List<RepSymmetryRecord>,
) {
    /** Średnia symetria powtórzeń (%); `null`, gdy brak powtórzeń. */
    val meanPercent: Double? get() = reps.takeIf { it.isNotEmpty() }?.map { it.symmetryPercent }?.average()
}

/** Symetria jednego powtórzenia, 0–100 % (100 = identycznie). */
@Serializable
data class RepSymmetryRecord(
    /** Numer powtórzenia w serii, od 1. */
    val repNumber: Int,
    /** Symetria powtórzenia, 0–100 %. */
    val symmetryPercent: Int,
    /** Strona z większą wartością; `null` = pełna symetria. */
    val dominantSide: BodySide? = null,
)

/** Przebieg przyspieszenia ruchu: maksimum w kolejnych przedziałach [intervalMs]. */
@Serializable
data class TraceRecord(
    /** Długość przedziału, z którego brane jest maksimum (ms). */
    val intervalMs: Int,
    /** Ćwiczenie z symetrią: osobno lewy i prawy moduł. */
    val left: List<Float>? = null,
    /** Przebieg prawego modułu (m/s²); `null` w ćwiczeniu bez symetrii. */
    val right: List<Float>? = null,
    /** Ćwiczenie bez symetrii: maksimum ze wszystkich modułów. */
    val combined: List<Float>? = null,
)

/**
 * Zakres znaczników odbioru próbek (µs, zegar telefonu).
 *
 * @property firstReceptionUs znacznik odbioru pierwszej próbki (µs)
 * @property lastReceptionUs znacznik odbioru ostatniej próbki (µs)
 */
@Serializable
data class SampleRange(val firstReceptionUs: Long, val lastReceptionUs: Long)

/** Agregaty całego ćwiczenia – liczone zawsze z serii (z uwzględnieniem korekt), nigdy przechowywane osobno. */
data class ExerciseTotals(
    /** Liczba serii. */
    val setCount: Int,
    /** Suma powtórzeń z uwzględnieniem korekt; `null` = żadna seria nie ma liczby powtórzeń. */
    val totalReps: Int?,
    /** Podniesiony ciężar (kg); `null` = brak serii ze znanym ciężarem i liczbą powtórzeń. */
    val totalVolumeKg: Double?,
    /** Suma czasów serii. */
    val totalSetDurationMs: Long,
    /** Od rozpoczęcia pierwszej serii do zakończenia ćwiczenia (z przerwami między seriami). */
    val exerciseDurationMs: Long?,
    /** Łączny czas pauz (ms); `null` = nie mierzono. */
    val totalPauseMs: Long?,
    /** Największe przyspieszenie w ćwiczeniu (m/s²); `null` = nie mierzono. */
    val maxAccelerationMs2: Float?,
    /** Największa prędkość pionowa w ćwiczeniu (m/s); `null` = nie mierzono. */
    val maxVelocityMs: Float? = null,
    /** Średnia prędkość koncentryczna wszystkich powtórzeń z prędkością (m/s); `null` = brak. */
    val meanConcentricVelocityMs: Double? = null,
    /** Średnia symetria wszystkich powtórzeń z symetrią (nie średnia średnich serii). */
    val meanSymmetryPercent: Double?,
    /** Czy średnia symetria pochodzi z modułu testowego. */
    val symmetryIsTest: Boolean,
)

/** Liczy agregaty ćwiczenia z serii, z uwzględnieniem korekt. */
fun ExerciseResult.totals(): ExerciseTotals {
    val repsKnown = sets.mapNotNull { it.effectiveReps }
    val volumes = sets.mapNotNull { it.volumeKg }
    val pauses = sets.mapNotNull { it.totalPauseMs }
    val symmetryReps = sets.flatMap { it.symmetry?.reps.orEmpty() }
    return ExerciseTotals(
        setCount = sets.size,
        totalReps = repsKnown.takeIf { it.isNotEmpty() }?.sum(),
        totalVolumeKg = volumes.takeIf { it.isNotEmpty() }?.sum(),
        totalSetDurationMs = sets.sumOf { it.durationMs },
        exerciseDurationMs = finishedAtEpochMs?.let { it - startedAtEpochMs },
        totalPauseMs = pauses.takeIf { it.isNotEmpty() }?.sum(),
        maxAccelerationMs2 = sets.mapNotNull { it.peakAccelerationMs2 }.maxOrNull(),
        maxVelocityMs = sets.mapNotNull { it.peakVelocityMs }.maxOrNull(),
        meanConcentricVelocityMs = sets.flatMap { set -> set.reps.mapNotNull { it.meanConcentricVelocityMs } }
            .takeIf { it.isNotEmpty() }?.map(Float::toDouble)?.average(),
        meanSymmetryPercent = symmetryReps.takeIf { it.isNotEmpty() }?.map { it.symmetryPercent }?.average(),
        symmetryIsTest = sets.any { it.symmetry?.isTestResult == true },
    )
}

/** Podmienia jedną serię (np. po korekcie). */
fun ExerciseResult.withSet(updated: SetRecord): ExerciseResult =
    copy(sets = sets.map { if (it.setNumber == updated.setNumber) updated else it })
