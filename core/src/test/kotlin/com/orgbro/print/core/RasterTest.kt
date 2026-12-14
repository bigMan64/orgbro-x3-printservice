package com.orgbro.print.core

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

class RasterTest {

    private fun gray(width: Int, height: Int, value: Int) =
        GrayscaleImage(width, height, IntArray(width * height) { value })

    @Test
    fun packsRowsToByteBoundary() {
        val raster = Raster.toMono(gray(10, 2, 0), density = 128)
        assertEquals(2, raster.bytesPerRow)
        assertEquals(16, raster.widthDots + (raster.bytesPerRow * 8 - raster.widthDots))
        assertEquals(raster.bytesPerRow * raster.heightRows, raster.data.size)
    }

    @Test
    fun blackBelowThresholdAndWhiteAbove() {
        val pixels = intArrayOf(0, 255)
        val raster = Raster.thresholdToMono(GrayscaleImage(2, 1, pixels), density = 128)
        assertEquals(0b10000000, raster.data[0].toInt() and 0xFF)
    }

    @Test
    fun ditheringSpreadsErrorOnMidGray() {
        val raster = Raster.toMono(gray(64, 64, 127), density = 128)
        val setBits = raster.data.sumOf { Integer.bitCount(it.toInt() and 0xFF) }
        val totalBits = raster.bytesPerRow * raster.heightRows * 8
        val ratio = setBits.toDouble() / totalBits
        assertTrue(ratio in 0.35..0.65, "expected ~50% black, got $ratio")
    }

    @Test
    fun thresholdModeMatchesBackendSemantics() {
        val pixels = intArrayOf(100, 200)
        val raster = Raster.thresholdToMono(GrayscaleImage(2, 1, pixels), density = 128)
        assertEquals(0b10000000, raster.data[0].toInt() and 0xFF)
    }

    @Test
    fun rasterBytesHeaderEncodesDimensions() {
        val raster = Raster.toMono(gray(384, 2, 0), density = 128)
        val bytes = Raster.rasterBytes(raster)
        assertEquals(0x1D, bytes[0].toInt() and 0xFF)
        assertEquals(0x76, bytes[1].toInt() and 0xFF)
        assertEquals(0x30, bytes[2].toInt() and 0xFF)
        assertEquals(0x00, bytes[3].toInt() and 0xFF)
        assertEquals(48, bytes[4].toInt() and 0xFF)
        assertEquals(0, bytes[5].toInt() and 0xFF)
        assertEquals(2, bytes[6].toInt() and 0xFF)
        assertEquals(0, bytes[7].toInt() and 0xFF)
        assertEquals(8 + raster.data.size, bytes.size)
    }
}

class PrintPayloadTest {

    private fun tinyPage(copies: Int = 1): Page {
        val raster = Raster.toMono(GrayscaleImage(8, 1, IntArray(8) { 0 }), density = 128)
        return Page(raster, copies)
    }

    @Test
    fun payloadStartsWithInitAndDensity() {
        val payload = PrintPayloadBuilder.build(PrintJobSpec(listOf(tinyPage()), density = 200))
        assertEquals(0x1B, payload[0].toInt() and 0xFF)
        assertEquals(0x40, payload[1].toInt() and 0xFF)
        assertEquals(0x12, payload[2].toInt() and 0xFF)
        assertEquals(200, payload[3].toInt() and 0xFF)
    }

    @Test
    fun orderAndCopiesAreRespected() {
        val pages = listOf(tinyPage(), tinyPage())
        val spec = PrintJobSpec(pages, order = listOf(1, 0), density = 128)
        val payload = PrintPayloadBuilder.build(spec)
        val feedCount = payload.count { (it.toInt() and 0xFF) == 0x64 }
        assertEquals(2, feedCount)
    }

    @Test
    fun paperAddsCutStickerDoesNot() {
        val paperPayload = PrintPayloadBuilder.build(
            PrintJobSpec(listOf(tinyPage()), rollType = RollType.PAPER)
        )
        val stickerPayload = PrintPayloadBuilder.build(
            PrintJobSpec(listOf(tinyPage()), rollType = RollType.STICKER)
        )
        assertTrue(paperPayload.size > stickerPayload.size)
        val lastThree = paperPayload.copyOfRange(paperPayload.size - 3, paperPayload.size)
        assertEquals(0x1D, lastThree[0].toInt() and 0xFF)
        assertEquals(0x56, lastThree[1].toInt() and 0xFF)
        assertEquals(0x01, lastThree[2].toInt() and 0xFF)
    }

    @Test
    fun densityIsCoercedToValidRange() {
        val payload = PrintPayloadBuilder.build(PrintJobSpec(listOf(tinyPage()), density = 999))
        assertEquals(255, payload[3].toInt() and 0xFF)
    }
}

class ChunkerTest {

    @Test
    fun splitsByMtu() {
        val payload = ByteArray(1000) { (it % 255).toByte() }
        val chunks = Chunker.chunk(payload, mtu = 247)
        assertEquals(Chunker.chunk(payload, 247).size, chunks.size)
        assertTrue(chunks.all { it.size <= 244 })
        assertEquals(1000, chunks.sumOf { it.size })
        val reassembled = chunks.reduce { acc, bytes -> acc + bytes }
        assertTrue(payload.contentEquals(reassembled))
    }

    @Test
    fun smallMtuIsClampedToMinimum() {
        val chunks = Chunker.chunk(ByteArray(100), mtu = 10)
        assertTrue(chunks.all { it.size <= 20 })
    }

    @Test
    fun emptyPayloadYieldsNoChunks() {
        assertTrue(Chunker.chunk(ByteArray(0), mtu = 247).isEmpty())
    }
}
