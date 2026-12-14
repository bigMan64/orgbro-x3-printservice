package com.orgbro.x3.print.print

import android.content.Context
import android.graphics.Bitmap
import android.graphics.Color
import android.graphics.pdf.PdfRenderer
import android.os.ParcelFileDescriptor
import android.printservice.PrintJob
import com.orgbro.print.core.Chunker
import com.orgbro.print.core.GrayscaleImage
import com.orgbro.print.core.Page
import com.orgbro.print.core.PrintJobSpec
import com.orgbro.print.core.PrintPayloadBuilder
import com.orgbro.print.core.Raster
import com.orgbro.x3.print.ble.X3BleTransport
import com.orgbro.x3.print.pairing.PrinterRegistry
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch

class PrintJobProcessor(
    private val context: Context,
    private val transport: X3BleTransport,
    private val onFinished: (PrintJob, Boolean, String?) -> Unit
) {

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private val running = HashMap<String, Job>()
    private val registry = PrinterRegistry(context)

    fun enqueue(job: PrintJob) {
        val key = job.id.toString()
        if (running.containsKey(key)) return
        running[key] = scope.launch {
            var ok = false
            var error: String? = null
            try {
                process(job)
                ok = true
            } catch (e: CancellationException) {
                error = "cancelado"
            } catch (e: Exception) {
                error = e.message ?: e.javaClass.simpleName
                android.util.Log.e(TAG, "proceso falló: $error", e)
            }
            android.util.Log.i(TAG, "job terminado ok=$ok error=$error")
            running.remove(key)
            onFinished(job, ok, error)
        }
    }

    fun cancel(job: PrintJob) {
        running.remove(job.id.toString())?.cancel()
    }

    private suspend fun process(job: PrintJob) {
        android.util.Log.i(TAG, "procesando job ${job.id}: start()")
        if (!job.start()) {
            throw IllegalStateException("job could not be started")
        }
        val attributes = job.info.attributes
        val rollType = PrinterSpecs.rollTypeOf(attributes?.resolution?.id)
        val mediaId = attributes?.mediaSize?.id
        val dotsWidth = PrinterSpecs.dotsFor(mediaId)
        val density = PrinterRegistry.loadDensity(context)
        android.util.Log.i(
            TAG,
            "job iniciado; resolution=${attributes?.resolution?.id} media=${attributes?.mediaSize?.id} copies=${job.info.copies} dots=$dotsWidth density=$density"
        )

        val document = job.document.getData()
            ?: throw IllegalStateException("job document is unavailable")
        val pages: List<GrayscaleImage> =
            document.use { fd -> decodeDocument(fd, dotsWidth) }

        val copies = job.info.copies.coerceAtLeast(1)
        val spec = PrintJobSpec(
            pages = pages.map { page -> Page(Raster.toMono(page, density), copies) },
            order = pages.indices.toList(),
            density = density,
            rollType = rollType
        )

        val payload = PrintPayloadBuilder.build(spec)

        val device = registry.resolveDevice()
            ?: throw IllegalStateException("no hay impresora asociada")

        job.setProgress(0.1f)
        val connection = transport.connect(device)
        try {
            job.setProgress(0.3f)
            val chunks = Chunker.chunk(payload, mtu = connection.mtu)
            val total = chunks.size
            val step = (total / 50).coerceAtLeast(1)
            chunks.forEachIndexed { index, chunk ->
                transport.writeChunks(connection, listOf(chunk))
                if ((index + 1) % step == 0 || index + 1 == total) {
                    job.setProgress(0.3f + 0.65f * (index + 1) / total)
                }
            }
        } finally {
            transport.disconnect(connection)
        }
        job.setProgress(1.0f)
    }

    private fun decodeDocument(fd: ParcelFileDescriptor, dotsWidth: Int): List<GrayscaleImage> {
        val bytes = ParcelFileDescriptor.AutoCloseInputStream(fd).use { it.readBytes() }

        return if (looksLikePdf(bytes)) {
            renderPdf(bytes, dotsWidth)
        } else {
            val bitmap = android.graphics.BitmapFactory.decodeByteArray(bytes, 0, bytes.size)
                ?: throw IllegalArgumentException("documento no reconocido (no es PDF ni imagen)")
            val scaled = scaleBitmap(bitmap, dotsWidth)
            val image = toGrayscale(scaled)
            if (scaled !== bitmap) scaled.recycle()
            bitmap.recycle()
            listOf(image)
        }
    }

    private fun looksLikePdf(bytes: ByteArray): Boolean =
        bytes.size > 4 && bytes[0] == '%'.code.toByte() && bytes[1] == 'P'.code.toByte() &&
            bytes[2] == 'D'.code.toByte() && bytes[3] == 'F'.code.toByte()

    private fun renderPdf(bytes: ByteArray, dotsWidth: Int): List<GrayscaleImage> {
        val images = ArrayList<GrayscaleImage>()
        val tempPdf = java.io.File.createTempFile("print-job", ".pdf", context.cacheDir)
        tempPdf.writeBytes(bytes)
        val pfd = ParcelFileDescriptor.open(tempPdf, ParcelFileDescriptor.MODE_READ_ONLY)
        pfd.use {
            PdfRenderer(pfd).use { renderer ->
                for (pageIndex in 0 until renderer.pageCount) {
                    renderer.openPage(pageIndex).use { page ->
                        val scale = dotsWidth.toFloat() / page.width
                        val scaledHeight = (page.height * scale).toInt().coerceAtLeast(1)
                        val bitmap = Bitmap.createBitmap(dotsWidth, scaledHeight, Bitmap.Config.ARGB_8888)
                        bitmap.eraseColor(Color.WHITE)
                        page.render(bitmap, null, null, PdfRenderer.Page.RENDER_MODE_FOR_PRINT)
                        images.add(toGrayscale(bitmap))
                        bitmap.recycle()
                    }
                }
            }
        }
        tempPdf.delete()
        if (images.isEmpty()) throw IllegalArgumentException("PDF sin páginas")
        return images
    }

    private fun scaleBitmap(source: Bitmap, targetWidth: Int): Bitmap {
        if (source.width == targetWidth) return source
        val targetHeight = (source.height.toLong() * targetWidth / source.width).toInt().coerceAtLeast(1)
        return Bitmap.createScaledBitmap(source, targetWidth, targetHeight, true)
    }

    companion object {
        private const val TAG = "ORGBRO_X3"
    }

    private fun toGrayscale(bitmap: Bitmap): GrayscaleImage {
        val width = bitmap.width
        val height = bitmap.height
        val pixels = IntArray(width * height)
        bitmap.getPixels(pixels, 0, width, 0, 0, width, height)
        val gray = IntArray(width * height)
        for (i in gray.indices) {
            val c = pixels[i]
            gray[i] = (Color.red(c) * 299 + Color.green(c) * 587 + Color.blue(c) * 114) / 1000
        }
        return GrayscaleImage(width, height, gray)
    }
}
