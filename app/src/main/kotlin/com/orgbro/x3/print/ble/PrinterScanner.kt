package com.orgbro.x3.print.ble

import android.annotation.SuppressLint
import android.bluetooth.BluetoothDevice
import android.bluetooth.le.BluetoothLeScanner
import android.bluetooth.le.ScanCallback
import android.bluetooth.le.ScanFilter
import android.bluetooth.le.ScanResult
import android.bluetooth.le.ScanSettings
import android.content.Context
import android.os.ParcelUuid
import com.orgbro.print.core.BleUuids
import kotlinx.coroutines.channels.awaitClose
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.callbackFlow
import kotlinx.coroutines.flow.distinctUntilChangedBy

data class DiscoveredPrinter(
    val device: BluetoothDevice,
    val name: String?,
    val rssi: Int,
    val serviceUuids: List<String> = emptyList()
)

@SuppressLint("MissingPermission")
class PrinterScanner(context: Context) {

    private val scanner: BluetoothLeScanner? =
        context.getSystemService(BluetoothLeScanner::class.java)

    fun scanForPrinters(): Flow<DiscoveredPrinter> {
        val filter = ScanFilter.Builder()
            .setServiceUuid(ParcelUuid.fromString(BleUuids.PRINTER_SERVICE))
            .build()

        return scan(filters = listOf(filter))
    }

    fun scanAll(): Flow<DiscoveredPrinter> = scan(filters = emptyList())

    private fun scan(filters: List<ScanFilter>): Flow<DiscoveredPrinter> {
        val settings = ScanSettings.Builder()
            .setScanMode(ScanSettings.SCAN_MODE_LOW_LATENCY)
            .build()

        return callbackFlow {
            val leScanner = scanner
            if (leScanner == null) {
                close(IllegalStateException("BluetoothLeScanner no disponible"))
                return@callbackFlow
            }

            val callback = object : ScanCallback() {
                override fun onScanResult(callbackType: Int, result: ScanResult) {
                    trySend(
                        DiscoveredPrinter(
                            device = result.device,
                            name = result.scanRecord?.deviceName ?: result.device.name,
                            rssi = result.rssi,
                            serviceUuids = result.scanRecord?.serviceUuids
                                ?.map { it.toString().uppercase() }
                                .orEmpty()
                        )
                    )
                }

                override fun onScanFailed(errorCode: Int) {
                    close(IllegalStateException("BLE scan failed (code=$errorCode)"))
                }
            }

            leScanner.startScan(filters, settings, callback)
            awaitClose { runCatching { leScanner.stopScan(callback) } }
        }.distinctUntilChangedBy { it.device.address }
    }
}
