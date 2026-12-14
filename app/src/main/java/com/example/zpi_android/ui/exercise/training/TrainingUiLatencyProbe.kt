package com.example.zpi_android.ui.exercise.training

import android.os.SystemClock
import android.util.Log

/** Debug measurement from a training action callback to the first draw with its new screen state. */
internal class TrainingUiLatencyProbe {
    private var pendingAction: String? = null
    private var startedAtNs = 0L
    private var stageReadyToDraw = false

    fun mark(action: String) {
        pendingAction = action
        startedAtNs = SystemClock.elapsedRealtimeNanos()
        stageReadyToDraw = false
    }

    fun onStage(stage: TrainingStage) {
        stageReadyToDraw = when (pendingAction) {
            "start" -> stage == TrainingStage.COUNTDOWN || stage == TrainingStage.CALIBRATING
            "cancel" -> stage == TrainingStage.READY
            "finish" -> stage == TrainingStage.FINISHING_SET
            else -> false
        }
    }

    fun onDraw() {
        if (!stageReadyToDraw) return
        val action = pendingAction ?: return
        val elapsedNs = SystemClock.elapsedRealtimeNanos() - startedAtNs
        Log.i(TAG, "action=$action latency_ms=${elapsedNs / 1_000_000.0}")
        pendingAction = null
        stageReadyToDraw = false
    }

    companion object { const val TAG = "GimuUiLatency" }
}
