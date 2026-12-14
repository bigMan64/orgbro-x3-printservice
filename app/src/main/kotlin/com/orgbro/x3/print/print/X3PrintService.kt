package com.orgbro.x3.print.print

import android.printservice.PrintJob
import android.printservice.PrintService
import android.printservice.PrinterDiscoverySession
import com.orgbro.x3.print.ble.X3BleTransport

class X3PrintService : PrintService() {

    private lateinit var transport: X3BleTransport
    private lateinit var processor: PrintJobProcessor

    override fun onCreate() {
        super.onCreate()
        transport = X3BleTransport(this)
        processor = PrintJobProcessor(this, transport, ::onJobFinished)
    }

    override fun onCreatePrinterDiscoverySession(): PrinterDiscoverySession =
        X3DiscoverySession(this)

    override fun onPrintJobQueued(job: PrintJob) {
        processor.enqueue(job)
    }

    override fun onRequestCancelPrintJob(job: PrintJob) {
        processor.cancel(job)
    }

    private fun onJobFinished(job: PrintJob, ok: Boolean, error: String?) {
        if (job.isCancelled()) return
        if (ok) {
            job.complete()
        } else {
            job.fail(error ?: "error de impresión")
        }
    }
}
