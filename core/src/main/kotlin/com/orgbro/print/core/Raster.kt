package com.orgbro.print.core

class GrayscaleImage(val width: Int, val height: Int, val pixels: IntArray) {
    init {
        require(width > 0 && height > 0) { "invalid dimensions ${width}x$height" }
        require(pixels.size == width * height) {
            "pixels size ${pixels.size} != ${width * height}"
        }
    }

    operator fun get(x: Int, y: Int): Int = pixels[y * width + x]
}

class MonoRaster(
    val widthDots: Int,
    val heightRows: Int,
    val bytesPerRow: Int,
    val data: ByteArray
) {
    init {
        require(data.size == bytesPerRow * heightRows) {
            "data size ${data.size} != ${bytesPerRow * heightRows}"
        }
    }
}

object Raster {

    fun bytesPerRow(widthDots: Int): Int = (widthDots + 7) / 8

    fun padWidthToByte(widthDots: Int): Int = bytesPerRow(widthDots) * 8

    fun toMono(image: GrayscaleImage, density: Int): MonoRaster {
        val bytesPerRow = bytesPerRow(image.width)
        val out = ByteArray(bytesPerRow * image.height)
        val threshold = density.coerceIn(0, 255)
        val error = FloatArray(image.width * image.height)

        for (y in 0 until image.height) {
            val rowOffset = y * image.width
            for (x in 0 until image.width) {
                val value = image.pixels[rowOffset + x] + error[rowOffset + x]
                val isBlack = value < threshold
                val quantized = if (isBlack) 0f else 255f
                val err = value - quantized

                if (x + 1 < image.width) {
                    error[rowOffset + x + 1] += err * 7f / 16f
                }
                if (y + 1 < image.height) {
                    val nextRow = rowOffset + image.width
                    if (x > 0) error[nextRow + x - 1] += err * 3f / 16f
                    error[nextRow + x] += err * 5f / 16f
                    if (x + 1 < image.width) error[nextRow + x + 1] += err * 1f / 16f
                }

                if (isBlack) {
                    out[y * bytesPerRow + x / 8] =
                        (out[y * bytesPerRow + x / 8].toInt() or (0x80 ushr (x % 8))).toByte()
                }
            }
        }

        return MonoRaster(
            widthDots = image.width,
            heightRows = image.height,
            bytesPerRow = bytesPerRow,
            data = out
        )
    }

    fun thresholdToMono(image: GrayscaleImage, density: Int): MonoRaster {
        val bytesPerRow = bytesPerRow(image.width)
        val out = ByteArray(bytesPerRow * image.height)
        val threshold = density.coerceIn(0, 255)
        for (y in 0 until image.height) {
            for (x in 0 until image.width) {
                if (image.pixels[y * image.width + x] < threshold) {
                    out[y * bytesPerRow + x / 8] =
                        (out[y * bytesPerRow + x / 8].toInt() or (0x80 ushr (x % 8))).toByte()
                }
            }
        }
        return MonoRaster(image.width, image.height, bytesPerRow, out)
    }

    fun rasterBytes(raster: MonoRaster): ByteArray =
        EscPos.rasterHeader(raster.bytesPerRow, raster.heightRows) + raster.data
}
