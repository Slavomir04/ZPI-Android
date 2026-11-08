package com.example.zpi_android.recording

import com.example.zpi_android.data.ImuData
import com.example.zpi_android.data.recording.RawSamplesCsv
import java.io.StringWriter
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/** Format CSV nagrań surowych próbek: zapis → odczyt daje te same próbki. */
class RawSamplesCsvTest {

    private val samples = listOf(
        ImuData("D4:3A:2C:11:22:33", 4_294_967_000L, 123_456_789_012L, 100, 1, 1, -12, 40, 8_190, -3, 1, 0),
        ImuData("SIM-01", 15L, 123_456_799_012L, 66, 2, 0, Short.MIN_VALUE, Short.MAX_VALUE, 0, 32_000, -32_000, 7),
    )

    @Test
    fun `zapis i odczyt zachowuja probki i znaczniki`() {
        val out = StringWriter()
        RawSamplesCsv.writeHeader(out, linkedMapOf("label" to "powolne", "recorded_at" to "2026-11-07T19:00:00+01:00"))
        out.write(RawSamplesCsv.line(samples[0], marker = 0) + "\n")
        out.write(RawSamplesCsv.line(samples[1], marker = 3) + "\n")

        val text = out.toString()
        assertTrue(text.startsWith(RawSamplesCsv.FORMAT_LINE))
        assertTrue(text.contains("# label=powolne"))

        val rows = RawSamplesCsv.read(text.reader().buffered())
        assertEquals(samples, rows.map { it.sample })
        assertEquals(listOf(0, 3), rows.map { it.marker })
    }

    @Test
    fun `metadane nie psuja formatu`() {
        val out = StringWriter()
        RawSamplesCsv.writeHeader(out, mapOf("label" to "a,b\nc"))
        assertTrue(out.toString().lines().none { it.startsWith("c") })
        assertTrue(RawSamplesCsv.read(out.toString().reader().buffered()).isEmpty())
    }

    @Test(expected = IllegalArgumentException::class)
    fun `zla liczba kolumn to blad`() {
        RawSamplesCsv.read("SIM-01,1,2,3\n".reader().buffered())
    }
}
