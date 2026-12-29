package com.liquidstation.widget

import android.content.BroadcastReceiver
import android.content.Context
import android.net.Uri
import android.util.Xml
import com.liquidstation.LiquidGlassPrefs
import org.json.JSONArray
import org.json.JSONObject
import org.xmlpull.v1.XmlPullParser
import java.io.InputStream
import java.net.URL
import java.util.concurrent.atomic.AtomicBoolean
import javax.net.ssl.HttpsURLConnection
import kotlin.concurrent.thread

// No requests during widget updates, preview, startup, or background lifecycle events.
internal object Headlines {
    private const val FEED = "https://feeds.bbci.co.uk/news/world/rss.xml"
    private const val HOME = "https://www.bbc.com/news/world"
    private val loading = AtomicBoolean()
    private val hosts = setOf("www.bbc.co.uk", "www.bbc.com", "bbc.co.uk", "bbc.com")

    private fun story(url: String): Uri? = Uri.parse(url).takeIf {
        it.scheme == "https" && it.host in hosts && it.userInfo == null && it.port == -1
    }

    data class Page(val title: String?, val position: String, val url: Uri)

    fun page(context: Context): Page {
        val prefs = LiquidGlassPrefs.preferences(context)
        val articles = JSONArray(prefs.getString("stories", "[]"))
        val count = articles.length()
        val index = prefs.getInt("story", 0).mod(count.coerceAtLeast(1))
        val article = articles.optJSONObject(index)
        val position = when {
            loading.get() -> "Loading…"
            prefs.getBoolean("feed_error", false) -> "Offline · retry"
            count == 0 -> "Tap refresh"
            else -> "${index + 1} / $count"
        }
        return Page(article?.getString("title"), position,
            article?.getString("url")?.let(::story) ?: Uri.parse(HOME))
    }

    fun link(context: Context) = page(context).url

    fun next(context: Context) {
        val prefs = LiquidGlassPrefs.preferences(context)
        val count = JSONArray(prefs.getString("stories", "[]")).length()
        if (count == 0) return
        prefs.edit().putInt("story", (prefs.getInt("story", 0) + 1) % count).apply()
        LiquidNewsWidget().refresh(context)
    }

    fun fetch(context: Context, pending: BroadcastReceiver.PendingResult) {
        if (!loading.compareAndSet(false, true)) {
            pending.finish()
            return
        }
        val app = context.applicationContext
        thread(name = "HeadlineRefresh") {
            try {
                LiquidNewsWidget().refresh(app)
                val connection = URL(FEED).openConnection() as HttpsURLConnection
                val headlines = try {
                    connection.instanceFollowRedirects = false
                    connection.connectTimeout = 3000
                    connection.readTimeout = 3500
                    require(connection.responseCode == 200)
                    connection.inputStream.use(::readFeed)
                } finally {
                    connection.disconnect()
                }
                require(headlines.length() > 0)
                LiquidGlassPrefs.preferences(app).edit().putString("stories", headlines.toString())
                    .putInt("story", 0).putBoolean("feed_error", false)
                    .putLong("fetched", System.currentTimeMillis()).apply()
            } catch (_: Exception) {
                // Keep the last good edition available in airplane mode.
                LiquidGlassPrefs.preferences(app).edit().putBoolean("feed_error", true).apply()
            } finally {
                loading.set(false)
                try {
                    LiquidNewsWidget().refresh(app)
                } finally {
                    pending.finish()
                }
            }
        }
    }

    private fun readFeed(input: InputStream): JSONArray {
        val xml = Xml.newPullParser()
        xml.setFeature(XmlPullParser.FEATURE_PROCESS_DOCDECL, false)
        xml.setInput(input, "UTF-8")
        val result = JSONArray()
        var inItem = false
        var title = ""
        var url = ""
        while (result.length() < 8) {
            when (xml.next()) {
                XmlPullParser.END_DOCUMENT -> break
                XmlPullParser.START_TAG -> when (xml.name) {
                    "item" -> {
                        title = ""
                        url = ""
                        inItem = true
                    }
                    "title" -> if (inItem) title = xml.nextText().trim().take(180)
                    "link" -> if (inItem) url = xml.nextText().trim().take(1024)
                }
                XmlPullParser.END_TAG -> if (xml.name == "item") {
                    if (title.isNotBlank() && story(url) != null) {
                        result.put(JSONObject().put("title", title).put("url", url))
                    }
                    inItem = false
                }
            }
        }
        return result
    }
}
