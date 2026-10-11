package com.example.zpi_android.domain

interface IModule<D, S> {
    fun update(data: List<D>):S
    fun getState(): S
    fun reset():S
}
