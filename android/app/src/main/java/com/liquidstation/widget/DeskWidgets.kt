package com.liquidstation.widget

import android.appwidget.AppWidgetManager
import android.content.ComponentName
import android.content.Context
import android.os.Bundle
import android.util.SizeF
import android.widget.RemoteViews
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.liquidstation.LiquidGlassPrefs
import com.liquidstation.R
import com.liquidstation.launcher.InterFont
import java.time.DayOfWeek
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.time.format.TextStyle
import java.time.temporal.TemporalAdjusters
import java.util.Locale

class LiquidNoteWidget : StationWidget(R.layout.widget_note) {
    override fun onDeleted(context: Context, ids: IntArray) {
        super.onDeleted(context, ids)
        val prefs = LiquidGlassPrefs.preferences(context).edit()
        ids.forEach { prefs.remove("note_$it") }
        prefs.apply()
    }

    override fun RemoteViews.render(context: Context, id: Int, size: SizeF, pixels: Int) {
        val note = if (id == AppWidgetManager.INVALID_APPWIDGET_ID) "Sketch the station\nPrint photos\nMeet at sunset"
            else LiquidGlassPrefs.preferences(context).getString("note_$id", "").orEmpty()
        // Fit the empty prompt on one line without restricting saved notes.
        val empty = note.isBlank()
        show(R.id.note_hint, empty)
        show(R.id.note_text, !empty)
        setTextViewText(R.id.note_text, note)
        bind(context, id, R.id.widget_root, Tap.EDIT_NOTE)
        bind(context, id, R.id.open_notes, Tap.NOTES)
    }
}

// Each placement owns its text. No access to other note apps' private data.
class NoteActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        val id = intent.getIntExtra("widget", AppWidgetManager.INVALID_APPWIDGET_ID)
        val manager = AppWidgetManager.getInstance(this)
        if (manager.getAppWidgetInfo(id)?.provider != ComponentName(this, LiquidNoteWidget::class.java)) {
            finish()
            return
        }
        val prefs = LiquidGlassPrefs.preferences(this)
        setContent {
            var note by rememberSaveable { mutableStateOf(prefs.getString("note_$id", "").orEmpty()) }
            MaterialTheme(colorScheme = darkColorScheme(primary = Color(0xFF8CE6FF))) {
                Column(Modifier.fillMaxSize().background(Brush.verticalGradient(
                    listOf(Color(0xFF3D739E), Color(0xFF1C4466)))).safeDrawingPadding().imePadding().padding(22.dp),
                    verticalArrangement = Arrangement.spacedBy(16.dp)) {
                    Text("Quick note", fontFamily = InterFont, fontSize = 27.sp, color = Color.White)
                    OutlinedTextField(note, { note = it.take(400) },
                        modifier = Modifier.weight(1f).fillMaxWidth(),
                        textStyle = LocalTextStyle.current.copy(fontFamily = InterFont, fontSize = 19.sp),
                        shape = RoundedCornerShape(24.dp),
                        placeholder = { Text("A reminder for Home", fontFamily = InterFont) },
                        supportingText = { Text("${note.length} / 400", fontFamily = InterFont) })
                    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                        TextButton(onClick = { finish() }) { Text("Cancel", fontFamily = InterFont) }
                        Button(onClick = {
                            prefs.edit().putString("note_$id", note.trim()).apply()
                            LiquidNoteWidget().onUpdate(this@NoteActivity, manager, intArrayOf(id))
                            finish()
                        }) { Text("Save to Home", fontFamily = InterFont) }
                    }
                }
            }
        }
    }
}

class LiquidNewsWidget : StationWidget(R.layout.widget_news) {
    override fun RemoteViews.render(context: Context, id: Int, size: SizeF, pixels: Int) {
        val page = Headlines.page(context)
        val fetched = LiquidGlassPrefs.preferences(context).getLong("fetched", 0)
        val stamp = if (fetched > 0) Instant.ofEpochMilli(fetched).atZone(ZoneId.systemDefault())
            .format(DateTimeFormatter.ofPattern("d MMM · HH:mm")) else "Manual updates"
        setTextViewText(R.id.news_stamp, stamp)
        setTextViewText(R.id.news_title, page.title ?: "Refresh to load world headlines")
        setTextViewText(R.id.news_position, page.position)
        show(R.id.news_next, page.title != null)
        bind(context, id, R.id.widget_root, Tap.STORY)
        bind(context, id, R.id.news_refresh, Tap.NEWS_REFRESH)
        bind(context, id, R.id.news_next, Tap.NEWS_NEXT)
    }
}

class LiquidWeekWidget : StationWidget(R.layout.widget_week) {
    override fun RemoteViews.render(context: Context, id: Int, size: SizeF, pixels: Int) {
        val today = LocalDate.now()
        val start = today.with(TemporalAdjusters.previousOrSame(DayOfWeek.MONDAY))
        val labels = intArrayOf(R.id.day0, R.id.day1, R.id.day2, R.id.day3, R.id.day4, R.id.day5, R.id.day6)
        val values = intArrayOf(R.id.date0, R.id.date1, R.id.date2, R.id.date3, R.id.date4, R.id.date5, R.id.date6)
        val cells = intArrayOf(R.id.week0, R.id.week1, R.id.week2, R.id.week3, R.id.week4, R.id.week5, R.id.week6)
        for (i in cells.indices) {
            val date = start.plusDays(i.toLong())
            setTextViewText(labels[i], date.dayOfWeek.getDisplayName(TextStyle.SHORT, Locale.getDefault()))
            setTextViewText(values[i], date.dayOfMonth.toString())
            setInt(cells[i], "setBackgroundResource", if (date == today) R.drawable.week_today else R.drawable.bg_well_idle)
        }
        bind(context, id, R.id.widget_root, Tap.CALENDAR)
    }
}

class LiquidDeskWidget : StationWidget(R.layout.widget_desk) {
    override fun RemoteViews.render(context: Context, id: Int, size: SizeF, pixels: Int) {
        bind(context, id, R.id.desk_calc, Tap.CALCULATOR)
        bind(context, id, R.id.desk_files, Tap.FILES)
        bind(context, id, R.id.desk_record, Tap.RECORDER)
        bind(context, id, R.id.desk_settings, Tap.SETTINGS)
    }
}
