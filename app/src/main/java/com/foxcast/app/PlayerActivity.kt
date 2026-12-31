package com.foxcast.app

import android.content.Context
import android.content.Intent
import android.net.Uri
import android.os.Bundle
import android.view.WindowManager
import android.widget.Toast
import androidx.appcompat.app.AppCompatActivity
import androidx.core.view.WindowCompat
import androidx.core.view.WindowInsetsCompat
import androidx.core.view.WindowInsetsControllerCompat
import androidx.media3.common.MediaItem
import androidx.media3.common.MimeTypes
import androidx.media3.common.PlaybackException
import androidx.media3.common.Player
import androidx.media3.datasource.DefaultDataSource
import androidx.media3.datasource.DefaultHttpDataSource
import androidx.media3.exoplayer.ExoPlayer
import androidx.media3.exoplayer.source.DefaultMediaSourceFactory
import androidx.media3.ui.PlayerView

/** Player interno (ExoPlayer): HLS, DASH, TS, MP4, MKV. */
@androidx.annotation.OptIn(androidx.media3.common.util.UnstableApi::class)
class PlayerActivity : AppCompatActivity() {
    companion object {
        fun open(context: Context, media: SniffedMedia) {
            context.startActivity(
                Intent(context, PlayerActivity::class.java)
                    .putExtra("url", media.url)
                    .putExtra("ua", media.userAgent)
                    .putExtra("referer", media.referer)
            )
        }
    }

    private var player: ExoPlayer? = null
    private lateinit var view: PlayerView
    private var position = 0L

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        window.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
        view = PlayerView(this)
        view.setShowSubtitleButton(true)
        setContentView(view)
        WindowCompat.getInsetsController(window, view).apply {
            systemBarsBehavior = WindowInsetsControllerCompat.BEHAVIOR_SHOW_TRANSIENT_BARS_BY_SWIPE
            hide(WindowInsetsCompat.Type.systemBars())
        }
    }

    override fun onStart() {
        super.onStart()
        val url = intent.getStringExtra("url") ?: return finish()
        val userAgent = intent.getStringExtra("ua").orEmpty()
        val referer = intent.getStringExtra("referer").orEmpty()

        val http = DefaultHttpDataSource.Factory().setAllowCrossProtocolRedirects(true)
        if (userAgent.isNotBlank()) http.setUserAgent(userAgent)
        if (referer.isNotBlank()) http.setDefaultRequestProperties(mapOf("Referer" to referer))

        val item = MediaItem.Builder().setUri(Uri.parse(url))
        val path = url.substringBefore('?').lowercase()
        if (url.contains("m3u8", ignoreCase = true)) item.setMimeType(MimeTypes.APPLICATION_M3U8)
        if (path.endsWith(".mpd")) item.setMimeType(MimeTypes.APPLICATION_MPD)

        val exo = ExoPlayer.Builder(this)
            .setMediaSourceFactory(DefaultMediaSourceFactory(DefaultDataSource.Factory(this, http)))
            .setSeekBackIncrementMs(10_000)
            .setSeekForwardIncrementMs(10_000)
            .build()
        exo.addListener(object : Player.Listener {
            private var triedHls = false
            override fun onPlayerError(error: PlaybackException) {
                // Molti link HLS non hanno ".m3u8" nell'indirizzo: si riprova come HLS
                if (!triedHls && error.errorCode == PlaybackException.ERROR_CODE_PARSING_CONTAINER_UNSUPPORTED) {
                    triedHls = true
                    exo.setMediaItem(item.setMimeType(MimeTypes.APPLICATION_M3U8).build())
                    exo.prepare()
                    return
                }
                Toast.makeText(this@PlayerActivity, "Errore: ${error.errorCodeName.removePrefix("ERROR_CODE_")}", Toast.LENGTH_LONG).show()
            }
        })
        player = exo
        view.player = exo
        exo.setMediaItem(item.build())
        if (position > 0) exo.seekTo(position)
        exo.prepare()
        exo.play()
    }

    override fun onStop() {
        player?.let {
            position = if (it.isCurrentMediaItemLive) 0L else it.currentPosition
            it.release()
        }
        player = null
        super.onStop()
    }
}
