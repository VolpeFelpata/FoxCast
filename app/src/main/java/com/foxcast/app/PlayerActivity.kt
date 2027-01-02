package com.foxcast.app

import android.app.PictureInPictureParams
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.content.res.Configuration
import android.graphics.Color
import android.graphics.drawable.ColorDrawable
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.util.Rational
import android.view.Gravity
import android.view.View
import android.view.WindowManager
import android.widget.FrameLayout
import android.widget.ImageButton
import android.widget.Toast
import androidx.appcompat.app.AppCompatActivity
import androidx.core.view.WindowCompat
import androidx.core.view.WindowInsetsCompat
import androidx.core.view.WindowInsetsControllerCompat
import androidx.lifecycle.Lifecycle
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
        fun open(context: Context, media: SniffedMedia, startAt: Long = 0L) {
            context.startActivity(
                Intent(context, PlayerActivity::class.java)
                    .putExtra("url", media.url)
                    .putExtra("startAt", startAt)
                    .putExtra("ua", media.userAgent)
                    .putExtra("referer", media.referer)
            )
        }
    }

    private var player: ExoPlayer? = null
    private lateinit var view: PlayerView
    private var position = 0L
    private var pipButton: View? = null
    private var wasInPip = false

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        window.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
        position = intent.getLongExtra("startAt", 0L)
        view = PlayerView(this)
        view.setShowSubtitleButton(true)
        // Nero pieno ovunque il video non arriva, notch e barre compresi
        view.setBackgroundColor(Color.BLACK)
        view.setShutterBackgroundColor(Color.BLACK)
        window.setBackgroundDrawable(ColorDrawable(Color.BLACK))
        @Suppress("DEPRECATION")
        run {
            window.statusBarColor = Color.BLACK
            window.navigationBarColor = Color.BLACK
        }
        if (Build.VERSION.SDK_INT >= 28) {
            window.attributes = window.attributes.apply {
                layoutInDisplayCutoutMode = WindowManager.LayoutParams.LAYOUT_IN_DISPLAY_CUTOUT_MODE_SHORT_EDGES
            }
        }

        val root = FrameLayout(this)
        root.setBackgroundColor(Color.BLACK)
        root.addView(view, FrameLayout.LayoutParams(-1, -1))
        if (packageManager.hasSystemFeature(PackageManager.FEATURE_PICTURE_IN_PICTURE)) {
            val size = (48 * resources.displayMetrics.density).toInt()
            val pip = ImageButton(this).apply {
                setImageResource(R.drawable.ic_pip)
                setBackgroundColor(Color.TRANSPARENT)
                contentDescription = "Riquadro"
                setOnClickListener { enterPip() }
            }
            root.addView(pip, FrameLayout.LayoutParams(size, size, Gravity.TOP or Gravity.END).apply {
                topMargin = size / 3
                marginEnd = size
            })
            pipButton = pip
            // Il pulsante compare e scompare insieme ai comandi
            view.setControllerVisibilityListener(PlayerView.ControllerVisibilityListener { pip.visibility = it })
        }
        setContentView(root)
        WindowCompat.getInsetsController(window, view).apply {
            systemBarsBehavior = WindowInsetsControllerCompat.BEHAVIOR_SHOW_TRANSIENT_BARS_BY_SWIPE
            hide(WindowInsetsCompat.Type.systemBars())
        }
    }

    private fun enterPip() {
        val video = player?.videoSize
        val params = PictureInPictureParams.Builder()
        if (video != null && video.width > 0 && video.height > 0) {
            // Android accetta solo proporzioni tra 1:2.39 e 2.39:1
            val ratio = (video.width * video.pixelWidthHeightRatio / video.height).coerceIn(0.42f, 2.39f)
            params.setAspectRatio(Rational((ratio * 1000).toInt(), 1000))
        }
        val entered = runCatching { enterPictureInPictureMode(params.build()) }.getOrDefault(false)
        if (!entered) Toast.makeText(this, "Riquadro non disponibile: controlla i permessi dell'app", Toast.LENGTH_LONG).show()
    }

    override fun onPictureInPictureModeChanged(isInPictureInPictureMode: Boolean, newConfig: Configuration) {
        super.onPictureInPictureModeChanged(isInPictureInPictureMode, newConfig)
        wasInPip = isInPictureInPictureMode || wasInPip && lifecycle.currentState == Lifecycle.State.CREATED
        view.useController = !isInPictureInPictureMode
        if (isInPictureInPictureMode) pipButton?.visibility = View.GONE
    }

    // Un nuovo canale scelto mentre il riquadro e' aperto sostituisce quello in corso
    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        val playing = player != null
        releasePlayer() // salva il minutaggio del video precedente
        setIntent(intent)
        position = intent.getLongExtra("startAt", 0L)
        if (playing) startPlayer()
    }

    private fun releasePlayer() {
        player?.let {
            position = if (it.isCurrentMediaItemLive) 0L else it.currentPosition
            val url = this.intent.getStringExtra("url")
            if (url != null && !it.isCurrentMediaItemLive) ResumeStore.save(this, url, it.currentPosition, it.duration)
            it.release()
        }
        player = null
    }

    override fun onStart() {
        super.onStart()
        startPlayer()
    }

    private fun startPlayer() {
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
        releasePlayer()
        super.onStop()
        if (wasInPip) finish() // riquadro chiuso con la X
    }
}
