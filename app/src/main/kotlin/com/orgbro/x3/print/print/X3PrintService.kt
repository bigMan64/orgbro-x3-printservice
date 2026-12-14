package com.orgbro.x3.print.print

import android.printservice.PrintJob
import android.printservice.PrintService
import android.printservice.PrinterDiscoverySession
import android.util.Log
import com.orgbro.x3.print.ble.X3BleTransport
import com.orgbro.x3.print.pairing.PrinterRegistry

class X3PrintService : PrintService() {

    private lateinit var transport: X3BleTransport
    private lateinit var processor: PrintJobProcessor

    override fun onCreate() {
        super.onCreate()
        Log.i(TAG, "onCreate")
        transport = X3BleTransport(this)
        processor = PrintJobProcessor(this, transport, ::onJobFinished)
    }

    override fun onDestroy() {
        Log.i(TAG, "onDestroy")
        super.onDestroy()
    }

    override fun onConnected() {
        super.onConnected()
        Log.i(TAG, "onConnected (el sistema ha enlazado el servicio)")
    }

    override fun onDisconnected() {
        Log.i(TAG, "onDisconnected")
        super.onDisconnected()
    }

    override fun onCreatePrinterDiscoverySession(): PrinterDiscoverySession {
        Log.i(TAG, "onCreatePrinterDiscoverySession")
        return X3DiscoverySession(this)
    }

    override fun onPrintJobQueued(job: PrintJob) {
        Log.i(TAG, "onPrintJobQueued: ${job.info.label} id=${job.id}")
        processor.enqueue(job)
    }

    override fun onRequestCancelPrintJob(job: PrintJob) {
        Log.i(TAG, "onRequestCancelPrintJob: id=${job.id}")
        processor.cancel(job)
    }

    private fun onJobFinished(job: PrintJob, ok: Boolean, error: String?) {
        Log.i(TAG, "onJobFinished ok=$ok error=$error")
        if (job.isCancelled()) return
        if (ok) {
            job.complete()
        } else {
            job.fail(error ?: "error de impresión")
        }
    }

    companion object {
        const val TAG = "ORGBRO_X3"
    }
}
