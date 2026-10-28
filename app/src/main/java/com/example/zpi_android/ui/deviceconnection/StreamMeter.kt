package com.example.zpi_android.ui.deviceconnection

import com.example.zpi_android.data.ImuData
import kotlin.math.roundToInt

/** Diagnostyka strumienia jednego modułu z ostatniej sekundy. */
data class StreamStats(
    /** Ile próbek faktycznie dotarło w ostatniej sekundzie. */
    val samplesPerSecond: Int,
    /** Częstotliwość, którą moduł deklaruje w pakiecie (`refreshHz`). */
    val reportedHz: Int,
    /** Szacowany odsetek pakietów, które nie dotarły (luki w zegarze modułu). */
    val lossPercent: Int,
    /** Ile ms temu przyszła ostatnia próbka. */
    val lastSampleAgeMs: Long,
)

/**
 * Liczy na bieżąco, ile próbek przychodzi z każdego modułu i ile się gubi.
 *
 * Straty szacujemy z luk w `controllerTimestampUs`: przy 100 Hz kolejne próbki dzieli 10 000 µs,
 * więc odstęp 30 000 µs oznacza 2 zgubione pakiety. Wywoływane z wątku tła (strumień 2×100 Hz),
 * odczytywane raz na sekundę przez ViewModel – stąd synchronizacja.
 */
class StreamMeter(private val windowMs: Long = 1_000) {

    private class Track {
        val receivedAt = ArrayDeque<Long>()
        val lostAt = ArrayDeque<LongArray>() // [czas ms, liczba zgubionych]
        var lastControllerUs: Long? = null
        var reportedHz = 0
        var lastAtMs = 0L
    }

    private val tracks = HashMap<String, Track>()

    /** Rejestruje próbkę i ewentualne straty od poprzedniej próbki tego modułu. */
    @Synchronized
    fun record(sample: ImuData, nowMs: Long) {
        val track = tracks.getOrPut(sample.deviceId) { Track() }
        val previous = track.lastControllerUs
        if (previous != null && sample.refreshHz == track.reportedHz && sample.refreshHz > 0) {
            val gapUs = (sample.controllerTimestampUs - previous) and 0xFFFFFFFFL // odporne na przekręcenie licznika
            val periodUs = 1_000_000.0 / sample.refreshHz
            // Dłuższa przerwa (> 2 s) to raczej wstrzymanie nadawania niż zgubione pakiety – nie liczymy.
            if (gapUs > periodUs * 1.5 && gapUs < MAX_COUNTED_GAP_US) {
                track.lostAt.addLast(longArrayOf(nowMs, (gapUs / periodUs).roundToInt() - 1L))
            }
        }
        track.lastControllerUs = sample.controllerTimestampUs
        track.reportedHz = sample.refreshHz
        track.lastAtMs = nowMs
        track.receivedAt.addLast(nowMs)
        trim(track, nowMs)
    }

    /** Statystyki każdego modułu z ostatniego okna pomiaru. */
    @Synchronized
    fun snapshot(nowMs: Long): Map<String, StreamStats> = tracks.mapValues { (_, track) ->
        trim(track, nowMs)
        val received = track.receivedAt.size
        val lost = track.lostAt.sumOf { it[1] }.toInt()
        StreamStats(
            samplesPerSecond = (received * 1_000 / windowMs).toInt(),
            reportedHz = track.reportedHz,
            lossPercent = if (received + lost == 0) 0 else lost * 100 / (received + lost),
            lastSampleAgeMs = nowMs - track.lastAtMs,
        )
    }

    /** Usuwa dane modułu (np. po rozłączeniu). */
    @Synchronized
    fun forget(deviceId: String) {
        tracks.remove(deviceId)
    }

    private fun trim(track: Track, nowMs: Long) {
        while (track.receivedAt.isNotEmpty() && track.receivedAt.first() <= nowMs - windowMs) track.receivedAt.removeFirst()
        while (track.lostAt.isNotEmpty() && track.lostAt.first()[0] <= nowMs - windowMs) track.lostAt.removeFirst()
    }

    private companion object {
        const val MAX_COUNTED_GAP_US = 2_000_000L
    }
}
