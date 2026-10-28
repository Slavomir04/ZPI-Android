package com.example.zpi_android.data.ble

import android.Manifest
import android.bluetooth.BluetoothAdapter
import android.bluetooth.BluetoothManager
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.content.pm.PackageManager
import dagger.hilt.android.qualifiers.ApplicationContext
import javax.inject.Inject
import javax.inject.Singleton
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

/** Uprawnienia potrzebne do skanowania i łączenia z modułami GIMU (Android 12+). */
object BluetoothPermissions {
    /** Uprawnienia przekazywane w systemowej prośbie o zgodę. */
    val REQUIRED: Array<String> = arrayOf(Manifest.permission.BLUETOOTH_SCAN, Manifest.permission.BLUETOOTH_CONNECT)
}

/**
 * Implementacja na Androidzie: stan adaptera + nasłuch systemowego `ACTION_STATE_CHANGED`.
 *
 * Od Androida 12 ten broadcast dociera tylko z uprawnieniem BLUETOOTH_CONNECT, dlatego ekran woła też
 * [refresh] przy każdym powrocie na pierwszy plan.
 */
@Singleton
class AndroidBluetoothStateMonitor @Inject constructor(
    @ApplicationContext private val context: Context,
) : IBluetoothStateMonitor {

    private val adapter: BluetoothAdapter? =
        if (context.packageManager.hasSystemFeature(PackageManager.FEATURE_BLUETOOTH_LE)) {
            context.getSystemService(BluetoothManager::class.java)?.adapter
        } else {
            null
        }

    private val _availability = MutableStateFlow(readState())
    override val availability: StateFlow<BluetoothAvailability> = _availability.asStateFlow()

    private val receiver = object : BroadcastReceiver() {
        override fun onReceive(context: Context, intent: Intent) {
            if (intent.action == BluetoothAdapter.ACTION_STATE_CHANGED) refresh()
        }
    }

    init {
        if (adapter != null) {
            // Broadcast systemowy – flaga NOT_EXPORTED nie blokuje go, a chroni przed cudzymi nadawcami.
            context.registerReceiver(receiver, IntentFilter(BluetoothAdapter.ACTION_STATE_CHANGED), Context.RECEIVER_NOT_EXPORTED)
        }
    }

    override fun hasPermissions(): Boolean =
        BluetoothPermissions.REQUIRED.all { context.checkSelfPermission(it) == PackageManager.PERMISSION_GRANTED }

    override fun refresh() {
        _availability.value = readState()
    }

    private fun readState(): BluetoothAvailability {
        val adapter = adapter ?: return BluetoothAvailability.UNSUPPORTED
        return when (adapter.state) {
            BluetoothAdapter.STATE_ON -> BluetoothAvailability.ON
            BluetoothAdapter.STATE_TURNING_ON -> BluetoothAvailability.TURNING_ON
            BluetoothAdapter.STATE_TURNING_OFF -> BluetoothAvailability.TURNING_OFF
            else -> BluetoothAvailability.OFF
        }
    }
}
