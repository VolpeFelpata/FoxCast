package com.foxcast.app

import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.util.LruCache
import android.util.Xml
import android.widget.ImageView
import org.xmlpull.v1.XmlPullParser
import java.io.BufferedInputStream
import java.net.HttpURLConnection
import java.net.URL
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import java.util.TimeZone
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.Executors
import java.util.zip.GZIPInputStream

private class Programme(val start: Long, val stop: Long, val title: String)

/** Guida TV in formato XMLTV (anche compressa .gz). Chiamare load() fuori dal thread principale. */
class Epg {
    private val guide = ConcurrentHashMap<String, List<Programme>>()

    fun load(url: String, channels: List<Channel>) {
        val wanted = channels.flatMap { listOf(it.tvgId, it.name) }
            .filter { it.isNotBlank() }.map { it.lowercase() }.toHashSet()
        val conn = URL(url).openConnection() as HttpURLConnection
        conn.connectTimeout = 15000
        conn.readTimeout = 60000
        try {
            val raw = BufferedInputStream(conn.inputStream)
            raw.mark(2)
            val gzip = raw.read() == 0x1f && raw.read() == 0x8b
            raw.reset()
            parse(if (gzip) GZIPInputStream(raw) else raw, wanted)
        } finally {
            conn.disconnect()
        }
    }

    private fun parse(input: java.io.InputStream, wanted: Set<String>) {
        val parser = Xml.newPullParser()
        parser.setInput(input, null)
        val format = SimpleDateFormat("yyyyMMddHHmmss Z", Locale.US)
        val noZone = SimpleDateFormat("yyyyMMddHHmmss", Locale.US).apply { timeZone = TimeZone.getTimeZone("UTC") }
        fun time(v: String?): Long = runCatching {
            if (v!!.trim().length > 14) format.parse(v)!!.time else noZone.parse(v)!!.time
        }.getOrDefault(0L)

        val now = System.currentTimeMillis()
        val limit = now + 24 * 3600_000L
        val found = HashMap<String, MutableList<Programme>>()
        val aliases = HashMap<String, MutableSet<String>>() // id XMLTV -> chiavi dei nostri canali
        var channelId = ""
        var programmeId = ""
        var start = 0L
        var stop = 0L
        var event = parser.eventType
        while (event != XmlPullParser.END_DOCUMENT) {
            if (event == XmlPullParser.START_TAG) {
                when (parser.name) {
                    "channel" -> {
                        channelId = parser.getAttributeValue(null, "id").orEmpty().lowercase()
                        if (channelId in wanted) aliases.getOrPut(channelId) { mutableSetOf() }.add(channelId)
                    }
                    "display-name" -> {
                        val name = parser.nextText().trim().lowercase()
                        if (name in wanted) aliases.getOrPut(channelId) { mutableSetOf() }.add(name)
                    }
                    "programme" -> {
                        programmeId = parser.getAttributeValue(null, "channel").orEmpty().lowercase()
                        start = time(parser.getAttributeValue(null, "start"))
                        stop = time(parser.getAttributeValue(null, "stop"))
                    }
                    "title" -> {
                        val keys = aliases[programmeId] ?: if (programmeId in wanted) setOf(programmeId) else null
                        if (keys != null && stop > now && start < limit) {
                            val p = Programme(start, stop, parser.nextText().trim())
                            keys.forEach { found.getOrPut(it) { mutableListOf() }.add(p) }
                            programmeId = "" // solo il primo titolo (le altre lingue si ignorano)
                        }
                    }
                }
            }
            event = parser.next()
        }
        found.forEach { (key, list) -> guide[key] = list.sortedBy { it.start } }
    }

    /** "Ora: ... / 21:00 ..." oppure stringa vuota se la guida non conosce il canale. */
    fun describe(ch: Channel): String {
        val list = guide[ch.tvgId.lowercase()] ?: guide[ch.name.lowercase()] ?: return ""
        val now = System.currentTimeMillis()
        val hour = SimpleDateFormat("HH:mm", Locale.getDefault())
        val current = list.firstOrNull { it.start <= now && it.stop > now }
        val next = list.firstOrNull { it.start > now }
        return listOfNotNull(
            current?.let { "▶ ${it.title} (fino alle ${hour.format(Date(it.stop))})" },
            next?.let { "${hour.format(Date(it.start))} ${it.title}" }
        ).joinToString("\n")
    }
}

/** Scarica i loghi in background, ridotti e tenuti in memoria. */
class Logos {
    private val cache = object : LruCache<String, Bitmap>(8 * 1024 * 1024) {
        override fun sizeOf(key: String, value: Bitmap) = value.byteCount
    }
    private val failed = ConcurrentHashMap.newKeySet<String>()
    private val pool = Executors.newFixedThreadPool(4)

    fun show(url: String, view: ImageView) {
        view.tag = url
        view.setImageBitmap(cache.get(url))
        if (url.isBlank() || cache.get(url) != null || url in failed) return
        pool.execute {
            if (view.tag != url) return@execute // riga gia' riusata
            val bitmap = runCatching {
                val conn = URL(url).openConnection()
                conn.connectTimeout = 8000
                conn.readTimeout = 8000
                val bytes = conn.getInputStream().use { it.readBytes() }
                val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
                BitmapFactory.decodeByteArray(bytes, 0, bytes.size, bounds)
                var sample = 1
                while (maxOf(bounds.outWidth, bounds.outHeight) / sample > 192) sample *= 2
                BitmapFactory.decodeByteArray(bytes, 0, bytes.size, BitmapFactory.Options().apply { inSampleSize = sample })
            }.getOrNull()
            if (bitmap == null) {
                failed.add(url)
            } else {
                cache.put(url, bitmap)
                view.post { if (view.tag == url) view.setImageBitmap(bitmap) }
            }
        }
    }
}
