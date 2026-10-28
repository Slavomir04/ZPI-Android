package com.example.zpi_android.data.simulation

import com.example.zpi_android.data.exercise.HistoryEntry
import com.example.zpi_android.data.exercise.SimulatedHistoryStore
import com.example.zpi_android.domain.exercise.BodySide
import com.example.zpi_android.domain.exercise.Exercise
import com.example.zpi_android.domain.exercise.ExerciseResult
import com.example.zpi_android.domain.exercise.PauseRecord
import com.example.zpi_android.domain.exercise.RepRecord
import com.example.zpi_android.domain.exercise.RepSymmetryRecord
import com.example.zpi_android.domain.exercise.SetRecord
import com.example.zpi_android.domain.exercise.SetStep
import com.example.zpi_android.domain.exercise.SideAssignment
import com.example.zpi_android.domain.exercise.SymmetryRecord
import com.example.zpi_android.domain.exercise.TemplateSnapshot
import com.example.zpi_android.domain.exercise.TraceRecord
import com.example.zpi_android.domain.exercise.TrackingSettingsStep
import com.example.zpi_android.domain.module.symmetry.TestSymmetryModule
import java.time.DayOfWeek
import java.time.Instant
import java.time.LocalTime
import java.time.ZoneId
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.roundToInt
import kotlin.math.sin
import kotlin.random.Random

/**
 * Generator przykładowej historii treningów do sprawdzania Historii i Statystyk (tylko build deweloperski).
 *
 * Deterministyczny (stałe ziarno): te same dane przy każdym uruchomieniu dla tej samej daty, więc łatwo
 * porównać zrzuty ekranu. Plan: ostatnie 8 tygodni, trzy wymyślone szablony w stałe dni tygodnia,
 * z progresją ciężaru, czasem pominiętym treningiem i czasem źle wykrytą liczbą powtórzeń
 * (żeby było widać ostrzeżenie „sprawdź powtórzenia”).
 *
 * Wynik nie jest pomiarem – `simulated = true` i symetria z `isTestResult = true`.
 */
object SimulatedHistoryGenerator {

    /** Liczba tygodni generowanej historii. */
    const val WEEKS = 8
    private const val SEED = 20_261_027
    private const val TRACE_INTERVAL_MS = 100
    private const val REP_MS = 2_400L
    private const val REST_BETWEEN_SETS_MS = 120_000L

    /** Wymyślony szablon: nazwa, co mierzy, dzień tygodnia, plan startowy i tygodniowy przyrost ciężaru. */
    private data class Program(
        val templateId: String,
        val name: String,
        val settings: TrackingSettingsStep,
        val day: DayOfWeek,
        val sets: Int,
        val reps: Int,
        val startWeightKg: Double,
        val weeklyIncreaseKg: Double,
        /** Średnia symetria na starcie i na końcu okresu (tylko szablon z symetrią). */
        val symmetryFrom: Int = 0,
        val symmetryTo: Int = 0,
    )

    private val PROGRAMS = listOf(
        Program(
            templateId = "sim-template-squat",
            name = "Przysiad ze sztangą (dane testowe)",
            settings = TrackingSettingsStep(movementDynamics = true, repCounting = true, pauseTracking = true),
            day = DayOfWeek.MONDAY, sets = 4, reps = 8, startWeightKg = 60.0, weeklyIncreaseKg = 2.5,
        ),
        Program(
            templateId = "sim-template-bench",
            name = "Wyciskanie na ławce (dane testowe)",
            settings = TrackingSettingsStep(movementDynamics = true, repCounting = true, symmetryTracking = true),
            day = DayOfWeek.WEDNESDAY, sets = 3, reps = 8, startWeightKg = 50.0, weeklyIncreaseKg = 1.25,
            symmetryFrom = 82, symmetryTo = 92,
        ),
        Program(
            templateId = "sim-template-deadlift",
            name = "Martwy ciąg (dane testowe)",
            settings = TrackingSettingsStep(movementDynamics = false, repCounting = true),
            day = DayOfWeek.FRIDAY, sets = 3, reps = 5, startWeightKg = 90.0, weeklyIncreaseKg = 2.5,
        ),
    )

    /** Treningi z ostatnich [WEEKS] tygodni przed dniem [nowEpochMs] (bez dzisiejszego), od najstarszego. */
    fun generate(nowEpochMs: Long, zone: ZoneId): List<HistoryEntry> {
        val random = Random(SEED)
        val today = Instant.ofEpochMilli(nowEpochMs).atZone(zone).toLocalDate()
        val firstDay = today.minusWeeks(WEEKS.toLong())
        var counter = 0
        val entries = mutableListOf<HistoryEntry>()
        var day = firstDay
        while (day.isBefore(today)) {
            val program = PROGRAMS.firstOrNull { it.day == day.dayOfWeek }
            // ~15 % treningów „pominiętych”, żeby tygodnie się różniły.
            if (program != null && random.nextInt(100) >= 15) {
                val weekIndex = (java.time.temporal.ChronoUnit.WEEKS.between(firstDay, day)).toInt()
                val startTime = LocalTime.of(17, 0).plusMinutes(random.nextLong(0, 120))
                val startedAt = day.atTime(startTime).atZone(zone).toInstant().toEpochMilli()
                counter++
                entries += buildEntry(program, counter, weekIndex, startedAt, random)
            }
            day = day.plusDays(1)
        }
        return entries
    }

    private fun buildEntry(program: Program, number: Int, weekIndex: Int, startedAt: Long, random: Random): HistoryEntry {
        val weight = program.startWeightKg + program.weeklyIncreaseKg * weekIndex
        val plan = List(program.sets) { SetStep(program.reps, weight) }
        var setStart = startedAt
        val sets = plan.mapIndexed { index, step ->
            val record = buildSet(program, index + 1, step, setStart, weekIndex, random)
            setStart += record.durationMs + REST_BETWEEN_SETS_MS
            record
        }
        val result = ExerciseResult(
            template = TemplateSnapshot(program.templateId, program.name, program.settings, plan),
            sideAssignment = if (program.settings.symmetryTracking) SideAssignment("SIM-01", "SIM-02", SideAssignment.Method.SIMULATED_BUTTON) else null,
            simulated = true,
            startedAtEpochMs = startedAt,
            finishedAtEpochMs = setStart - REST_BETWEEN_SETS_MS + 30_000,
            sets = sets,
        )
        return HistoryEntry(
            exerciseId = "${SimulatedHistoryStore.ID_PREFIX}$number",
            name = program.name,
            templateId = program.templateId,
            startedAtEpochMs = startedAt,
            status = Exercise.Status.FINISHED,
            result = result,
            isGenerated = true,
        )
    }

    private fun buildSet(program: Program, setNumber: Int, step: SetStep, startedAt: Long, weekIndex: Int, random: Random): SetRecord {
        val planned = step.reps ?: 0
        // Zwykle wykrycie zgadza się z planem; co któraś seria: o 1–2 za mało/za dużo (do pokazania ostrzeżenia).
        val detected = when (random.nextInt(100)) {
            in 0..7 -> planned + 1 + random.nextInt(2)
            in 8..14 -> (planned - 1 - random.nextInt(2)).coerceAtLeast(1)
            else -> planned
        }
        // Zmęczenie: szczyt spada z każdą serią i powtórzeniem.
        val basePeak = 5.6f - setNumber * 0.35f + random.nextFloat() * 0.4f
        var offset = 600L
        val reps = (1..detected).map { rep ->
            val peak = (basePeak - rep * 0.06f).coerceAtLeast(1.5f)
            val duration = REP_MS + random.nextLong(-300, 300)
            RepRecord(rep, offset, offset + duration, peak).also { offset += duration + 200 }
        }
        val pauses = if (program.settings.pauseTracking) {
            if (random.nextInt(100) < 35) listOf(PauseRecord(reps[reps.size / 2].startOffsetMs, 2_000L + random.nextLong(0, 4_000))) else emptyList()
        } else {
            null
        }
        val durationMs = offset + 800 + (pauses?.sumOf { it.durationMs } ?: 0L)
        val symmetry = if (program.settings.symmetryTracking) {
            val progress = weekIndex.toFloat() / (WEEKS - 1)
            val mean = program.symmetryFrom + (program.symmetryTo - program.symmetryFrom) * progress
            SymmetryRecord(
                algorithmVersion = TestSymmetryModule.ALGORITHM_VERSION,
                isTestResult = true,
                reps = reps.map { rep ->
                    val percent = (mean + random.nextInt(-4, 5)).roundToInt().coerceIn(60, 100)
                    RepSymmetryRecord(rep.number, percent, if (percent >= 99) null else if (random.nextInt(100) < 75) BodySide.RIGHT else BodySide.LEFT)
                },
            )
        } else {
            null
        }
        val showsMotion = program.settings.movementDynamics || program.settings.symmetryTracking
        return SetRecord(
            setNumber = setNumber,
            plannedReps = planned,
            plannedWeightKg = step.weightKg,
            detectedReps = if (program.settings.repCounting) detected else null,
            startedAtEpochMs = startedAt,
            durationMs = durationMs,
            pauses = pauses,
            peakAccelerationMs2 = if (showsMotion) reps.maxOf { it.peakAccelerationMs2 } else null,
            reps = reps,
            symmetry = symmetry,
            trace = if (showsMotion) buildTrace(reps, durationMs, symmetry) else null,
        )
    }

    /** Przebieg „maksimum w 100 ms”: półfala sinusa na każde powtórzenie, w symetrii prawa strona mocniejsza. */
    private fun buildTrace(reps: List<RepRecord>, durationMs: Long, symmetry: SymmetryRecord?): TraceRecord {
        val points = (durationMs / TRACE_INTERVAL_MS).toInt()
        fun valueAt(timeMs: Long, scale: (RepRecord) -> Float): Float {
            val rep = reps.firstOrNull { timeMs in it.startOffsetMs..it.endOffsetMs } ?: return 0.15f
            val phase = (timeMs - rep.startOffsetMs).toDouble() / (rep.endOffsetMs - rep.startOffsetMs)
            return (abs(sin(phase * 2 * PI)) * rep.peakAccelerationMs2 * scale(rep)).toFloat().coerceAtLeast(0.15f)
        }
        val times = List(points) { it * TRACE_INTERVAL_MS.toLong() }
        if (symmetry == null) return TraceRecord(TRACE_INTERVAL_MS, combined = times.map { t -> valueAt(t) { 1f } })
        val byRep = symmetry.reps.associateBy { it.repNumber }
        // Słabsza strona = szczyt × symetria; mocniejsza = pełny szczyt.
        fun weaker(rep: RepRecord) = (byRep[rep.number]?.symmetryPercent ?: 100) / 100f
        fun leftScale(rep: RepRecord) = if (byRep[rep.number]?.dominantSide == BodySide.RIGHT) weaker(rep) else 1f
        fun rightScale(rep: RepRecord) = if (byRep[rep.number]?.dominantSide == BodySide.LEFT) weaker(rep) else 1f
        return TraceRecord(
            TRACE_INTERVAL_MS,
            left = times.map { t -> valueAt(t, ::leftScale) },
            right = times.map { t -> valueAt(t, ::rightScale) },
        )
    }
}
