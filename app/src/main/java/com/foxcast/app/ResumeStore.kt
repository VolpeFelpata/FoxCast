package com.foxcast.app

import android.app.AlertDialog
import android.content.Context
import android.net.Uri

/** Ricorda solo il minutaggio (pochi byte per video, al massimo 100 video). */
object ResumeStore {
    private const val MAX_ENTRIES = 100

    // Parametri che cambiano a ogni richiesta dello stesso video
    private val volatile = setOf("token", "expires", "expire", "exp", "sig", "signature", "hash", "auth", "e", "s", "st", "_")

    private fun prefs(context: Context) = context.getSharedPreferences("foxcast_resume", Context.MODE_PRIVATE)

    private fun key(url: String): String {
        val stable = runCatching {
            val uri = Uri.parse(url)
            val query = uri.queryParameterNames.filter { it.lowercase() !in volatile }
                .sorted().joinToString("&") { "$it=${uri.getQueryParameter(it)}" }
            "${uri.host}${uri.path}?$query"
        }.getOrDefault(url)
        return stable.hashCode().toString()
    }

    /** Da non chiamare per le dirette. Posizione e durata in millisecondi. */
    fun save(context: Context, url: String, position: Long, duration: Long) {
        if (duration < 60_000 || position < 30_000) return
        val store = prefs(context)
        val key = key(url)
        if (position > duration * 0.95) { // visto fino in fondo
            store.edit().remove(key).apply()
            return
        }
        val edit = store.edit().putString(key, "$position|${System.currentTimeMillis()}")
        val all = store.all
        if (all.size >= MAX_ENTRIES && key !in all) {
            all.minByOrNull { (it.value as? String)?.substringAfter('|')?.toLongOrNull() ?: 0L }
                ?.let { edit.remove(it.key) }
        }
        edit.apply()
    }

    /** Chiede se riprendere; chiama then con il punto di partenza (0 = da capo). */
    fun ask(context: Context, url: String, then: (Long) -> Unit) {
        val position = prefs(context).getString(key(url), null)?.substringBefore('|')?.toLongOrNull()
        if (position == null) {
            then(0L)
            return
        }
        val t = position / 1000
        val time = "%02d:%02d:%02d".format(t / 3600, t / 60 % 60, t % 60)
        AlertDialog.Builder(context)
            .setTitle("Riprendere il video?")
            .setMessage("Eri arrivato a $time")
            .setPositiveButton("Riprendi") { _, _ -> then(position) }
            .setNegativeButton("Da capo") { _, _ ->
                prefs(context).edit().remove(key(url)).apply()
                then(0L)
            }
            .show()
    }
}
