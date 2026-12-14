package com.orgbro.x3.print.pairing

import android.bluetooth.BluetoothAdapter
import android.bluetooth.BluetoothDevice
import android.bluetooth.BluetoothManager
import android.content.Context
import android.companion.AssociationInfo
import android.companion.CompanionDeviceManager
import android.util.Log

class PrinterRegistry(private val context: Context) {

    private val prefs by lazy {
        context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
    }

    private val cdm: CompanionDeviceManager? by lazy {
        context.getSystemService(CompanionDeviceManager::class.java)
    }

    fun isAssociated(): Boolean = resolveDevice() != null

    fun resolveDevice(): BluetoothDevice? {
        val fromCdm = resolveCdmDevice()
        if (fromCdm != null) return fromCdm
        return resolveManualDevice()
    }

    fun resolveCdmDevice(): BluetoothDevice? {
        val manager = cdm ?: return null
        val associations: List<AssociationInfo> = manager.myAssociations
        val preferredId = prefs.getInt(KEY_ASSOCIATION_ID, -1)
        val association = associations.firstOrNull { it.id == preferredId }
            ?: associations.firstOrNull { it.deviceMacAddress != null }
            ?: return null

        association.associatedDevice?.bluetoothDevice?.let { return it }

        val mac = association.deviceMacAddress ?: return null
        val adapter = bluetoothAdapter() ?: return null
        return adapter.getRemoteDevice(mac.toString().uppercase())
    }

    fun resolveManualDevice(): BluetoothDevice? {
        val mac = prefs.getString(KEY_MANUAL_MAC, null) ?: return null
        val device = bluetoothAdapter()?.getRemoteDevice(mac)
        Log.i(TAG, "resolveManualDevice: $mac -> $device")
        return device
    }

    fun saveAssociation(association: AssociationInfo) {
        prefs.edit()
            .putInt(KEY_ASSOCIATION_ID, association.id)
            .putString(KEY_MANUAL_MAC, null)
            .apply()
        Log.i(TAG, "asociación CDM guardada: id=${association.id}")
    }

    fun saveManualDevice(device: BluetoothDevice) {
        prefs.edit()
            .putString(KEY_MANUAL_MAC, device.address)
            .apply()
        Log.i(TAG, "dispositivo manual guardado: ${device.address}")
    }

    fun clearAssociation() {
        prefs.edit()
            .remove(KEY_ASSOCIATION_ID)
            .remove(KEY_MANUAL_MAC)
            .apply()
    }

    fun associations(): List<AssociationInfo> = cdm?.myAssociations.orEmpty()

    fun bluetoothAdapter(): BluetoothAdapter? {
        val manager = context.getSystemService(BluetoothManager::class.java)
        return manager?.adapter
    }

    companion object {
        private const val TAG = "ORGBRO_X3"
        private const val PREFS_NAME = "orgbro_x3_printer"
        private const val KEY_ASSOCIATION_ID = "association_id"
        private const val KEY_MANUAL_MAC = "manual_mac"
        private const val KEY_DENSITY = "density"

        fun loadDensity(context: Context): Int =
            context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
                .getInt(KEY_DENSITY, PrintSettings.DEFAULT_DENSITY)

        fun saveDensity(context: Context, density: Int) {
            context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
                .edit()
                .putInt(KEY_DENSITY, density.coerceIn(0, 255))
                .apply()
        }
    }
}

object PrintSettings {
    const val DEFAULT_DENSITY: Int = 128
    const val DENSITY_MIN: Int = 0
    const val DENSITY_MAX: Int = 255
}
