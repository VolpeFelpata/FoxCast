package com.foxcast.app

import android.app.AlertDialog
import android.app.Dialog
import android.content.Context
import android.content.Intent
import android.graphics.Color
import android.net.Uri
import android.view.Gravity
import android.widget.Button
import android.widget.EditText
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView
import android.widget.Toast
import androidx.appcompat.app.AppCompatActivity
import org.json.JSONObject
import java.net.HttpURLConnection
import java.net.URL
import java.net.URLEncoder
import java.util.concurrent.ConcurrentHashMap

private class Details(
    val plot: String = "",
    val rating: Double = 0.0, // da 0 a 10
    val trailer: String = "", // id video YouTube
    val poster: String = "",
    val source: String = ""
)

/** Scheda di un film o di una serie: i dati si scaricano solo quando viene aperta. */
class DetailScreen(private val activity: AppCompatActivity, private val logos: Logos) {
    private val prefs = activity.getSharedPreferences("foxcast_playlists", Context.MODE_PRIVATE)
    private val cache = ConcurrentHashMap<String, Details>()

    /** [infoApi] e' l'indirizzo Xtream con i dettagli, se disponibile. */
    fun show(ch: Channel, isSeries: Boolean, infoApi: String?, onPlay: () -> Unit) {
        val dp = { v: Int -> (v * activity.resources.displayMetrics.density).toInt() }
        val dialog = Dialog(activity, android.R.style.Theme_Material_NoActionBar)
        val root = LinearLayout(activity).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(20), dp(20), dp(20), dp(20))
        }
        fun text(value: String, size: Float, color: Int) = TextView(activity).apply {
            text = value
            textSize = size
            setTextColor(color)
            setPadding(0, dp(6), 0, dp(6))
            root.addView(this)
        }
        fun button(label: String, onClick: () -> Unit) = Button(activity).apply {
            text = label
            setOnClickListener { onClick() }
            root.addView(this)
        }

        val poster = ImageView(activity).apply { adjustViewBounds = true }
        root.addView(poster, LinearLayout.LayoutParams(-1, dp(360)))
        showPoster(ch.logo, poster)
        text(ch.name, 22f, Color.WHITE).gravity = Gravity.CENTER
        val stars = text("", 18f, Color.parseColor("#F59E0B")).apply { gravity = Gravity.CENTER }
        val (title, year) = cleanTitle(ch.name)

        button(if (isSeries) "▶ Episodi" else "▶ Play") {
            dialog.dismiss()
            onPlay()
        }
        var trailerId = ""
        button("🎬 Trailer su YouTube") {
            val url = if (trailerId.isNotBlank()) "https://www.youtube.com/watch?v=$trailerId"
            else "https://www.youtube.com/results?search_query=" + enc("$title $year trailer ita")
            open(url)
        }
        val plot = text("Caricamento...", 15f, Color.LTGRAY)
        val source = text("", 11f, Color.GRAY)
        button("Cerca su IMDb") { open("https://www.imdb.com/find/?q=" + enc("$title $year")) }

        fun load() {
            plot.text = "Caricamento..."
            Thread {
                val result = cache[ch.url] ?: runCatching { fetch(infoApi, title, year, isSeries) }.getOrNull()
                activity.runOnUiThread {
                    if (!dialog.isShowing) return@runOnUiThread
                    if (result == null) {
                        plot.text = "Trama non disponibile."
                        return@runOnUiThread
                    }
                    cache[ch.url] = result
                    plot.text = result.plot.ifBlank { "Trama non disponibile." }
                    trailerId = result.trailer
                    if (result.rating > 0) {
                        val full = Math.round(result.rating / 2).toInt().coerceIn(0, 5)
                        stars.text = "★".repeat(full) + "☆".repeat(5 - full) + "  %.1f/10".format(result.rating)
                    }
                    source.text = result.source
                    if (result.poster.isNotBlank()) showPoster(result.poster, poster)
                }
            }.start()
        }

        if (prefs.getString("tmdb_key", "").isNullOrBlank()) {
            button("Aggiungi chiave TMDB (trame mancanti)") { askKey { cache.remove(ch.url); load() } }
        }

        dialog.setContentView(ScrollView(activity).apply {
            setBackgroundColor(Color.parseColor("#0F1115"))
            addView(root)
        })
        dialog.show()
        load()
    }

    // Le immagini di TMDB esistono in piu' misure: si chiede quella grande
    private fun showPoster(url: String, view: ImageView) {
        val large = url.replace(Regex("""(image\.tmdb\.org/t/p/)[^/]+/"""), "$1w780/")
        logos.show(large, view, 1600)
    }

    private fun enc(value: String) = URLEncoder.encode(value.trim(), "UTF-8")

    private fun open(url: String) {
        runCatching { activity.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(url))) }
            .onFailure { Toast.makeText(activity, "Nessuna app per aprire il link", Toast.LENGTH_SHORT).show() }
    }

    private fun askKey(done: () -> Unit) {
        val input = EditText(activity).apply { hint = "Chiave API o token di lettura" }
        AlertDialog.Builder(activity)
            .setTitle("Chiave TMDB")
            .setMessage("Gratuita: themoviedb.org → Impostazioni → API")
            .setView(input)
            .setPositiveButton("Salva") { _, _ ->
                prefs.edit().putString("tmdb_key", input.text.toString().trim()).apply()
                done()
            }
            .setNegativeButton("Annulla", null)
            .show()
    }

    /** "IT | Il treno (1964) FHD" -> ("Il treno", "1964") */
    private fun cleanTitle(name: String): Pair<String, String> {
        val year = Regex("""\((19|20)\d\d\)""").find(name)?.value?.trim('(', ')').orEmpty()
        val title = name
            .replace(Regex("""^\s*[A-Z]{2,3}\s*[|:\-]\s*"""), "")
            .replace(Regex("""(?i)\bS\d{1,2}\s*E\d{1,3}\b.*"""), "")
            .replace(Regex("""\([^)]*\)|\[[^\]]*\]"""), "")
            .replace(Regex("""\b(4K|UHD|FHD|HD|SD|ITA|SUB)\b"""), "")
            .trim(' ', '-', '|', '.')
        return (title.ifBlank { name }) to year
    }

    private fun json(url: String, bearer: String = ""): JSONObject {
        val conn = URL(url).openConnection() as HttpURLConnection
        conn.connectTimeout = 10000
        conn.readTimeout = 15000
        if (bearer.isNotBlank()) conn.setRequestProperty("Authorization", "Bearer $bearer")
        try {
            return JSONObject(conn.inputStream.bufferedReader().use { it.readText() })
        } finally {
            conn.disconnect()
        }
    }

    private fun clean(value: String) = if (value == "null") "" else value.trim()

    private fun fetch(infoApi: String?, title: String, year: String, isSeries: Boolean): Details? {
        val panel = infoApi?.let { runCatching { json(it).optJSONObject("info") }.getOrNull() }
        var result = Details()
        if (panel != null) {
            val trailer = clean(panel.optString("youtube_trailer"))
            result = Details(
                plot = clean(panel.optString("plot")).ifBlank { clean(panel.optString("description")) },
                rating = panel.optString("rating").toDoubleOrNull() ?: 0.0,
                // alcuni server mettono l'indirizzo intero invece del solo id
                trailer = Regex("""(?:v=|youtu\.be/|embed/)?([\w-]{11})$""").find(trailer)?.groupValues?.get(1).orEmpty(),
                poster = clean(panel.optString("movie_image")).ifBlank { clean(panel.optString("cover")) },
                source = "Dati: la tua lista"
            )
        }
        if (result.plot.isNotBlank() && result.rating > 0) return result
        val other = runCatching { tmdb(title, year, isSeries) }.getOrNull()
            ?: return result.takeIf { panel != null }
        return Details(
            result.plot.ifBlank { other.plot },
            if (result.rating > 0) result.rating else other.rating,
            result.trailer.ifBlank { other.trailer },
            result.poster.ifBlank { other.poster },
            other.source
        )
    }

    private fun tmdb(title: String, year: String, isSeries: Boolean): Details? {
        val key = prefs.getString("tmdb_key", "").orEmpty()
        if (key.isBlank()) return null
        // Le chiavi brevi vanno nell'indirizzo, i token lunghi nell'intestazione
        val long = key.length > 40
        fun get(path: String, query: String) = json(
            "https://api.themoviedb.org/3/$path?$query" + if (long) "" else "&api_key=${enc(key)}",
            if (long) key else ""
        )
        val type = if (isSeries) "tv" else "movie"
        val yearParam = if (year.isBlank()) "" else if (isSeries) "&first_air_date_year=$year" else "&year=$year"
        val found = get("search/$type", "language=it-IT&query=${enc(title)}$yearParam")
            .optJSONArray("results")?.optJSONObject(0) ?: return null
        val id = found.optInt("id")
        var trailer = ""
        for (language in listOf("it-IT", "en-US")) {
            val videos = get("$type/$id/videos", "language=$language").optJSONArray("results") ?: continue
            trailer = (0 until videos.length()).map { videos.getJSONObject(it) }
                .firstOrNull { it.optString("site") == "YouTube" && it.optString("type") == "Trailer" }
                ?.optString("key").orEmpty()
            if (trailer.isNotBlank()) break
        }
        val image = clean(found.optString("poster_path"))
        return Details(
            plot = clean(found.optString("overview")),
            rating = found.optDouble("vote_average", 0.0),
            trailer = trailer,
            poster = if (image.isBlank()) "" else "https://image.tmdb.org/t/p/w342$image",
            source = "Dati: TMDB (non approvato né certificato da TMDB)"
        )
    }
}
