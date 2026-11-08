package com.example.zpi_android.data.recording

import com.example.zpi_android.data.ImuData
import java.io.BufferedReader
import java.io.Writer

/**
 * Format CSV surowych próbek IMU – do nagrań z prawdziwych modułów i do testów algorytmów na tych nagraniach.
 *
 * Plik:
 * ```
 * # GIMU raw samples v1
 * # label=powolne
 * # recorded_at=2026-11-07T19:12:03+01:00
 * device_id,controller_timestamp_us,reception_timestamp_us,refresh_hz,accel_range_raw,gyro_range_raw,accel_x,accel_y,accel_z,gyro_x,gyro_y,gyro_z,marker
 * D4:3A:2C:11:22:33,3456789012,123456789012,100,1,1,-12,40,8190,-3,1,0,0
 * ```
 * - Linie zaczynające się od `#` to metadane (pandas: `read_csv(..., comment="#")`).
 * - Wartości są surowe, jak w pakiecie BLE. Zakresy to kody rejestrów BMI270:
 *   akcelerometr 0..3 = ±2/4/8/16 g (16384/8192/4096/2048 LSB/g),
 *   żyroskop 0..4 = ±2000/1000/500/250/125 °/s (16,4/32,8/65,5/131/262 LSB/(°/s)).
 * - `marker` to numer odcinka nagrania: zwiększany przyciskiem „Znacznik” w trakcie nagrywania,
 *   np. 0 = bezruch, 1 = powtórzenia, 2 = pauza… (opis odcinków zapisuje się osobno).
 */
object RawSamplesCsv {

    /** Pierwsza linia pliku – identyfikuje format i jego wersję. */
    const val FORMAT_LINE = "# GIMU raw samples v1"

    /** Nagłówek kolumn. */
    const val HEADER =
        "device_id,controller_timestamp_us,reception_timestamp_us,refresh_hz,accel_range_raw,gyro_range_raw," +
            "accel_x,accel_y,accel_z,gyro_x,gyro_y,gyro_z,marker"

    /** Próbka wczytana z pliku razem z numerem odcinka nagrania. */
    data class Row(val sample: ImuData, val marker: Int)

    /** Zapisuje nagłówek pliku z metadanymi [metadata] (klucz → wartość, bez przecinków i nowych linii). */
    fun writeHeader(writer: Writer, metadata: Map<String, String>) {
        writer.write(FORMAT_LINE)
        writer.write("\n")
        for ((key, value) in metadata) {
            writer.write("# ")
            writer.write(key.sanitized())
            writer.write("=")
            writer.write(value.sanitized())
            writer.write("\n")
        }
        writer.write(HEADER)
        writer.write("\n")
    }

    /** Jedna linia danych (bez znaku nowej linii). */
    fun line(sample: ImuData, marker: Int): String = buildString(96) {
        append(sample.deviceId).append(',')
        append(sample.controllerTimestampUs).append(',')
        append(sample.receptionTimestampUs).append(',')
        append(sample.refreshHz).append(',')
        append(sample.accelRangeRaw).append(',')
        append(sample.gyroRangeRaw).append(',')
        append(sample.accelX).append(',')
        append(sample.accelY).append(',')
        append(sample.accelZ).append(',')
        append(sample.gyroX).append(',')
        append(sample.gyroY).append(',')
        append(sample.gyroZ).append(',')
        append(marker)
    }

    /**
     * Wczytuje plik zapisany przez [writeHeader] i [line]. Pomija metadane, nagłówek i puste linie.
     * @throws IllegalArgumentException przy linii o złej liczbie kolumn albo nieliczbowej wartości
     */
    fun read(reader: BufferedReader): List<Row> {
        val rows = ArrayList<Row>()
        reader.lineSequence().forEachIndexed { index, raw ->
            val text = raw.trim()
            if (text.isEmpty() || text.startsWith("#") || text == HEADER) return@forEachIndexed
            val cells = text.split(',')
            require(cells.size == COLUMN_COUNT) { "Linia ${index + 1}: oczekiwano $COLUMN_COUNT kolumn, jest ${cells.size}" }
            try {
                rows += Row(
                    sample = ImuData(
                        deviceId = cells[0],
                        controllerTimestampUs = cells[1].toLong(),
                        receptionTimestampUs = cells[2].toLong(),
                        refreshHz = cells[3].toInt(),
                        accelRangeRaw = cells[4].toInt(),
                        gyroRangeRaw = cells[5].toInt(),
                        accelX = cells[6].toShort(),
                        accelY = cells[7].toShort(),
                        accelZ = cells[8].toShort(),
                        gyroX = cells[9].toShort(),
                        gyroY = cells[10].toShort(),
                        gyroZ = cells[11].toShort(),
                    ),
                    marker = cells[12].toInt(),
                )
            } catch (error: NumberFormatException) {
                throw IllegalArgumentException("Linia ${index + 1}: nieprawidłowa liczba (${error.message})", error)
            }
        }
        return rows
    }

    private const val COLUMN_COUNT = 13

    private fun String.sanitized(): String = replace(Regex("[,\\r\\n]"), " ").trim()
}
