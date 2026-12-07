package com.archiekuo.localmusic

import android.media.audiofx.BassBoost
import android.media.audiofx.Equalizer
import android.media.audiofx.LoudnessEnhancer
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import androidx.media3.common.AudioAttributes
import androidx.media3.common.C
import androidx.media3.common.Player
import androidx.media3.exoplayer.ExoPlayer
import androidx.media3.session.MediaSession
import androidx.media3.session.MediaSessionService
import androidx.media3.session.SessionCommand
import androidx.media3.session.SessionResult
import com.google.common.util.concurrent.Futures
import com.google.common.util.concurrent.ListenableFuture

/** 背景播放＋鎖屏／通知列／藍牙耳機控制＋音效＋淡入淡出＋記住播放位置＋桌面小工具 */
class PlaybackService : MediaSessionService() {

    companion object {
        const val CMD_REFRESH = "refreshSettings"
        private const val FADE_IN_MS = 1500L
        private const val FADE_OUT_MS = 3000L
    }

    private var session: MediaSession? = null
    private lateinit var player: ExoPlayer
    private val handler = Handler(Looper.getMainLooper())

    private var eq: Equalizer? = null
    private var loud: LoudnessEnhancer? = null
    private var bass: BassBoost? = null
    private var fxSession = 0
    private var fadeOn = false
    private var ticks = 0

    private val tick = object : Runnable {
        override fun run() {
            try {
                applyFade()
                if (++ticks % 30 == 0 && player.isPlaying) saveResume() // 播放中每 3 秒存一次
            } catch (_: Exception) {
            }
            handler.postDelayed(this, 100)
        }
    }

    private val callback = object : MediaSession.Callback {
        override fun onConnect(session: MediaSession, controller: MediaSession.ControllerInfo): MediaSession.ConnectionResult {
            val cmds = MediaSession.ConnectionResult.DEFAULT_SESSION_COMMANDS.buildUpon()
                .add(SessionCommand(CMD_REFRESH, Bundle.EMPTY))
                .build()
            return MediaSession.ConnectionResult.AcceptedResultBuilder(session)
                .setAvailableSessionCommands(cmds)
                .build()
        }

        override fun onCustomCommand(
            session: MediaSession,
            controller: MediaSession.ControllerInfo,
            customCommand: SessionCommand,
            args: Bundle,
        ): ListenableFuture<SessionResult> {
            if (customCommand.customAction == CMD_REFRESH) {
                applyFx()
                return Futures.immediateFuture(SessionResult(SessionResult.RESULT_SUCCESS))
            }
            return super.onCustomCommand(session, controller, customCommand, args)
        }
    }

    private val listener = object : Player.Listener {
        override fun onAudioSessionIdChanged(audioSessionId: Int) {
            attachFx(audioSessionId)
        }

        override fun onEvents(p: Player, events: Player.Events) {
            if (events.containsAny(
                    Player.EVENT_MEDIA_ITEM_TRANSITION, Player.EVENT_IS_PLAYING_CHANGED,
                    Player.EVENT_PLAYBACK_STATE_CHANGED, Player.EVENT_TIMELINE_CHANGED,
                )
            ) {
                pushWidget()
            }
            if (events.containsAny(
                    Player.EVENT_MEDIA_ITEM_TRANSITION, Player.EVENT_IS_PLAYING_CHANGED, Player.EVENT_TIMELINE_CHANGED,
                    Player.EVENT_SHUFFLE_MODE_ENABLED_CHANGED, Player.EVENT_REPEAT_MODE_CHANGED,
                )
            ) {
                saveResume()
            }
            if (events.containsAny(Player.EVENT_SHUFFLE_MODE_ENABLED_CHANGED, Player.EVENT_REPEAT_MODE_CHANGED)) {
                Prefs.saveModes(this@PlaybackService, p.shuffleModeEnabled, p.repeatMode)
            }
        }
    }

    override fun onCreate() {
        super.onCreate()
        player = ExoPlayer.Builder(this)
            .setAudioAttributes(
                AudioAttributes.Builder()
                    .setUsage(C.USAGE_MEDIA)
                    .setContentType(C.AUDIO_CONTENT_TYPE_MUSIC)
                    .build(),
                true,
            )
            .setHandleAudioBecomingNoisy(true)
            .build()
        player.shuffleModeEnabled = Prefs.shuffle(this)
        player.repeatMode = Prefs.repeat(this)
        player.addListener(listener)
        session = MediaSession.Builder(this, player).setCallback(callback).build()
        fadeOn = Prefs.fade(this)
        attachFx(player.audioSessionId)
        handler.post(tick)
    }

    override fun onGetSession(controllerInfo: MediaSession.ControllerInfo): MediaSession? = session

    // ---------------- 音效 ----------------

    private fun releaseFx() {
        try { eq?.release() } catch (_: Exception) {}
        try { loud?.release() } catch (_: Exception) {}
        try { bass?.release() } catch (_: Exception) {}
        eq = null; loud = null; bass = null
    }

    private fun attachFx(sessionId: Int) {
        if (sessionId == 0 || sessionId == C.AUDIO_SESSION_ID_UNSET) return
        if (sessionId == fxSession && (eq != null || loud != null || bass != null)) {
            applyFx()
            return
        }
        releaseFx()
        fxSession = sessionId
        try { eq = Equalizer(0, sessionId) } catch (_: Exception) {}
        try { loud = LoudnessEnhancer(sessionId) } catch (_: Exception) {}
        try { bass = BassBoost(0, sessionId) } catch (_: Exception) {}
        applyFx()
    }

    private fun applyFx() {
        fadeOn = Prefs.fade(this)
        if (!fadeOn) player.volume = 1f
        val preset = Prefs.eqPreset(this)
        try {
            eq?.let { e ->
                val range = e.bandLevelRange // 毫貝
                for (b in 0 until e.numberOfBands) {
                    val hz = e.getCenterFreq(b.toShort()) / 1000
                    val mb = (FxPresets.gainDb(preset, hz) * 100).toInt().coerceIn(range[0].toInt(), range[1].toInt())
                    e.setBandLevel(b.toShort(), mb.toShort())
                }
                e.enabled = preset != 0
            }
        } catch (_: Exception) {}
        try {
            loud?.let { l ->
                val db = Prefs.gainDb(this)
                l.setTargetGain(db * 100)
                l.enabled = db > 0
            }
        } catch (_: Exception) {}
        try {
            bass?.let { b ->
                if (b.strengthSupported) b.setStrength(if (Prefs.bass(this)) 800 else 0)
                b.enabled = Prefs.bass(this)
            }
        } catch (_: Exception) {}
    }

    // ---------------- 淡入淡出 ----------------

    private fun applyFade() {
        if (!fadeOn || !player.isPlaying) return
        val pos = player.currentPosition
        val dur = player.duration
        var v = 1f
        if (pos < FADE_IN_MS) v = pos.toFloat() / FADE_IN_MS
        if (dur != C.TIME_UNSET && dur > 0) {
            val left = dur - pos
            if (left < FADE_OUT_MS) v = minOf(v, (left.toFloat() / FADE_OUT_MS))
        }
        player.volume = v.coerceIn(0.02f, 1f)
    }

    // ---------------- 記住播放位置 ----------------

    private fun saveResume() {
        try {
            val n = player.mediaItemCount
            if (n == 0) return
            val ids = ArrayList<Long>(n)
            for (i in 0 until n) player.getMediaItemAt(i).mediaId.toLongOrNull()?.let { ids.add(it) }
            val cur = player.currentMediaItem?.mediaId?.toLongOrNull() ?: return
            Prefs.saveResume(this, ids, cur, player.currentPosition)
        } catch (_: Exception) {
        }
    }

    // ---------------- 桌面小工具 ----------------

    private fun pushWidget() {
        try {
            val m = player.currentMediaItem?.mediaMetadata
            PlayerWidget.push(this, m?.title?.toString() ?: "", m?.artist?.toString() ?: "", player.isPlaying)
        } catch (_: Exception) {
        }
    }

    override fun onDestroy() {
        handler.removeCallbacks(tick)
        saveResume()
        releaseFx()
        session?.let {
            it.player.release()
            it.release()
        }
        session = null
        super.onDestroy()
    }
}
