package com.xiaohei.tv

import android.app.Activity
import android.os.Bundle
import android.util.Log
import androidx.media3.common.MediaItem
import androidx.media3.common.PlaybackException
import androidx.media3.common.Player
import androidx.media3.datasource.DataSource
import androidx.media3.exoplayer.ExoPlayer
import androidx.media3.exoplayer.source.ProgressiveMediaSource
import androidx.media3.ui.PlayerView
import com.hongguotv.core.ContentRepository
import com.hongguotv.core.RemoteVideo
import com.hongguotv.nativeapp.VideoDataSource
import kotlin.concurrent.thread

/** Debug-only end-to-end check against the same catalog and media paths used by the app. */
class HongguoSmokeActivity : Activity() {
    private var player: ExoPlayer? = null
    private var media: RemoteVideo? = null
    private val verifyProgress = object : Runnable {
        override fun run() {
            val current = player ?: return
            if (current.currentPosition >= 1_000 && current.videoSize.width > 0) {
                Log.i(TAG, "PLAYBACK_OK")
                finish()
            } else {
                window.decorView.postDelayed(this, 250)
            }
        }
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        val view = PlayerView(this)
        setContentView(view)
        thread(name = "hongguo-smoke") {
            try {
                val repository = ContentRepository()
                val titles = repository.home().items
                check(titles.isNotEmpty()) { "empty catalog" }
                // Sample the first series with enough episodes to test beyond a short preview list.
                val detail = titles.take(4).asSequence()
                    .mapNotNull { runCatching { repository.detail(it.id) }.getOrNull() }
                    .firstOrNull { it.episodes.size >= 4 }
                    ?: error("no catalog title returned a complete episode list")
                val info = repository.stream(detail.episodes[3])
                val prepared = RemoteVideo(repository.http, info).prepare()
                runOnUiThread {
                    if (isFinishing || isDestroyed) {
                        prepared.close()
                        return@runOnUiThread
                    }
                    media = prepared
                    val factory = DataSource.Factory { VideoDataSource(prepared) }
                    val item = MediaItem.fromUri(info.url)
                    val exo = ExoPlayer.Builder(this).build()
                    player = exo
                    view.player = exo
                    exo.addListener(object : Player.Listener {
                        override fun onPlayerError(error: PlaybackException) {
                            Log.e(TAG, "FAILED ${error.errorCodeName}")
                            finish()
                        }
                    })
                    exo.setMediaSource(ProgressiveMediaSource.Factory(factory).createMediaSource(item))
                    exo.prepare()
                    exo.play()
                    window.decorView.post(verifyProgress)
                }
            } catch (failure: Exception) {
                Log.e(TAG, "FAILED ${failure.javaClass.simpleName}")
                runOnUiThread { finish() }
            }
        }
    }

    override fun onDestroy() {
        window.decorView.removeCallbacks(verifyProgress)
        player?.release()
        media?.close()
        super.onDestroy()
    }

    private companion object {
        const val TAG = "HongguoSmoke"
    }
}
