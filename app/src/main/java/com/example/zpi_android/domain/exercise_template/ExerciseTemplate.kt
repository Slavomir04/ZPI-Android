package com.example.zpi_android.domain.exercise

import com.example.zpi_android.domain.device.Device
import kotlin.time.Instant

data class ExerciseTemplate(
    val id: String,
    val userId: String? = null,
    val name: String,
    val description: String? = null,
    val minAppVersion: Int? = null,
    val sequenceJson: List<ExerciseStep>,
    val requiredDevices: List<Device> = emptyList(),
    val createdAt: Instant,
    val updatedAt: Instant = createdAt,
    val deletedAt: Instant? = null,
)
