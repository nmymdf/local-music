package com.archiekuo.localmusic

import android.content.Context
import android.media.AudioFormat
import android.media.MediaCodec
import android.media.MediaExtractor
import android.media.MediaFormat
import android.net.Uri
import java.io.IOException
import java.io.OutputStream
import kotlin.math.abs
import kotlin.math.ceil
import kotlin.math.max
import kotlin.math.min

/** 音波（畫在剪輯畫面上）：peaks 值 0..1，durationMs 是實際解碼出來的長度 */
class Wave(val peaks: FloatArray, val durationMs: Long)

class ClipCancelled : Exception()

/**
 * 解碼任何手機能播的歌（mp3、m4a、aac、flac、ogg、wav…）成 PCM，
 * 再用 LAME 重新編成 mp3。原檔完全不動。
 */
object AudioClip {

    private val MP3_RATES = intArrayOf(48000, 44100, 32000, 24000, 22050, 16000, 12000, 11025, 8000)

    /** 把解碼出來的 PCM 交給 sink：samples 是交錯的 16-bit，frames = 每聲道樣本數 */
    private fun interface Sink {
        fun accept(pcm: ShortArray, frames: Int, sampleRate: Int, channels: Int)
    }

    /**
     * 解碼 [startUs, endUs) 這一段。endUs <= 0 代表到結尾。
     * 精確到樣本：用解碼器給的時間戳去掉前後多出來的部分。
     */
    private fun decode(
        ctx: Context,
        uri: Uri,
        startUs: Long,
        endUs: Long,
        cancel: () -> Boolean,
        sink: Sink,
    ) {
        val ex = MediaExtractor()
        var codec: MediaCodec? = null
        try {
            ex.setDataSource(ctx, uri, null)
            var track = -1
            var fmt: MediaFormat? = null
            for (i in 0 until ex.trackCount) {
                val f = ex.getTrackFormat(i)
                if ((f.getString(MediaFormat.KEY_MIME) ?: "").startsWith("audio/")) {
                    track = i
                    fmt = f
                    break
                }
            }
            if (track < 0 || fmt == null) throw IOException("找不到聲音")
            ex.selectTrack(track)
            if (startUs > 0) ex.seekTo(startUs, MediaExtractor.SEEK_TO_PREVIOUS_SYNC)
            val mime = fmt.getString(MediaFormat.KEY_MIME)!!
            val c = MediaCodec.createDecoderByType(mime)
            codec = c
            c.configure(fmt, null, null, 0)
            c.start()

            var sampleRate = if (fmt.containsKey(MediaFormat.KEY_SAMPLE_RATE)) fmt.getInteger(MediaFormat.KEY_SAMPLE_RATE) else 44100
            var channels = if (fmt.containsKey(MediaFormat.KEY_CHANNEL_COUNT)) fmt.getInteger(MediaFormat.KEY_CHANNEL_COUNT) else 2
            var isFloat = false
            val info = MediaCodec.BufferInfo()
            var inputDone = false
            var outputDone = false
            var pcm = ShortArray(0)
            var stall = 0
            while (!outputDone) {
                if (cancel()) throw ClipCancelled()
                if (!inputDone) {
                    val ii = c.dequeueInputBuffer(10_000)
                    if (ii >= 0) {
                        val buf = c.getInputBuffer(ii)!!
                        val n = ex.readSampleData(buf, 0)
                        if (n < 0) {
                            c.queueInputBuffer(ii, 0, 0, 0, MediaCodec.BUFFER_FLAG_END_OF_STREAM)
                            inputDone = true
                        } else {
                            c.queueInputBuffer(ii, 0, n, ex.sampleTime, 0)
                            ex.advance()
                        }
                    }
                }
                val oi = c.dequeueOutputBuffer(info, 10_000)
                when {
                    oi == MediaCodec.INFO_OUTPUT_FORMAT_CHANGED -> {
                        val of = c.outputFormat
                        if (of.containsKey(MediaFormat.KEY_SAMPLE_RATE)) sampleRate = of.getInteger(MediaFormat.KEY_SAMPLE_RATE)
                        if (of.containsKey(MediaFormat.KEY_CHANNEL_COUNT)) channels = of.getInteger(MediaFormat.KEY_CHANNEL_COUNT)
                        isFloat = of.containsKey(MediaFormat.KEY_PCM_ENCODING) &&
                            of.getInteger(MediaFormat.KEY_PCM_ENCODING) == AudioFormat.ENCODING_PCM_FLOAT
                    }

                    oi >= 0 -> {
                        stall = 0
                        val ob = c.getOutputBuffer(oi)
                        if (ob != null && info.size > 0 && channels > 0) {
                            ob.position(info.offset)
                            ob.limit(info.offset + info.size)
                            val bytesPer = if (isFloat) 4 else 2
                            val total = info.size / bytesPer
                            val frames = total / channels
                            if (pcm.size < total) pcm = ShortArray(total)
                            if (isFloat) {
                                val fb = ob.order(java.nio.ByteOrder.nativeOrder()).asFloatBuffer()
                                for (k in 0 until frames * channels) {
                                    val v = (fb.get() * 32767f).toInt().coerceIn(-32768, 32767)
                                    pcm[k] = v.toShort()
                                }
                            } else {
                                ob.order(java.nio.ByteOrder.nativeOrder()).asShortBuffer().get(pcm, 0, frames * channels)
                            }
                            val bufStartUs = info.presentationTimeUs
                            // 這一塊裡面「要」的範圍
                            val first = if (startUs > bufStartUs) ceil((startUs - bufStartUs) * sampleRate / 1e6).toInt() else 0
                            val last = if (endUs > 0) min(frames, ceil((endUs - bufStartUs) * sampleRate / 1e6).toInt()) else frames
                            if (last > first) {
                                if (first == 0) {
                                    sink.accept(pcm, last, sampleRate, channels)
                                } else {
                                    val part = pcm.copyOfRange(first * channels, last * channels)
                                    sink.accept(part, last - first, sampleRate, channels)
                                }
                            }
                            if (endUs > 0 && bufStartUs + frames * 1_000_000L / sampleRate >= endUs) outputDone = true
                        }
                        c.releaseOutputBuffer(oi, false)
                        if (info.flags and MediaCodec.BUFFER_FLAG_END_OF_STREAM != 0) outputDone = true
                    }

                    oi == MediaCodec.INFO_TRY_AGAIN_LATER -> {
                        if (inputDone && ++stall > 300) outputDone = true // 解碼器不吐東西了就收工
                    }
                }
            }
        } finally {
            try { codec?.stop() } catch (_: Exception) {}
            try { codec?.release() } catch (_: Exception) {}
            ex.release()
        }
    }

    /** 掃一遍整首歌，產生 bins 條音波 */
    fun waveform(
        ctx: Context,
        uri: Uri,
        durationHintMs: Long,
        bins: Int = 240,
        cancel: () -> Boolean = { false },
    ): Wave {
        val peaks = FloatArray(bins)
        var seenFrames = 0L
        var rate = 44100
        // 長度不確定時先收成小段，最後再合併
        val chunk = ArrayList<Float>()
        val chunkFrames = 2048
        var acc = 0f
        var accN = 0
        decode(ctx, uri, 0, 0, cancel) { pcm, frames, sr, ch ->
            rate = sr
            for (f in 0 until frames) {
                var m = 0
                for (c in 0 until min(ch, 2)) m = max(m, abs(pcm[f * ch + c].toInt()))
                acc = max(acc, m / 32768f)
                if (++accN >= chunkFrames) {
                    chunk.add(acc)
                    acc = 0f
                    accN = 0
                }
            }
            seenFrames += frames
        }
        if (accN > 0) chunk.add(acc)
        val real = if (rate > 0) seenFrames * 1000L / rate else durationHintMs
        if (chunk.isEmpty()) return Wave(peaks, real)
        for (i in chunk.indices) {
            val b = min(bins - 1, (i.toLong() * bins / chunk.size).toInt())
            peaks[b] = max(peaks[b], chunk[i])
        }
        val mx = peaks.max()
        if (mx > 0f) for (i in peaks.indices) peaks[i] = peaks[i] / mx
        return Wave(peaks, real)
    }

    internal fun decodeForTest(ctx: Context, uri: Uri, fromMs: Long, toMs: Long, f: (ShortArray, Int, Int) -> Unit) {
        decode(ctx, uri, fromMs * 1000, toMs * 1000, { false }) { pcm, frames, _, ch -> f(pcm, frames, ch) }
    }

    private fun pickRate(inRate: Int): Int =
        if (inRate > 48000) 48000 else (MP3_RATES.firstOrNull { it <= inRate } ?: 8000).let { if (inRate in MP3_RATES) inRate else it }

    /**
     * 剪出 [startMs, endMs] 這一段，編成 mp3 寫到 out。
     * fadeMs > 0 時，開頭淡入、結尾淡出各 fadeMs 毫秒。
     * 回傳實際寫出的長度（毫秒）。
     */
    @Synchronized
    fun clipToMp3(
        ctx: Context,
        uri: Uri,
        startMs: Long,
        endMs: Long,
        out: OutputStream,
        bitrateKbps: Int = 192,
        fadeMs: Int = 0,
        onProgress: (Float) -> Unit = {},
        cancel: () -> Boolean = { false },
    ): Long {
        require(endMs > startMs) { "結尾要比開頭晚" }
        var started = false
        var encRate = 0
        var written = 0L
        var frames = 0L
        val totalGuess = (endMs - startMs)
        var mp3 = ByteArray(0)
        var bufL = ShortArray(0)
        var bufR = ShortArray(0)
        try {
            decode(ctx, uri, startMs * 1000, endMs * 1000, cancel) { pcm, n, sr, ch ->
                if (!started) {
                    encRate = pickRate(sr)
                    LameEncoder.init(sr, if (ch == 1) 1 else 2, encRate, bitrateKbps, 2)
                    started = true
                }
                if (bufL.size < n) {
                    bufL = ShortArray(n)
                    bufR = ShortArray(n)
                    mp3 = ByteArray(7200 + (n * 1.25).toInt() + 1024)
                }
                val fadeFrames = (fadeMs.toLong() * sr / 1000).toInt()
                val totalFrames = totalGuess * sr / 1000
                for (f in 0 until n) {
                    var l = pcm[f * ch].toInt()
                    var r = if (ch >= 2) pcm[f * ch + 1].toInt() else l
                    if (fadeFrames > 0) {
                        val pos = frames + f
                        var g = 1f
                        if (pos < fadeFrames) g = pos.toFloat() / fadeFrames
                        val left = totalFrames - pos
                        if (left < fadeFrames) g = min(g, max(0f, left.toFloat() / fadeFrames))
                        l = (l * g).toInt()
                        r = (r * g).toInt()
                    }
                    bufL[f] = l.toShort()
                    bufR[f] = r.toShort()
                }
                val bytes = LameEncoder.encode(bufL, bufR, n, mp3)
                if (bytes < 0) throw IOException("編碼失敗 ($bytes)")
                if (bytes > 0) out.write(mp3, 0, bytes)
                frames += n
                written = frames * 1000L / sr
                onProgress((written.toFloat() / totalGuess).coerceIn(0f, 1f))
            }
            if (!started) throw IOException("這一段沒有聲音")
            val tail = ByteArray(7200)
            val t = LameEncoder.flush(tail)
            if (t > 0) out.write(tail, 0, t)
            out.flush()
            return written
        } finally {
            if (started) LameEncoder.close()
        }
    }
}

/** 測試用：把一段解碼成 16-bit 單聲道（左聲道）原始樣本 */
object AudioClipTestHook {
    fun decodeRaw(ctx: Context, uri: Uri, fromMs: Long, toMs: Long): ShortArray {
        val out = ArrayList<Short>()
        AudioClip.decodeForTest(ctx, uri, fromMs, toMs) { pcm, frames, ch ->
            for (f in 0 until frames) out.add(pcm[f * ch])
        }
        return out.toShortArray()
    }
}
