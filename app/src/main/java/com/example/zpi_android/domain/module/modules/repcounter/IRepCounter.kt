package com.example.zpi_android.domain.module.modules.repcounter

import com.example.zpi_android.data.ImuData
import com.example.zpi_android.domain.module.IModule

interface IRepCounter : IModule<ImuData, RepCounterState> {
    fun setZeroRepCounter()
}