package com.liquidstation.widget

import android.content.Context
import android.graphics.*
import java.time.Instant
import kotlin.math.*
import kotlin.random.Random

// Mean synodic month, anchored to the 2001-01-24 new moon (NASA phase tables).
internal class MoonPhase(private val cycle: Double) {
    val angle = cycle * 2 * PI
    val illumination = (50 * (1 - cos(angle))).roundToInt()
    val name = listOf("New moon", "Waxing crescent", "First quarter", "Waxing gibbous",
        "Full moon", "Waning gibbous", "Last quarter", "Waning crescent")[(cycle * 8).roundToInt() % 8]
    val next: String get() {
        val quarter = (cycle * 4).toInt() + 1
        val days = ((quarter / 4.0 - cycle) * PERIOD).roundToInt()
        val label = listOf("New", "First qtr", "Full", "Last qtr")[quarter % 4]
        return "$label · " + if (days == 0) "today" else "~${days}d"
    }

    companion object {
        private const val PERIOD = 29.53059
        fun today(now: Instant = Instant.now()): MoonPhase {
            val epoch = Instant.parse("2001-01-24T13:07:00Z")
            val cycles = (now.epochSecond - epoch.epochSecond) / (PERIOD * 86400)
            return MoonPhase(cycles - floor(cycles))
        }
    }
}

// One short-lived canvas per host size. Use isotropic coordinates even on rectangular hosts.
internal class FaceArt(private val context: Context, private val bitmap: Bitmap) {
    private val canvas = Canvas(bitmap)
    private val p = ink(context)
    private val coral = 0xFFFFB6D3.toInt()
    private val ice = 0xFFF4FAFF.toInt()
    private val lagoon = 0xFF379AC8.toInt()
    private val scale = min(bitmap.width, bitmap.height) / 200f
    private val halfWidth = bitmap.width / (2 * scale)

    init {
        canvas.translate(bitmap.width / 2f, bitmap.height / 2f)
        canvas.scale(scale, scale)
    }

    private fun circle(radius: Float, color: Int, x: Float = 0f, y: Float = 0f) {
        p.color = color
        canvas.drawCircle(x, y, radius, p)
    }

    private fun ring(radius: Float, width: Float, color: Int) {
        p.style = Paint.Style.STROKE
        p.strokeWidth = width
        circle(radius, color)
        p.style = Paint.Style.FILL
    }

    private fun gradient(radius: Float, vararg colors: Int) {
        p.shader = RadialGradient(0f, 0f, radius, colors, null, Shader.TileMode.CLAMP)
        circle(radius, Color.WHITE)
        p.shader = null
    }

    fun bloom(index: Int) {
        val palette = arrayOf(
            intArrayOf(0xFFFDF5EA.toInt(), 0xFFFFCEE2.toInt(), 0xFFF687B6.toInt()),
            intArrayOf(ice, AQUA, 0xFF3374FF.toInt()),
            intArrayOf(ice, 0xFFB2FFE5.toInt(), 0xFF00AD97.toInt()),
            intArrayOf(ice, 0xFFF4AFFF.toInt(), 0xFF9145FA.toInt()),
            intArrayOf(ice, AMBER, 0xFFFF6931.toInt()),
            intArrayOf(ice, 0xFFE9F4FF.toInt(), 0xFF7090AF.toInt())
        )[index]
        val count = intArrayOf(12, 8, 16, 10, 14, 6)[index]
        gradient(99f, 0x60FAF5FF, 0x334DCCFA, 0x00CCF8FF)
        val petal = Path().apply {
            val side = 190f / count
            moveTo(0f, -7f)
            cubicTo(-side, -32f, -side * 1.7f, -84f, 0f, -95f)
            cubicTo(side * 1.7f, -86f, side, -30f, 0f, -7f)
        }
        p.shader = LinearGradient(0f, -8f, 0f, -95f, palette, null, Shader.TileMode.CLAMP)
        repeat(2) { layer ->
            canvas.save()
            if (layer == 1) {
                canvas.scale(.63f, .63f)
                canvas.rotate(180f / count)
            }
            repeat(count) {
                p.color = Color.WHITE
                p.alpha = if (layer == 0) 231 else 205
                canvas.drawPath(petal, p)
                val shader = p.shader
                p.shader = null
                p.color = 0xA6FFFFFF.toInt()
                p.style = Paint.Style.STROKE
                p.strokeWidth = 1.2f
                canvas.drawPath(petal, p)
                p.style = Paint.Style.FILL
                p.shader = shader
                canvas.rotate(360f / count)
            }
            canvas.restore()
        }
        p.shader = null
        gradient(21f, ice, 0xFFC582AB.toInt(), palette.first())
        repeat(12) {
            circle(1.65f, AMBER, 0f, -12f)
            canvas.rotate(30f)
        }
        circle(5f, palette.last())
    }

    fun matrix(value: Int, week: Boolean) {
        // One bit per lamp, five columns by seven rows.
        val digits = arrayOf(
            intArrayOf(14,17,19,21,25,17,14), intArrayOf(4,12,4,4,4,4,14),
            intArrayOf(14,17,1,2,4,8,31), intArrayOf(30,1,1,14,1,1,30),
            intArrayOf(2,6,10,18,31,2,2), intArrayOf(31,16,16,30,1,1,30),
            intArrayOf(14,16,16,30,17,17,14), intArrayOf(31,1,2,4,8,8,8),
            intArrayOf(14,17,17,14,17,17,14), intArrayOf(14,17,17,15,1,1,14)
        )
        val step = min(24f, halfWidth / 6.1f)
        for (i in 0..1) {
            val glyph = digits[if (i == 0) value / 10 else value % 10]
            for (row in 0..6) for (col in 0..4) {
                val on = glyph[row] and (16 shr col) != 0
                val x = (i * 6 + col - 5) * step
                val y = (row - 3) * step
                if (on) circle(step * .46f, 0x904679A1.toInt(), x, y + 1.6f)
                circle(step * .37f, when {
                    !on -> 0x36FFFFFF
                    i == 0 -> ice
                    week -> AQUA
                    else -> coral
                }, x, y)
            }
        }
    }

    fun vinyl() {
        // Translucent pearlescent grooves, with the reflection rotating around the spindle.
        val sea = 0xAD36B8DC.toInt()
        val mist = 0xECDAF8FF.toInt()
        val sky = 0xAD6C9CE1.toInt()
        val petal = 0xD5FFD7E8.toInt()
        p.shader = SweepGradient(0f, 0f,
            intArrayOf(sea, mist, sky, petal, sea, mist, sky, petal, sea), null)
        circle(94f, ice)
        p.shader = null
        ring(94f, 2f, ice)
        repeat(17) { ring(38f + it * 3.1f, .9f, 0x83FFFFFF.toInt()) }
        ring(69f, 2.3f, 0x6283CBE7)
        gradient(34f, 0xFFFFE7F0.toInt(), coral, 0xFFD28ABF.toInt())
        ring(34f, 2f, ice)
        repeat(5) {
            circle(7f, 0xDEFFFFFF.toInt(), 0f, -15f)
            canvas.rotate(72f)
        }
        circle(6f, lagoon)
        circle(3f, ice)
        p.strokeWidth = 6f
        p.strokeCap = Paint.Cap.ROUND
        p.color = lagoon
        canvas.drawLine(80f, -68f, 80f, -6f, p)
        canvas.drawLine(80f, -6f, 62f, 27f, p)
        p.color = ice
        p.strokeWidth = 3f
        canvas.drawLine(78f, -68f, 78f, -6f, p)
        canvas.drawLine(78f, -6f, 60f, 27f, p)
        circle(12f, lagoon, 78f, -68f)
        circle(7f, ice, 78f, -68f)
        p.strokeWidth = 10f
        canvas.drawLine(62f, 22f, 56f, 33f, p)
    }

    fun water(count: Int) {
        val radius = 84f
        val level = radius - 2 * radius * count.coerceAtMost(8) / 8
        gradient(radius, 0x0CCFFBFF, 0x305DCFEB, 0x80E4FFFF.toInt())
        canvas.save()
        canvas.clipPath(Path().apply { addCircle(0f, 0f, radius, Path.Direction.CW) })
        if (count > 0) repeat(2) { side ->
            val wave = Path()
            wave.moveTo(-90f, 90f)
            for (x in -90..90 step 3) {
                val height = sin(x / 27.0 + side * PI + count * .8) * 9
                wave.lineTo(x.toFloat(), level + height.toFloat() + 5 * side - 4)
            }
            wave.lineTo(90f, 90f)
            wave.close()
            p.shader = LinearGradient(0f, level - 10, 0f, 98f, if (side == 0) 0xA882F9FF.toInt() else AQUA,
                0xFF219ACA.toInt(), Shader.TileMode.CLAMP)
            p.color = Color.WHITE
            canvas.drawPath(wave, p)
        }
        p.shader = null
        repeat(9) {
            val x = (it * 37 % 105 - 52).toFloat()
            val y = (it * 19 % 130 - 62).toFloat()
            if (y > level + 12f) circle(2f + it % 3, 0x9EFFFFFF.toInt(), x, y)
        }
        canvas.restore()
    }

    fun vault(ratio: Float, free: Boolean) {
        p.setShadowLayer(2f * scale, 0f, scale, 0xA02F749E.toInt())
        canvas.save()
        canvas.rotate(210f)
        repeat(60) {
            val lit = it < (ratio * 60).roundToInt()
            p.color = when {
                !lit -> 0x65FFFFFF
                free -> AQUA
                else -> coral
            }
            p.strokeWidth = 4f
            canvas.drawLine(0f, -94f, 0f, if (it % 5 == 0) -67f else -76f, p)
            canvas.rotate(300f / 59f)
        }
        canvas.restore()
        p.color = ice
        p.textSize = 44f
        canvas.drawText("${(ratio * 100).roundToInt()}%", 0f, 13f, p)
        p.clearShadowLayer()
        repeat(3) { circle(4f, if (it == 1) coral else ice, (it - 1) * 14f, 72f) }
    }

    fun moon(angle: Double) {
        val random = Random(61)
        repeat(58) {
            val x = (random.nextFloat() * 2 - 1) * halfWidth
            val y = random.nextFloat() * 196 - 98
            circle(.6f + random.nextFloat() * 1.6f, 0xB6F9FCFF.toInt(), x, y)
        }
        LunarSurface.paint(context, bitmap, angle)
        ring(87f, 1.3f, 0xB0DEF8FF.toInt())
    }
}
