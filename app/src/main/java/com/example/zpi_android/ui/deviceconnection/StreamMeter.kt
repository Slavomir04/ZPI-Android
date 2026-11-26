package com.example.zpi_android.ui.deviceconnection

import com.example.zpi_android.data.ImuData

data class StreamStats(
    val samplesPerSecond: Int,
    val lastSampleAgeMs: Long,
)

// Liczy próbki na sekundę w oknie [windowMs] i czas od ostatniej próbki.
class StreamMeter(private val windowMs: Long = 1_000) {

    private class Track {
        val receivedAt = ArrayDeque<Long>()
        var lastAtMs = 0L
    }

    private val tracks = HashMap<String, Track>()

    @Synchronized
    fun record(sample: ImuData, nowMs: Long) {
        val track = tracks.getOrPut(sample.deviceId) { Track() }
        track.lastAtMs = nowMs
        track.receivedAt.addLast(nowMs)
        trim(track, nowMs)
    }

    @Synchronized
    fun snapshot(nowMs: Long): Map<String, StreamStats> = tracks.mapValues { (_, track) ->
        trim(track, nowMs)
        StreamStats(
            samplesPerSecond = (track.receivedAt.size * 1_000 / windowMs).toInt(),
            lastSampleAgeMs = nowMs - track.lastAtMs,
        )
    }

    @Synchronized
    fun forget(deviceId: String) {
        tracks.remove(deviceId)
    }

    private fun trim(track: Track, nowMs: Long) {
        while (track.receivedAt.isNotEmpty() && track.receivedAt.first() <= nowMs - windowMs) track.receivedAt.removeFirst()
    }
}
