package com.liquidstation.widget

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.BitmapRegionDecoder
import android.graphics.Color
import android.graphics.Rect
import kotlin.math.*

// NASA/GSFC/Arizona State University, LROC WAC normalized albedo, CGI Moon Kit.
// https://science.nasa.gov/svs/cgi-moon-kit/ — 0° longitude lies at the map center.
internal object LunarSurface {
    @Suppress("DEPRECATION")
    private fun nearSide(context: Context): Bitmap = context.assets.open("lroc_color_2k.jpg").use { input ->
        val decoder = requireNotNull(BitmapRegionDecoder.newInstance(input, false))
        try {
            val quarter = decoder.width / 4
            val options = BitmapFactory.Options().apply {
                inSampleSize = 2
                inPreferredConfig = Bitmap.Config.RGB_565
            }
            requireNotNull(decoder.decodeRegion(Rect(quarter, 0, quarter * 3, decoder.height), options))
        } finally {
            decoder.recycle()
        }
    }

    fun paint(context: Context, output: Bitmap, phase: Double) {
        val map = nearSide(context)
        try {
            val radius = min(output.width, output.height) * .435
            val lightX = sin(phase)
            val lightZ = -cos(phase)
            val row = IntArray(output.width)
            for (y in 0 until output.height) {
                val dy = (y + .5 - output.height * .5) / radius
                if (abs(dy) >= 1) continue
                val latitude = ((asin(dy) / PI + .5) * (map.height - 1)).roundToInt()
                val dxMax = sqrt(1 - dy * dy)
                val start = ceil(output.width * .5 - radius * dxMax - .5).toInt()
                val end = output.width - start
                for (x in start until end) {
                    val dx = (x + .5 - output.width * .5) / radius
                    val dz = sqrt(max(0.0, dxMax * dxMax - dx * dx))
                    val longitude = ((atan2(dx, dz) / PI + .5) * (map.width - 1)).roundToInt()
                    val reflectance = Color.green(map.getPixel(longitude, latitude))
                    // The same terrain remains visible under cool earthshine beyond the terminator.
                    val sunlight = sqrt(max(0.0, dx * lightX + dz * lightZ))
                    val intensity = (.24 + .76 * sunlight) * (.81 + .19 * dz)
                    val value = ((reflectance * 1.34 - 27) * intensity).roundToInt().coerceIn(0, 255)
                    row[x] = Color.rgb(value, min(255, value + 6), min(255, value + 16))
                }
                if (end > start) output.setPixels(row, start, row.size, start, y, end - start, 1)
            }
        } finally {
            map.recycle()
        }
    }
}
