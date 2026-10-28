package com.example.zpi_android.ui.common.charts

import java.util.Locale
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/** Matematyka osi wykresów: okrągłe odstępy etykiet, ich pozycje i separator dziesiętny. */
class ChartAxisMathTest {

    @Test
    fun roundIntervalIsSmallestRoundValueNotBelowMinimum() {
        assertEquals(1.0, roundLabelInterval(0.7), 1e-12)
        assertEquals(1.0, roundLabelInterval(1.0), 1e-12)
        assertEquals(2.0, roundLabelInterval(1.01), 1e-12)
        assertEquals(5.0, roundLabelInterval(3.0), 1e-12)
        assertEquals(10.0, roundLabelInterval(7.5), 1e-12)
        assertEquals(20.0, roundLabelInterval(16.0), 1e-12)
        assertEquals(200.0, roundLabelInterval(120.0), 1e-12)
        assertEquals(0.5, roundLabelInterval(0.31), 1e-12)
    }

    @Test
    fun roundIntervalSurvivesBadInput() {
        assertEquals(1.0, roundLabelInterval(0.0), 0.0)
        assertEquals(1.0, roundLabelInterval(-3.0), 0.0)
        assertEquals(1.0, roundLabelInterval(Double.NaN), 0.0)
        assertEquals(1.0, roundLabelInterval(Double.POSITIVE_INFINITY), 0.0)
    }

    @Test
    fun labelValuesAreExactMultiplesInsideRange() {
        assertEquals(listOf(0.0, 10.0, 20.0, 30.0, 40.0), labelValuesBetween(0.0, 47.0, 10.0))
        assertEquals(listOf(5.0, 10.0), labelValuesBetween(2.5, 10.0, 5.0))
        // Granice liczone z tolerancją: 0,3 nie przepada przez 0,30000000000000004.
        assertEquals(3, labelValuesBetween(0.1, 0.1 + 0.1 + 0.1, 0.1).size)
        assertTrue(labelValuesBetween(5.0, 4.0, 1.0).isEmpty())
        assertTrue(labelValuesBetween(0.0, 10.0, 0.0).isEmpty())
        assertEquals(500, labelValuesBetween(0.0, 1e9, 1.0).size)
    }

    @Test
    fun decimalSeparatorFollowsDeviceLanguage() {
        val original = Locale.getDefault(Locale.Category.FORMAT)
        try {
            Locale.setDefault(Locale.Category.FORMAT, Locale.forLanguageTag("pl-PL"))
            assertEquals(",", deviceDecimalSeparator())
            assertEquals("4,8", "%.1f".format(4.8)) // kafelki – ten sam separator
            Locale.setDefault(Locale.Category.FORMAT, Locale.US)
            assertEquals(".", deviceDecimalSeparator())
            assertEquals("4.8", "%.1f".format(4.8))
        } finally {
            Locale.setDefault(Locale.Category.FORMAT, original)
        }
    }
}
