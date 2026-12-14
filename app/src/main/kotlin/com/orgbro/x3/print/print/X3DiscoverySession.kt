package com.orgbro.x3.print.print

import android.app.PendingIntent
import android.bluetooth.BluetoothDevice
import android.content.Intent
import android.print.PrinterId
import android.print.PrinterInfo
import android.printservice.PrintService
import android.printservice.PrinterDiscoverySession
import android.util.Log
import com.orgbro.x3.print.pairing.PairingActivity
import com.orgbro.x3.print.pairing.PrinterRegistry
import com.orgbro.x3.print.R

class X3DiscoverySession(
    private val service: PrintService
) : PrinterDiscoverySession() {

    private val registry = PrinterRegistry(service)

    override fun onStartPrinterDiscovery(priorityList: List<PrinterId>) {
        Log.i(TAG, "onStartPrinterDiscovery (prioridad=${priorityList.size})")
        try {
            trackedPrinter()?.let {
                Log.i(TAG, "añadiendo impresora: ${it.name} estado=${it.status}")
                addPrinters(listOf(it))
            } ?: Log.w(TAG, "trackedPrinter() devolvió null")
        } catch (e: Exception) {
            Log.e(TAG, "excepción en onStartPrinterDiscovery", e)
            throw e
        }
    }

    override fun onStopPrinterDiscovery() {
        // no background discovery to stop
    }

    override fun onValidatePrinters(printerIds: List<PrinterId>) {
        Log.i(TAG, "onValidatePrinters (${printerIds.size})")
        val tracked = trackedPrinter()
        if (tracked != null && printerIds.any { it == tracked.id }) {
            addPrinters(listOf(tracked))
        }
    }

    override fun onStartPrinterStateTracking(printerId: PrinterId) {
        val tracked = trackedPrinter()
        if (tracked != null && tracked.id == printerId) {
            addPrinters(listOf(tracked))
        }
    }

    override fun onStopPrinterStateTracking(printerId: PrinterId) {
        // nothing to track
    }

    override fun onDestroy() {
        // nothing to release
    }

    private fun trackedPrinter(): PrinterInfo? {
        val printerId = service.generatePrinterId(PRINTER_LOCAL_ID)
        val device = registry.resolveDevice()

        return if (device != null) {
            printerFor(printerId, device, PrinterInfo.STATUS_IDLE)
        } else {
            notPairedPrinter(printerId)
        }
    }

    private fun printerFor(
        printerId: PrinterId,
        device: BluetoothDevice,
        status: Int
    ): PrinterInfo {
        val builder = PrinterInfo.Builder(
            printerId,
            device.name ?: service.getString(R.string.printer_name),
            status
        ).setDescription(service.getString(R.string.printer_description))

        if (status == PrinterInfo.STATUS_IDLE) {
            builder.setCapabilities(PrinterSpecs.capabilities(service, printerId))
        }
        return builder.build()
    }

    private fun notPairedPrinter(printerId: PrinterId): PrinterInfo {
        val intent = PendingIntent.getActivity(
            service,
            0,
            Intent(service, PairingActivity::class.java),
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT
        )
        return PrinterInfo.Builder(
            printerId,
            service.getString(R.string.printer_name),
            PrinterInfo.STATUS_UNAVAILABLE
        )
            .setDescription(service.getString(R.string.printer_description))
            .setInfoIntent(intent)
            .build()
    }

    companion object {
        const val TAG = "ORGBRO_X3"
        const val PRINTER_LOCAL_ID = "orgbro_x3_ble"
    }
}
