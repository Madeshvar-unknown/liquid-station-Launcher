package com.liquidstation.widget

import android.appwidget.AppWidgetManager
import android.content.ComponentName
import android.content.Context
import android.media.AudioManager
import android.os.StatFs
import android.util.SizeF
import android.view.KeyEvent
import android.widget.RemoteViews
import android.widget.Toast
import com.liquidstation.LiquidGlassPrefs
import com.liquidstation.R
import java.time.LocalDate
import java.time.format.DateTimeFormatter
import java.time.temporal.IsoFields
import java.util.Locale

internal fun collectionTap(context: Context, id: Int, action: Tap) {
    val manager = AppWidgetManager.getInstance(context)
    val owner = manager.getAppWidgetInfo(id)?.provider ?: return
    val spec = gallery.firstOrNull { ComponentName(context, it.provider) == owner } ?: return
    val widget = spec.create() as? CollectionWidget ?: return
    widget.tap(context, id, action)
    // Water totals are shared. The other faces are independent, even on the same page.
    if (widget is LiquidWaterWidget) widget.refresh(context)
    else if (widget !is LiquidVinylWidget) widget.onUpdate(context, manager, intArrayOf(id))
}

internal data class Face(
    val label: String,
    val detail: String,
    val description: String,
    val draw: FaceArt.() -> Unit
)

abstract class CollectionWidget : StationWidget(R.layout.widget_collection) {
    internal abstract fun face(context: Context, index: Int, preview: Boolean): Face
    internal open val modes = 2

    internal open fun tap(context: Context, id: Int, action: Tap) {
        val prefs = LiquidGlassPrefs.preferences(context)
        val index = prefs.getInt("face_$id", 0)
        prefs.edit().putInt("face_$id", (index + 1) % modes).apply()
    }

    override fun onDeleted(context: Context, ids: IntArray) {
        super.onDeleted(context, ids)
        val edit = LiquidGlassPrefs.preferences(context).edit()
        ids.forEach { edit.remove("face_$it") }
        edit.apply()
    }

    override fun layoutFor(size: SizeF) =
        if (this !is LiquidBloomWidget && size.width >= 215 && size.width > size.height * 1.4f)
            R.layout.widget_collection_wide else R.layout.widget_collection

    override fun RemoteViews.render(context: Context, id: Int, size: SizeF, pixels: Int) {
        val preview = id == AppWidgetManager.INVALID_APPWIDGET_ID
        val index = if (preview) 0 else LiquidGlassPrefs.preferences(context).getInt("face_$id", 0)
        val model = face(context, index, preview)
        val wide = layoutFor(size) == R.layout.widget_collection_wide
        val bloom = this@CollectionWidget is LiquidBloomWidget
        val vinyl = this@CollectionWidget is LiquidVinylWidget
        val water = this@CollectionWidget is LiquidWaterWidget
        val w = (size.width - 14) * if (wide) 1.35f / 2.35f else 1f
        val h = if (wide || bloom) size.height - 14 else artHeight(size.height, 7f)
        val bitmap = surface(w, h, pixels)
        FaceArt(context, bitmap).apply(model.draw)
        // Animate inside the launcher once. No delayed callbacks, frame broadcasts or extra bitmaps.
        val motion = (this@CollectionWidget as? LiquidWaterWidget)?.movingChild
        show(R.id.water_lens, water)
        show(R.id.slosh, motion != null)
        show(R.id.face_art, motion == null)
        if (motion != null) {
            setImageViewResource(R.id.face_art, 0)
            setImageViewResource(if (motion == 0) R.id.water_odd else R.id.water_even, 0)
            setImageViewBitmap(if (motion == 0) R.id.water_even else R.id.water_odd, bitmap)
            setContentDescription(R.id.slosh, model.description)
            setDisplayedChild(R.id.slosh, motion)
        } else {
            if (water) {
                setImageViewResource(R.id.water_even, 0)
                setImageViewResource(R.id.water_odd, 0)
            }
            setImageViewBitmap(R.id.face_art, bitmap)
            setContentDescription(R.id.face_art, model.description)
        }
        setTextViewText(R.id.face_detail, model.detail)
        setTextViewText(R.id.face_label, model.label)
        show(R.id.face_info, !bloom)
        show(R.id.face_label, !vinyl)
        val open = when (this@CollectionWidget) {
            is LiquidVinylWidget -> Tap.MUSIC
            is LiquidVaultWidget -> Tap.STORAGE
            is LiquidMatrixDateWidget -> Tap.CALENDAR
            is LiquidLunaWidget -> Tap.WEATHER
            else -> Tap.FACE
        }
        bind(context, id, R.id.widget_root, open)
        if (open != Tap.FACE && !vinyl) bind(context, id, R.id.face_label, Tap.FACE)

        fun button(view: Int, icon: Int, name: String, action: Tap) {
            show(view, true)
            setImageViewResource(view, icon)
            setContentDescription(view, name)
            bind(context, id, view, action)
        }
        if (vinyl) {
            button(R.id.face_left, R.drawable.ic_record_prev, "Previous track", Tap.LEFT)
            button(R.id.face_play, R.drawable.ic_record_play, "Play or pause", Tap.FACE)
            button(R.id.face_right, R.drawable.ic_record_next, "Next track", Tap.RIGHT)
            setInt(R.id.face_play, "setBackgroundResource", R.drawable.bg_well_aqua)
        } else if (water) {
            button(R.id.face_left, R.drawable.ic_record_subtract, "Remove a glass", Tap.LEFT)
            button(R.id.face_right, R.drawable.ic_record_add, "Add a glass", Tap.RIGHT)
            setInt(R.id.face_right, "setBackgroundResource", R.drawable.bg_well_aqua)
        }
    }
}

class LiquidBloomWidget : CollectionWidget() {
    override val modes = 6
    override fun face(context: Context, index: Int, preview: Boolean) =
        Face("", "", "Bloom ${index + 1} of $modes. Tap to change flower.") { bloom(index) }
}

class LiquidMatrixDateWidget : CollectionWidget() {
    override fun face(context: Context, index: Int, preview: Boolean): Face {
        val date = LocalDate.now()
        val week = index == 1
        val value = if (week) date.get(IsoFields.WEEK_OF_WEEK_BASED_YEAR) else date.dayOfMonth
        val label = if (week) "WEEK · ${date.get(IsoFields.WEEK_BASED_YEAR)}"
            else date.format(DateTimeFormatter.ofPattern("EEE · MMM")).uppercase()
        val detail = if (week) "ISO week" else date.format(DateTimeFormatter.ofPattern("EEEE"))
        return Face(label, detail, "$label $value. Tap for ${if (week) "date" else "week"}.") {
            matrix(value, week)
        }
    }
}

class LiquidLunaWidget : CollectionWidget() {
    override fun face(context: Context, index: Int, preview: Boolean): Face {
        val phase = MoonPhase.today()
        val light = "≈ ${phase.illumination}% lit"
        val label = if (index == 0) light else phase.next
        return Face(label, phase.name, "${phase.name}, $light. Tap for next phase.") { moon(phase.angle) }
    }
}

class LiquidVaultWidget : CollectionWidget() {
    override fun face(context: Context, index: Int, preview: Boolean): Face {
        val volume = StatFs(context.filesDir.absolutePath)
        val total = volume.totalBytes.coerceAtLeast(1)
        val available = volume.availableBytes.coerceIn(0, total)
        val free = index == 0
        val bytes = if (free) available else total - available
        val ratio = bytes.toFloat() / total
        val amount = String.format(Locale.getDefault(), "%.1f GB", bytes / 1e9)
        val label = if (free) "$amount free" else "$amount used"
        return Face(label, "Storage", "$label. Tap to switch view.") { vault(ratio, free) }
    }
}

class LiquidWaterWidget : CollectionWidget() {
    internal var movingChild: Int? = null
        private set

    private fun count(context: Context, day: Long): Int {
        val prefs = LiquidGlassPrefs.preferences(context)
        return if (prefs.getLong("water_day", -1) == day) prefs.getInt("water_count", 0) else 0
    }

    override fun tap(context: Context, id: Int, action: Tap) {
        val day = LocalDate.now().toEpochDay()
        val step = if (action == Tap.LEFT) -1 else 1
        val next = (count(context, day) + step).coerceIn(0, 99)
        movingChild = next % 2
        LiquidGlassPrefs.preferences(context).edit().putLong("water_day", day).putInt("water_count", next).apply()
    }

    override fun face(context: Context, index: Int, preview: Boolean): Face {
        val glasses = if (preview) 5 else count(context, LocalDate.now().toEpochDay())
        return Face("$glasses / 8", "Glasses", "$glasses glasses today. Tap to add.") { water(glasses) }
    }
}

class LiquidVinylWidget : CollectionWidget() {
    override fun tap(context: Context, id: Int, action: Tap) {
        val key = when (action) {
            Tap.LEFT -> KeyEvent.KEYCODE_MEDIA_PREVIOUS
            Tap.RIGHT -> KeyEvent.KEYCODE_MEDIA_NEXT
            else -> KeyEvent.KEYCODE_MEDIA_PLAY_PAUSE
        }
        val audio = context.getSystemService(AudioManager::class.java)
        try {
            val down = KeyEvent(KeyEvent.ACTION_DOWN, key)
            audio.dispatchMediaKeyEvent(down)
            audio.dispatchMediaKeyEvent(KeyEvent.changeAction(down, KeyEvent.ACTION_UP))
        } catch (_: SecurityException) {
            Toast.makeText(context, "Media keys unavailable", Toast.LENGTH_SHORT).show()
        }
    }

    override fun face(context: Context, index: Int, preview: Boolean) =
        Face("", "Playback", "Open music player") { vinyl() }
}
