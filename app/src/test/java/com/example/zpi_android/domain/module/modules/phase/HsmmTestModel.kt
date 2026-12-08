package com.example.zpi_android.domain.module.modules.phase

import com.example.zpi_android.domain.module.modules.phase.impl.hmm.AccNormMode
import com.example.zpi_android.domain.module.modules.phase.impl.hmm.FeatureOperation
import com.example.zpi_android.domain.module.modules.phase.impl.hmm.HmmModelConfig
import com.example.zpi_android.domain.module.modules.phase.impl.hmm.ImuChannel
import com.example.zpi_android.domain.module.modules.phase.impl.hmm.ImuFeature
import com.example.zpi_android.domain.module.modules.phase.impl.hmm.ImuPreprocessing
import com.example.zpi_android.domain.module.modules.phase.impl.hmm.SparseTransition

internal fun testHsmmConfig(lag: Int = 7) = HmmModelConfig(
    formatVersion = HmmModelConfig.FORMAT_VERSION,
    preprocessing = ImuPreprocessing(0.05, AccNormMode.CALIBRATED, false, 21, 21),
    features = ImuChannel.entries.map { ImuFeature(it, FeatureOperation.VALUE) },
    classes = listOf(0, 1, 2, 3),
    initial = List(4) { 0.25 },
    lag = lag,
    tau = 1.0,
    sparseTransition = SparseTransition(
        rowOffsets = listOf(0, 4, 8, 12, 16),
        targets = List(16) { it % 4 },
        probabilities = List(16) { 0.25 },
    ),
)
