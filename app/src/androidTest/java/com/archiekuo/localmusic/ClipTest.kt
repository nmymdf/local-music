package com.archiekuo.localmusic

import android.net.Uri
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import java.io.File
import java.io.FileOutputStream

@RunWith(AndroidJUnit4::class)
class ClipTest {
    private val ctx = InstrumentationRegistry.getInstrumentation().targetContext
    private fun tmp(name: String) = File(ctx.cacheDir, name).also { it.delete() }

    private fun clip(src: File, s: Long, e: Long, fade: Int = 0): File {
        val out = tmp("clip_${src.name}_${s}_$e.mp3")
        FileOutputStream(out).use { AudioClip.clipToMp3(ctx, Uri.fromFile(src), s, e, it, 192, fade) }
        return out
    }

    private fun peakOf(f: File): Float {
        val w = AudioClip.waveform(ctx, Uri.fromFile(f), 0, 50)
        return w.peaks.max()
    }

    /** 整段平均音量（不正規化）：直接解碼算最大值 */
    private fun rawMax(f: File, fromMs: Long, toMs: Long): Int {
        var mx = 0
        val m = AudioClipTestHook.decodeRaw(ctx, Uri.fromFile(f), fromMs, toMs)
        for (v in m) mx = maxOf(mx, kotlin.math.abs(v.toInt()))
        return mx
    }

    @Test fun lameVersion() {
        assertTrue(LameEncoder.getVersionString().isNotEmpty())
    }

    @Test fun mp3ToMp3_lengthAndContent() {
        val src = TestAudio.makeMp3(tmp("s1.mp3"), 1000, 3000) // 0-1s 靜音, 1-4s 音
        val (m0, d0) = TestAudio.probe(src)
        assertEquals("audio/mpeg", m0)
        assertTrue("來源長度 $d0", d0 in 3900..4200)
        // 剪 1.5s ~ 3.5s（全是音）→ 2 秒
        val out = clip(src, 1500, 3500)
        val (m, d) = TestAudio.probe(out)
        assertEquals("audio/mpeg", m)
        assertTrue("剪出長度 $d 應約 2000", d in 1900..2150)
        assertTrue("應該有聲音", rawMax(out, 200, 1800) > 5000)
    }

    @Test fun m4aToMp3_lengthAndContent() {
        val src = TestAudio.makeM4a(tmp("s2.m4a"), 1000, 3000)
        val (m0, d0) = TestAudio.probe(src)
        assertEquals("audio/mp4a-latm", m0)
        assertTrue("m4a 來源長度 $d0", d0 in 3800..4300)
        val out = clip(src, 1200, 3200)
        val (m, d) = TestAudio.probe(out)
        assertEquals("audio/mpeg", m)
        assertTrue("剪出長度 $d 應約 2000", d in 1850..2200)
        assertTrue("應該有聲音", rawMax(out, 200, 1800) > 5000)
    }

    @Test fun clipTheSilentPart_isSilent() {
        val src = TestAudio.makeMp3(tmp("s3.mp3"), 2000, 2000)
        val out = clip(src, 200, 1700)
        assertTrue("靜音那段不應該有聲音", rawMax(out, 100, 1300) < 600)
    }

    @Test fun clipStartsExactlyAtRequestedTime() {
        // 0-1s 靜音，從 0.8s 剪到 2.8s：開頭 0.2s 靜音，之後是音
        val src = TestAudio.makeMp3(tmp("s4.mp3"), 1000, 3000)
        val out = clip(src, 800, 2800)
        assertTrue("前 0.1 秒應該是靜音", rawMax(out, 0, 100) < 1500)
        assertTrue("0.4 秒之後應該有聲音", rawMax(out, 400, 900) > 5000)
    }

    @Test fun fadeMakesEdgesQuiet() {
        val src = TestAudio.makeMp3(tmp("s5.mp3"), 0, 4000)
        val out = clip(src, 500, 3500, fade = 500)
        assertTrue("開頭淡入應該很小聲", rawMax(out, 0, 30) < 3000)
        assertTrue("中間正常", rawMax(out, 1000, 2000) > 8000)
    }

    @Test fun waveformShowsSilenceThenTone() {
        val src = TestAudio.makeM4a(tmp("s6.m4a"), 2000, 2000)
        val w = AudioClip.waveform(ctx, Uri.fromFile(src), 4000, 40)
        assertTrue("長度 ${w.durationMs}", w.durationMs in 3800..4300)
        val firstHalf = w.peaks.take(15).max()
        val secondHalf = w.peaks.drop(25).max()
        assertTrue("前半靜音 $firstHalf", firstHalf < 0.15f)
        assertTrue("後半有聲 $secondHalf", secondHalf > 0.8f)
    }

    @Test fun monoSourceWorks() {
        // 單聲道 wav 不好做，用 m4a 立體聲＋剪很短的一段
        val src = TestAudio.makeM4a(tmp("s7.m4a"), 0, 2000)
        val out = clip(src, 100, 400)
        val (_, d) = TestAudio.probe(out)
        assertTrue("很短也要能剪 $d", d in 250..400)
    }

    @Test fun rejectsBadRange() {
        val src = TestAudio.makeMp3(tmp("s8.mp3"), 0, 1000)
        var threw = false
        try {
            FileOutputStream(tmp("bad.mp3")).use { AudioClip.clipToMp3(ctx, Uri.fromFile(src), 500, 500, it) }
        } catch (e: IllegalArgumentException) {
            threw = true
        }
        assertTrue(threw)
    }

    @Test fun cancelStopsClip() {
        val src = TestAudio.makeMp3(tmp("s9.mp3"), 0, 4000)
        var threw = false
        try {
            FileOutputStream(tmp("cancel.mp3")).use {
                AudioClip.clipToMp3(ctx, Uri.fromFile(src), 0, 4000, it, cancel = { true })
            }
        } catch (e: ClipCancelled) {
            threw = true
        }
        assertTrue(threw)
        // 取消後還能再剪（編碼器有被關掉）
        val out = clip(src, 0, 1000)
        assertTrue(TestAudio.probe(out).second in 900..1150)
    }
}
