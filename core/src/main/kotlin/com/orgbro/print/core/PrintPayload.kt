package com.orgbro.print.core

enum class RollType { PAPER, STICKER }

data class Page(
    val raster: MonoRaster,
    val copies: Int = 1
)

data class PrintJobSpec(
    val pages: List<Page>,
    val order: List<Int> = pages.indices.toList(),
    val density: Int = DEFAULT_DENSITY,
    val rollType: RollType = RollType.PAPER
) {
    init {
        require(order.size == pages.size) { "order size ${order.size} != pages size ${pages.size}" }
        require(order.all { it in pages.indices }) { "order index out of range" }
    }

    companion object {
        const val DEFAULT_DENSITY: Int = 128
        const val DENSITY_MIN: Int = 0
        const val DENSITY_MAX: Int = 255
        const val COPIES_MAX: Int = 255
    }
}

object PrintPayloadBuilder {

    fun build(spec: PrintJobSpec): ByteArray {
        val payload = java.io.ByteArrayOutputStream()
        payload.write(EscPos.ESC_INIT)
        payload.write(EscPos.density(spec.density))

        for (index in spec.order) {
            val page = spec.pages[index]
            val rasterBytes = Raster.rasterBytes(page.raster)
            repeat(page.copies.coerceIn(1, PrintJobSpec.COPIES_MAX)) {
                payload.write(rasterBytes)
                payload.write(EscPos.feed(3))
            }
        }

        if (spec.rollType == RollType.PAPER) {
            payload.write(EscPos.GS_CUT_PARTIAL)
        }

        return payload.toByteArray()
    }
}

object Chunker {

    const val ATT_HEADER_BYTES: Int = 3

    fun chunk(payload: ByteArray, mtu: Int): List<ByteArray> {
        val chunkSize = (mtu - ATT_HEADER_BYTES).coerceIn(20, 512)
        if (payload.isEmpty()) return emptyList()
        val chunks = ArrayList<ByteArray>((payload.size + chunkSize - 1) / chunkSize)
        var offset = 0
        while (offset < payload.size) {
            val end = minOf(offset + chunkSize, payload.size)
            chunks.add(payload.copyOfRange(offset, end))
            offset = end
        }
        return chunks
    }
}
