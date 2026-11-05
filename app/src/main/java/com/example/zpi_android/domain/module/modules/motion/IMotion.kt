package com.example.zpi_android.domain.module.modules.motion

import com.example.zpi_android.data.ImuData
import com.example.zpi_android.domain.module.IModule

interface IMotion : IModule<ImuData, MotionState>

data class MotionState(
    /** Last available motion estimate for each routed device; absent before its first sample. */
    val devices: Map<String, DeviceMotionState> = emptyMap(),
    val updatedDeviceIds: Set<String> = emptySet(),
)
