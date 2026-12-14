package com.orgbro.print.core

object BleUuids {
    const val PRINTER_SERVICE: String = "0000fff0-0000-1000-8000-00805f9b34fb"
    const val PRINTER_WRITE_CHAR: String = "0000fff2-0000-1000-8000-00805f9b34fb"

    const val NUS_SERVICE: String = "6e400001-b5a3-f393-e0a9-e50e24dcca9e"
    const val NUS_RX_CHAR: String = "6e400002-b5a3-f393-e0a9-e50e24dcca9e"

    val WRITE_CANDIDATES: List<String> = listOf(PRINTER_WRITE_CHAR, NUS_RX_CHAR)
}

object EscPos {
    val ESC_INIT: ByteArray = byteArrayOf(0x1B, 0x40)
    val GS_RASTER_CMD: ByteArray = byteArrayOf(0x1D, 0x76, 0x30, 0x00)
    val GS_CUT_FULL: ByteArray = byteArrayOf(0x1D, 0x56, 0x00)
    val GS_CUT_PARTIAL: ByteArray = byteArrayOf(0x1D, 0x56, 0x01)

    fun density(value: Int): ByteArray = byteArrayOf(0x12, value.coerceIn(0, 255).toByte())

    fun feed(lines: Int): ByteArray = byteArrayOf(0x1B, 0x64, lines.coerceIn(0, 255).toByte())

    fun rasterHeader(bytesPerRow: Int, rows: Int): ByteArray {
        require(bytesPerRow in 1..0xFFFF) { "bytesPerRow out of range: $bytesPerRow" }
        require(rows in 1..0xFFFF) { "rows out of range: $rows" }
        return GS_RASTER_CMD + byteArrayOf(
            (bytesPerRow and 0xFF).toByte(),
            ((bytesPerRow shr 8) and 0xFF).toByte(),
            (rows and 0xFF).toByte(),
            ((rows shr 8) and 0xFF).toByte()
        )
    }
}
