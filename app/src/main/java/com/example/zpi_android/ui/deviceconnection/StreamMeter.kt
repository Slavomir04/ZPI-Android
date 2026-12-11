package com.example.zpi_android.ui.deviceconnection

import com.example.zpi_android.data.ImuData

data class StreamStats(
    /** BLE notifications from the module; the firmware sends one every 15 ms. */
    val framesPerSecond: Int,
    /** IMU readings in them; one frame carries all readings collected since the previous one. */
    val samplesPerSecond: Int,
    val lastSampleAgeMs: Long,
)

/**
 * Counts frames and samples per second in [windowMs] and the time since the last sample.
 * Samples of one frame share its reception time, so a new reception time starts a new frame.
 */
class StreamMeter(private val windowMs: Long = 1_000) {

    private class Track {
        val samplesAt = ArrayDeque<Long>()
        val framesAt = ArrayDeque<Long>()
        var lastFrameReceptionUs: Long? = null
        var lastAtMs = 0L
    }

    private val tracks = HashMap<String, Track>()

    @Synchronized
    fun record(sample: ImuData, nowMs: Long) {
        val track = tracks.getOrPut(sample.deviceId) { Track() }
        track.lastAtMs = nowMs
        track.samplesAt.addLast(nowMs)
        if (sample.receptionTimestampUs != track.lastFrameReceptionUs) {
            track.lastFrameReceptionUs = sample.receptionTimestampUs
            track.framesAt.addLast(nowMs)
        }
        trim(track, nowMs)
    }

    @Synchronized
    fun snapshot(nowMs: Long): Map<String, StreamStats> = tracks.mapValues { (_, track) ->
        trim(track, nowMs)
        StreamStats(
            framesPerSecond = (track.framesAt.size * 1_000 / windowMs).toInt(),
            samplesPerSecond = (track.samplesAt.size * 1_000 / windowMs).toInt(),
            lastSampleAgeMs = nowMs - track.lastAtMs,
        )
    }

    @Synchronized
    fun forget(deviceId: String) {
        tracks.remove(deviceId)
    }

    private fun trim(track: Track, nowMs: Long) {
        for (times in listOf(track.samplesAt, track.framesAt)) {
            while (times.isNotEmpty() && times.first() <= nowMs - windowMs) times.removeFirst()
        }
    }
}
