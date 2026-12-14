package com.orgbro.print.core

data class HeadProfile(
    val dpi: Int,
    val maxDotsWidth: Int
) {
    fun dotsForMediaWidth(mediaWidthMm: Double): Int {
        val dots = (mediaWidthMm * dpi / 25.4).toInt()
        return dots.coerceAtMost(maxDotsWidth)
    }

    companion object {
        val X3_58MM: HeadProfile = HeadProfile(dpi = 203, maxDotsWidth = 384)
        val X3_80MM: HeadProfile = HeadProfile(dpi = 203, maxDotsWidth = 576)
    }
}
