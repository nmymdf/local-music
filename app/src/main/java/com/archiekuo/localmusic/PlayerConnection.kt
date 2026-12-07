package com.archiekuo.localmusic

import android.content.ComponentName
import android.content.Context
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import androidx.media3.session.SessionCommand
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.core.content.ContextCompat
import androidx.media3.common.C
import androidx.media3.common.MediaItem
import androidx.media3.common.MediaMetadata
import androidx.media3.common.Player
import androidx.media3.session.MediaController
import androidx.media3.session.SessionToken
import com.google.common.util.concurrent.ListenableFuture

/** 畫面和播放服務之間的橋：畫面只看這裡的狀態 */
class PlayerConnection(private val context: Context) {

    var controller by mutableStateOf<MediaController?>(null)
        private set
    var isPlaying by mutableStateOf(false)
        private set
    var currentId by mutableStateOf<Long?>(null)
        private set
    var positionMs by mutableLongStateOf(0L)
        private set
    var durationMs by mutableLongStateOf(0L)
        private set
    var shuffle by mutableStateOf(false)
        private set
    var repeatMode by mutableIntStateOf(Player.REPEAT_MODE_OFF)
        private set
    var nextLabel by mutableStateOf("")
        private set
    var speed by mutableFloatStateOf(1f)
        private set
    /** 沒有「記住速度」的歌，用這個（最後一次手動調的速度） */
    var sessionSpeed: Float = 1f

    /** 睡眠計時：到這個時間就暫停（0 = 沒設定）；sleepAfterTrack = 播完這首就暫停 */
    var sleepEndMs by mutableLongStateOf(0L)
    var sleepAfterTrack by mutableStateOf(false)
    var sleepTrackId: Long? = null

    /** A-B 重複：abA、abB 是這首歌的兩個時間點（毫秒），-1 = 沒設 */
    var abA by mutableLongStateOf(-1L)
        private set
    var abB by mutableLongStateOf(-1L)
        private set
    private var abSongId: Long? = null

    /** 試聽用：播到這個時間就暫停（0 = 不用） */
    private var stopAtMs = 0L
    private val handler = Handler(Looper.getMainLooper())
    private var ticking = false
    private val ticker = object : Runnable {
        override fun run() {
            ticking = false
            val c = controller ?: return
            val pos = c.currentPosition
            if (c.isPlaying) {
                if (stopAtMs > 0 && pos >= stopAtMs) {
                    c.pause()
                    stopAtMs = 0L
                } else if (abA >= 0 && abB > abA && pos >= abB) {
                    c.seekTo(abA)
                }
            }
            positionMs = c.currentPosition
            if (abB > abA || stopAtMs > 0) startTicker()
        }
    }

    private fun startTicker() {
        if (ticking) return
        ticking = true
        handler.postDelayed(ticker, 100)
    }

    private var future: ListenableFuture<MediaController>? = null

    private val listener = object : Player.Listener {
        override fun onEvents(player: Player, events: Player.Events) {
            sync(player)
        }
    }

    private fun sync(p: Player) {
        isPlaying = p.isPlaying
        currentId = p.currentMediaItem?.mediaId?.toLongOrNull()
        if (abSongId != null && abSongId != currentId) {
            abA = -1L; abB = -1L; abSongId = null
        }
        durationMs = if (p.duration == C.TIME_UNSET) 0L else p.duration
        positionMs = p.currentPosition
        shuffle = p.shuffleModeEnabled
        repeatMode = p.repeatMode
        speed = p.playbackParameters.speed
        val n = p.nextMediaItemIndex
        nextLabel = if (n != C.INDEX_UNSET && n < p.mediaItemCount) {
            val m = p.getMediaItemAt(n).mediaMetadata
            val t = m.title?.toString() ?: ""
            val a = m.artist?.toString() ?: ""
            if (a.isBlank()) t else "$t · $a"
        } else {
            ""
        }
    }

    fun connect() {
        val token = SessionToken(context, ComponentName(context, PlaybackService::class.java))
        val f = MediaController.Builder(context, token).buildAsync()
        future = f
        f.addListener({
            try {
                val c = f.get()
                controller = c
                c.addListener(listener)
                sync(c)
            } catch (e: Exception) {
                // 連不上播放服務就先不動
            }
        }, ContextCompat.getMainExecutor(context))
    }

    fun release() {
        future?.let { MediaController.releaseFuture(it) }
        future = null
        controller = null
    }

    fun refreshPosition() {
        controller?.let { sync(it) }
    }

    fun playList(songs: List<Song>, index: Int) {
        val c = controller ?: return
        if (songs.isEmpty()) return
        val items = songs.map { item(it) }
        stopAtMs = 0L
        c.setMediaItems(items, index.coerceIn(0, items.size - 1), 0L)
        c.prepare()
        c.play()
    }

    private fun item(s: Song): MediaItem =
        MediaItem.Builder()
            .setMediaId(s.id.toString())
            .setUri(s.uri)
            .setMediaMetadata(
                MediaMetadata.Builder()
                    .setTitle(s.title)
                    .setArtist(s.artistLabel)
                    .build()
            )
            .build()

    fun toggle() {
        val c = controller ?: return
        if (c.isPlaying) c.pause() else c.play()
    }

    fun next() {
        controller?.seekToNextMediaItem()
    }

    fun prev() {
        controller?.seekToPrevious()
    }

    fun seekTo(ms: Long) {
        controller?.seekTo(ms)
    }

    fun toggleShuffle() {
        val c = controller ?: return
        c.shuffleModeEnabled = !c.shuffleModeEnabled
    }

    fun cycleRepeat() {
        val c = controller ?: return
        c.repeatMode = when (c.repeatMode) {
            Player.REPEAT_MODE_OFF -> Player.REPEAT_MODE_ALL
            Player.REPEAT_MODE_ALL -> Player.REPEAT_MODE_ONE
            else -> Player.REPEAT_MODE_OFF
        }
    }

    /** 播放速度：只微調，0.50～2.00，每次 0.01；音高不變 */
    fun applySpeed(x: Float) {
        val c = controller ?: return
        val v = (Math.round(x.coerceIn(0.5f, 2f) * 100) / 100f)
        c.setPlaybackSpeed(v)
        speed = v
    }

    fun setSleepMinutes(min: Int) {
        sleepAfterTrack = false
        sleepEndMs = System.currentTimeMillis() + min * 60_000L
    }

    fun setSleepAfterTrack() {
        sleepEndMs = 0L
        sleepTrackId = currentId
        sleepAfterTrack = true
    }

    fun clearSleep() {
        sleepEndMs = 0L
        sleepAfterTrack = false
    }

    fun pauseNow() {
        controller?.pause()
    }

    /** 播放佇列：目前這一首之後的歌（最多 30 首） */
    fun upcoming(): List<Pair<Int, String>> {
        val c = controller ?: return emptyList()
        val out = ArrayList<Pair<Int, String>>()
        val start = c.currentMediaItemIndex + 1
        var i = start
        while (i < c.mediaItemCount && out.size < 30) {
            val m = c.getMediaItemAt(i).mediaMetadata
            val t = m.title?.toString() ?: ""
            val a = m.artist?.toString() ?: ""
            out.add(i to (if (a.isBlank()) t else "$t · $a"))
            i++
        }
        return out
    }

    fun playIndex(i: Int) {
        val c = controller ?: return
        c.seekTo(i, 0L)
        c.play()
    }

    fun stopAndClear() {
        val c = controller ?: return
        c.stop()
        c.clearMediaItems()
    }

    // ---------------- v3.0 ----------------

    /** 下一首播這個 */
    fun playNext(song: Song) {
        val c = controller ?: return
        if (c.mediaItemCount == 0) {
            playList(listOf(song), 0)
        } else {
            c.addMediaItem(c.currentMediaItemIndex + 1, item(song))
        }
    }

    /** 加到播放佇列最後面 */
    fun addToQueue(song: Song) {
        val c = controller ?: return
        if (c.mediaItemCount == 0) playList(listOf(song), 0) else c.addMediaItem(item(song))
    }

    fun moveQueue(from: Int, to: Int) {
        val c = controller ?: return
        if (from in 0 until c.mediaItemCount && to in 0 until c.mediaItemCount && from != to) c.moveMediaItem(from, to)
    }

    fun removeFromQueue(index: Int) {
        val c = controller ?: return
        if (index in 0 until c.mediaItemCount && index != c.currentMediaItemIndex) c.removeMediaItem(index)
    }

    // ---- A-B 重複 ----

    fun markA() {
        abSongId = currentId
        abA = positionMs
        if (abB <= abA) abB = -1L
        startTicker()
    }

    fun markB() {
        if (positionMs <= abA + 300) return
        abSongId = currentId
        abB = positionMs
        startTicker()
    }

    fun setAB(a: Long, b: Long) {
        if (b <= a) return
        abSongId = currentId
        abA = a
        abB = b
        startTicker()
    }

    fun clearAB() {
        abA = -1L
        abB = -1L
        abSongId = null
    }

    /** 試聽一段：從 a 播到 b 就停 */
    fun preview(a: Long, b: Long) {
        val c = controller ?: return
        stopAtMs = b
        c.seekTo(a)
        c.play()
        startTicker()
    }

    fun cancelPreview() {
        stopAtMs = 0L
    }

    /** 設定改了（音效、淡入淡出），通知播放服務重新套用 */
    fun refreshSettings() {
        val c = controller ?: return
        try {
            c.sendCustomCommand(SessionCommand(PlaybackService.CMD_REFRESH, Bundle.EMPTY), Bundle.EMPTY)
        } catch (_: Exception) {
        }
    }

    private var restored = false

    /** 開 app 後，把上次的播放佇列和位置接回來（不會自動播放） */
    fun restoreIfNeeded(all: List<Song>) {
        if (restored) return
        val c = controller ?: return
        restored = true
        if (c.mediaItemCount > 0) return
        val r = Prefs.loadResume(context) ?: return
        val byId = all.associateBy { it.id }
        val songs = r.ids.mapNotNull { byId[it] }
        if (songs.isEmpty()) return
        val idx = songs.indexOfFirst { it.id == r.currentId }.let { if (it < 0) 0 else it }
        val pos = if (songs[idx].id == r.currentId) r.posMs else 0L
        c.setMediaItems(songs.map { item(it) }, idx, pos)
        c.prepare()
    }
}
