package com.archiekuo.localmusic

import android.media.MediaCodec
import android.media.MediaCodecInfo
import android.media.MediaExtractor
import android.media.MediaFormat
import android.media.MediaMuxer
import java.io.File
import java.io.FileOutputStream
import kotlin.math.PI
import kotlin.math.sin

/** 測試用：做出「先靜音 silentMs，再 440Hz 音 toneMs」的假歌（mp3 或 m4a） */
object TestAudio {
    const val RATE = 44100

    fun pcm(silentMs: Int, toneMs: Int, channels: Int = 2): ShortArray {
        val frames = (silentMs + toneMs) * RATE / 1000
        val out = ShortArray(frames * channels)
        val silentFrames = silentMs * RATE / 1000
        for (f in silentFrames until frames) {
            val v = (sin(2 * PI * 440 * f / RATE) * 12000).toInt().toShort()
            for (c in 0 until channels) out[f * channels + c] = v
        }
        return out
    }

    fun makeMp3(file: File, silentMs: Int, toneMs: Int): File {
        val data = pcm(silentMs, toneMs, 2)
        val n = data.size / 2
        val l = ShortArray(n) { data[it * 2] }
        val r = ShortArray(n) { data[it * 2 + 1] }
        FileOutputStream(file).use { out ->
            LameEncoder.init(RATE, 2, RATE, 128, 5)
            val buf = ByteArray(7200 + (n * 1.25).toInt())
            val b = LameEncoder.encode(l, r, n, buf)
            if (b > 0) out.write(buf, 0, b)
            val t = ByteArray(7200)
            val f = LameEncoder.flush(t)
            if (f > 0) out.write(t, 0, f)
            LameEncoder.close()
        }
        return file
    }

    fun makeM4a(file: File, silentMs: Int, toneMs: Int): File {
        val data = pcm(silentMs, toneMs, 2)
        val fmt = MediaFormat.createAudioFormat(MediaFormat.MIMETYPE_AUDIO_AAC, RATE, 2).apply {
            setInteger(MediaFormat.KEY_AAC_PROFILE, MediaCodecInfo.CodecProfileLevel.AACObjectLC)
            setInteger(MediaFormat.KEY_BIT_RATE, 128_000)
            setInteger(MediaFormat.KEY_MAX_INPUT_SIZE, 16384)
        }
        val enc = MediaCodec.createEncoderByType(MediaFormat.MIMETYPE_AUDIO_AAC)
        enc.configure(fmt, null, null, MediaCodec.CONFIGURE_FLAG_ENCODE)
        enc.start()
        val mux = MediaMuxer(file.absolutePath, MediaMuxer.OutputFormat.MUXER_OUTPUT_MPEG_4)
        var track = -1
        var muxStarted = false
        val info = MediaCodec.BufferInfo()
        var pos = 0 // 以 short 為單位
        var inDone = false
        var outDone = false
        while (!outDone) {
            if (!inDone) {
                val ii = enc.dequeueInputBuffer(10_000)
                if (ii >= 0) {
                    val ib = enc.getInputBuffer(ii)!!
                    ib.clear()
                    val shorts = minOf(data.size - pos, ib.capacity() / 2)
                    val ptsUs = (pos / 2).toLong() * 1_000_000L / RATE
                    if (shorts <= 0) {
                        enc.queueInputBuffer(ii, 0, 0, ptsUs, MediaCodec.BUFFER_FLAG_END_OF_STREAM)
                        inDone = true
                    } else {
                        ib.order(java.nio.ByteOrder.nativeOrder()).asShortBuffer().put(data, pos, shorts)
                        enc.queueInputBuffer(ii, 0, shorts * 2, ptsUs, 0)
                        pos += shorts
                    }
                }
            }
            val oi = enc.dequeueOutputBuffer(info, 10_000)
            if (oi == MediaCodec.INFO_OUTPUT_FORMAT_CHANGED) {
                track = mux.addTrack(enc.outputFormat)
                mux.start()
                muxStarted = true
            } else if (oi >= 0) {
                val ob = enc.getOutputBuffer(oi)!!
                if (info.flags and MediaCodec.BUFFER_FLAG_CODEC_CONFIG != 0) info.size = 0
                if (info.size > 0 && muxStarted) {
                    ob.position(info.offset)
                    ob.limit(info.offset + info.size)
                    mux.writeSampleData(track, ob, info)
                }
                enc.releaseOutputBuffer(oi, false)
                if (info.flags and MediaCodec.BUFFER_FLAG_END_OF_STREAM != 0) outDone = true
            }
        }
        enc.stop(); enc.release()
        mux.stop(); mux.release()
        return file
    }

    /** 讀檔案資訊：mime 和長度（毫秒） */
    fun probe(file: File): Pair<String, Long> {
        val ex = MediaExtractor()
        ex.setDataSource(file.absolutePath)
        var mime = ""
        var dur = 0L
        for (i in 0 until ex.trackCount) {
            val f = ex.getTrackFormat(i)
            val m = f.getString(MediaFormat.KEY_MIME) ?: ""
            if (m.startsWith("audio/")) {
                mime = m
                if (f.containsKey(MediaFormat.KEY_DURATION)) dur = f.getLong(MediaFormat.KEY_DURATION) / 1000
            }
        }
        ex.release()
        return mime to dur
    }
}
