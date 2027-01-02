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
    private val cache = object : LruCache<String, Bitmap>(12 * 1024 * 1024) {
        override fun sizeOf(key: String, value: Bitmap) = value.byteCount
    }
    private val failedAt = ConcurrentHashMap<String, Long>()
    private val pool = Executors.newFixedThreadPool(6)

    /** [maxSize]: lato massimo in pixel. Le locandine grandi non si tengono in memoria. */
    fun show(url: String, view: ImageView, maxSize: Int = 192) {
        view.tag = url
        val large = maxSize > 192
        val cached = if (large) null else cache.get(url)
        if (!large) view.setImageBitmap(cached) // la grande sostituisce l'anteprima senza lampeggi
        if (cached != null || url.isBlank()) return
        // Dopo un errore si riprova, ma non a ogni scorrimento
        if (System.currentTimeMillis() - (failedAt[url] ?: 0L) < 60_000) return
        pool.execute {
            if (view.tag != url) return@execute // riga gia' riusata
            val bitmap = runCatching { decode(download(url), maxSize) }.getOrNull()
                ?: runCatching { decode(download(url), maxSize) }.getOrNull() // secondo tentativo
            if (bitmap == null) {
                failedAt[url] = System.currentTimeMillis()
            } else {
                failedAt.remove(url)
                if (!large) cache.put(url, bitmap)
                view.post { if (view.tag == url) view.setImageBitmap(bitmap) }
            }
        }
    }

    private fun download(address: String): ByteArray {
        var next = address.trim().replace(" ", "%20")
        if (next.startsWith("//")) next = "https:$next"
        if (!next.startsWith("http", ignoreCase = true)) next = "http://$next"
        // I reindirizzamenti tra http e https vanno seguiti a mano
        repeat(5) {
            val conn = URL(next).openConnection() as HttpURLConnection
            conn.connectTimeout = 10000
            conn.readTimeout = 15000
            conn.instanceFollowRedirects = false
            conn.setRequestProperty("User-Agent", "Mozilla/5.0 (Android; Mobile; rv:140.0) Gecko/140.0 Firefox/140.0")
            conn.setRequestProperty("Accept", "image/*,*/*")
            try {
                val code = conn.responseCode
                if (code in 300..399) {
                    next = URL(URL(next), conn.getHeaderField("Location")).toString()
                } else {
                    if (code !in 200..299) throw java.io.IOException("HTTP $code")
                    return conn.inputStream.use { it.readBytes() }
                }
            } finally {
                conn.disconnect()
            }
        }
        throw java.io.IOException("Troppi reindirizzamenti")
    }

    private fun decode(bytes: ByteArray, maxSize: Int): Bitmap? {
        val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
        BitmapFactory.decodeByteArray(bytes, 0, bytes.size, bounds)
        var sample = 1
        while (maxOf(bounds.outWidth, bounds.outHeight) / sample > maxSize) sample *= 2
        return BitmapFactory.decodeByteArray(bytes, 0, bytes.size, BitmapFactory.Options().apply { inSampleSize = sample })
    }
}
