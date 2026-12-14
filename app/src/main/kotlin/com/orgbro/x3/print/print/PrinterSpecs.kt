package com.orgbro.x3.print.print

import android.content.Context
import android.print.PrintAttributes
import android.print.PrinterCapabilitiesInfo
import android.print.PrinterId
import com.orgbro.print.core.HeadProfile
import com.orgbro.print.core.RollType

/**
 * The public print framework has no API for arbitrary custom printer attributes,
 * so `rollType` is exposed in the print panel as a selectable resolution entry
 * ("Rollo papel" / "Etiqueta sticker"). The print service reads the chosen
 * resolution id from the PrintJob attributes and maps it back to [RollType].
 */
object PrinterSpecs {

    const val RESOLUTION_ID_PAPER = "orgbro_roll_paper"
    const val RESOLUTION_ID_STICKER = "orgbro_sticker"

    const val DPI_X = 203
    const val DPI_Y = 203

    const val MEDIA_ID_50MM = "orgbro_media_50mm"
    const val MEDIA_ID_58MM = "orgbro_media_58mm"
    const val MEDIA_ID_80MM = "orgbro_media_80mm"

    const val WIDTH_50MM = 50.0
    const val WIDTH_58MM = 58.0
    const val WIDTH_80MM = 80.0

    val HEAD_58MM: HeadProfile = HeadProfile.X3_58MM
    val HEAD_80MM: HeadProfile = HeadProfile.X3_80MM

    fun rollTypeOf(resolutionId: String?): RollType = when (resolutionId) {
        RESOLUTION_ID_STICKER -> RollType.STICKER
        else -> RollType.PAPER
    }

    fun mediaWidthMm(mediaId: String?): Double = when (mediaId) {
        MEDIA_ID_50MM -> WIDTH_50MM
        MEDIA_ID_80MM -> WIDTH_80MM
        else -> WIDTH_58MM
    }

    fun headProfileFor(mediaWidthMm: Double): HeadProfile =
        if (mediaWidthMm > 65.0) HEAD_80MM else HEAD_58MM

    fun dotsFor(mediaId: String?): Int =
        headProfileFor(mediaWidthMm(mediaId)).dotsForMediaWidth(mediaWidthMm(mediaId))

    fun mediaSizes(context: Context): List<PrintAttributes.MediaSize> = listOf(
        PrintAttributes.MediaSize(
            MEDIA_ID_50MM, "50 mm",
            mmToMils(WIDTH_50MM), mediaHeightMils(WIDTH_50MM)
        ),
        PrintAttributes.MediaSize(
            MEDIA_ID_58MM, "58 mm",
            mmToMils(WIDTH_58MM), mediaHeightMils(WIDTH_58MM)
        ),
        PrintAttributes.MediaSize(
            MEDIA_ID_80MM, "80 mm",
            mmToMils(WIDTH_80MM), mediaHeightMils(WIDTH_80MM)
        )
    )

    private fun mediaHeightMils(widthMm: Double): Int = mmToMils(widthMm * 2.0)

    private fun mmToMils(mm: Double): Int = (mm * 1000.0 / 25.4).toInt()

    fun resolutionRollPaper(): PrintAttributes.Resolution =
        PrintAttributes.Resolution(
            RESOLUTION_ID_PAPER, "Rollo (papel térmico)", DPI_X, DPI_Y
        )

    fun resolutionSticker(): PrintAttributes.Resolution =
        PrintAttributes.Resolution(
            RESOLUTION_ID_STICKER, "Etiqueta (sticker)", DPI_X, DPI_Y
        )

    fun capabilities(
        context: Context,
        printerId: PrinterId
    ): PrinterCapabilitiesInfo {
        val sizes = mediaSizes(context)
        val builder = PrinterCapabilitiesInfo.Builder(printerId)
            .setMinMargins(PrintAttributes.Margins(0, 0, 0, 0))
            .setDuplexModes(PrintAttributes.DUPLEX_MODE_NONE, PrintAttributes.DUPLEX_MODE_NONE)
            .setColorModes(
                PrintAttributes.COLOR_MODE_MONOCHROME,
                PrintAttributes.COLOR_MODE_MONOCHROME
            )

        sizes.forEachIndexed { index, size ->
            builder.addMediaSize(size, index == 1)
        }

        builder.addResolution(resolutionRollPaper(), true)
        builder.addResolution(resolutionSticker(), false)

        return builder.build()
    }

    fun defaultAttributes(context: Context): PrintAttributes {
        val sizes = mediaSizes(context)
        return PrintAttributes.Builder()
            .setMediaSize(sizes[1])
            .setResolution(resolutionRollPaper())
            .setColorMode(PrintAttributes.COLOR_MODE_MONOCHROME)
            .setDuplexMode(PrintAttributes.DUPLEX_MODE_NONE)
            .setMinMargins(PrintAttributes.Margins(0, 0, 0, 0))
            .build()
    }
}
