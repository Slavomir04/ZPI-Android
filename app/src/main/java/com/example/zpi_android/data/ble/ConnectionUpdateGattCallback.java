package com.example.zpi_android.data.ble;

import android.bluetooth.BluetoothGatt;
import android.bluetooth.BluetoothGattCallback;

/**
 * Passes on the connection interval that Android reports after every change of connection parameters, for
 * diagnostics. onConnectionUpdated is hidden in the SDK before 37.2 and public from it on, so it is declared
 * in Java, where it overrides the system method with either SDK; Kotlin would need override in only one case.
 */
public abstract class ConnectionUpdateGattCallback extends BluetoothGattCallback {
    /** @param interval time between connection events in units of 1.25 ms */
    public void onConnectionUpdated(BluetoothGatt gatt, int interval, int latency, int timeout, int status) {
        onConnectionIntervalChanged(gatt, interval * 1.25, status);
    }

    /** @param intervalMs time between connection events with the module in ms */
    protected abstract void onConnectionIntervalChanged(BluetoothGatt gatt, double intervalMs, int status);
}
