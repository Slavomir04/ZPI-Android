package com.example.zpi_android.domain.module

interface IModule<D, S> {
    fun onStart() {}

    fun onClose() {}

    /**
     * Update module with new data, update state
     * @return new state
     */
    fun update(data: List<D>):S

    /**
     * @return actual state
     */
    fun getState(): S

    /**
     * Reset module state
     * @return new state
     */
    fun reset():S
}
