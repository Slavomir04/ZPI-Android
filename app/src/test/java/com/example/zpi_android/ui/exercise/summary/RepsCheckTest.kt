package com.example.zpi_android.ui.exercise.summary

import com.example.zpi_android.domain.exercise.SetRecord
import com.example.zpi_android.domain.exercise.TrackingSettingsStep
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

/** Pytanie „ile powtórzeń zrobiłeś?” po serii i podpis źródła liczby powtórzeń. */
class RepsCheckTest {

    private val counting = TrackingSettingsStep(repCounting = true)
    private fun set(planned: Int? = 5, detected: Int? = 10, corrected: Int? = null) =
        SetRecord(setNumber = 1, plannedReps = planned, detectedReps = detected, correctedReps = corrected, startedAtEpochMs = 0, durationMs = 1_000)

    @Test
    fun `pytamy, gdy wykrycie rozni sie od planu i nie ma jeszcze wyboru`() {
        assertEquals(RepsMismatch(plannedReps = 5, detectedReps = 10), set().repsMismatch(counting))
        assertEquals(RepsMismatch(plannedReps = 8, detectedReps = 6), set(planned = 8, detected = 6).repsMismatch(counting))
    }

    @Test
    fun `nie pytamy, gdy nie ma o co`() {
        assertNull(set(planned = 10).repsMismatch(counting)) // zgodne z planem
        assertNull(set(corrected = 5).repsMismatch(counting)) // wybrano plan
        assertNull(set(corrected = 10).repsMismatch(counting)) // potwierdzono wykryte
        assertNull(set(planned = null).repsMismatch(counting)) // brak planu
        assertNull(set(detected = null).repsMismatch(counting)) // brak wykrycia
        assertNull(set().repsMismatch(TrackingSettingsStep(repCounting = false, symmetryTracking = true))) // licznik ukryty
    }

    @Test
    fun `bez wyboru liczy sie wartosc wykryta - plan nie podmienia wyniku`() {
        assertEquals(10, set().effectiveReps)
        assertEquals(5, set(corrected = 5).effectiveReps)
    }

    @Test
    fun `podpis mowi, skad wziela sie liczba`() {
        assertEquals("wykryte · plan: 5 – sprawdź", set().repsSourceNote(counting))
        assertEquals("plan: 10", set(planned = 10).repsSourceNote(counting))
        assertEquals("potwierdzone (plan: 5)", set(corrected = 10).repsSourceNote(counting))
        assertEquals("ustawione z planu (wykryto 10)", set(corrected = 5).repsSourceNote(counting))
        assertEquals("poprawione ręcznie (wykryto 10)", set(corrected = 7).repsSourceNote(counting))
        assertEquals("wykryte automatycznie", set(planned = null).repsSourceNote(counting))
    }
}
