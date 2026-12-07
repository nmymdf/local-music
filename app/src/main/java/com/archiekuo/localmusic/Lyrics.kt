package com.archiekuo.localmusic

import android.content.Context
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.io.IOException
import java.net.HttpURLConnection
import java.net.URL
import java.net.URLEncoder

class LyricLine(val timeMs: Long, val text: String)

/** 歌詞結果：lines 有時間就是同步歌詞；plain 是沒時間的整段歌詞；兩個都空 = 找不到 */
class LyricsResult(val lines: List<LyricLine>, val plain: String) {
    val found get() = lines.isNotEmpty() || plain.isNotBlank()
}

object Lyrics {
    private const val UA = "LocalMusic/3.0 (personal music player)"
    private val STAMP = Regex("\\[(\\d{1,3}):(\\d{2})(?:[.:](\\d{1,3}))?]")

    /** 解析 LRC：一行可以有好幾個時間標記 */
    fun parseLrc(text: String): List<LyricLine> {
        val out = ArrayList<LyricLine>()
        for (raw in text.lines()) {
            val stamps = STAMP.findAll(raw).toList()
            if (stamps.isEmpty()) continue
            val body = raw.substring(stamps.last().range.last + 1).trim()
            for (m in stamps) {
                val min = m.groupValues[1].toLong()
                val sec = m.groupValues[2].toLong()
                val fracS = m.groupValues[3]
                val ms = when (fracS.length) {
                    0 -> 0L
                    1 -> fracS.toLong() * 100
                    2 -> fracS.toLong() * 10
                    else -> fracS.take(3).toLong()
                }
                out.add(LyricLine(min * 60_000 + sec * 1000 + ms, body))
            }
        }
        return out.sortedBy { it.timeMs }
    }

    /** 現在該亮哪一行（-1 = 還沒開始） */
    fun currentIndex(lines: List<LyricLine>, posMs: Long): Int {
        var lo = 0
        var hi = lines.size - 1
        var ans = -1
        while (lo <= hi) {
            val mid = (lo + hi) ushr 1
            if (lines[mid].timeMs <= posMs) { ans = mid; lo = mid + 1 } else hi = mid - 1
        }
        return ans
    }

    private fun dir(ctx: Context) = File(ctx.filesDir, "lyrics").also { it.mkdirs() }

    fun cached(ctx: Context, songId: Long): LyricsResult? {
        val f = File(dir(ctx), "$songId.json")
        if (!f.exists()) return null
        return try {
            val o = JSONObject(f.readText())
            LyricsResult(parseLrc(o.optString("synced", "")), o.optString("plain", ""))
        } catch (e: Exception) {
            null
        }
    }

    fun clearCache(ctx: Context, songId: Long) {
        File(dir(ctx), "$songId.json").delete()
    }

    private fun get(url: String): String? {
        val c = URL(url).openConnection() as HttpURLConnection
        c.connectTimeout = 10_000
        c.readTimeout = 15_000
        c.setRequestProperty("User-Agent", UA)
        try {
            val code = c.responseCode
            if (code == 404) return null
            if (code != 200) throw IOException("HTTP $code")
            return c.inputStream.bufferedReader().use { it.readText() }
        } finally {
            c.disconnect()
        }
    }

    private fun enc(s: String) = URLEncoder.encode(s, "UTF-8")

    /** 上網找（LRCLIB，免費、只送歌名／歌手／專輯／長度）。找不到回傳空結果並記住；網路出問題丟 IOException。 */
    fun fetch(ctx: Context, song: Song): LyricsResult {
        val artist = song.artist.trim()
        val title = song.title.trim()
        val secs = (song.durationMs / 1000).toInt()
        var body: JSONObject? = null
        val exact = "https://lrclib.net/api/get?track_name=${enc(title)}&artist_name=${enc(artist)}" +
            (if (song.album.isNotBlank()) "&album_name=${enc(song.album)}" else "") + "&duration=$secs"
        get(exact)?.let { body = JSONObject(it) }
        if (body == null) {
            // 沒有精準符合：用搜尋，挑長度最接近（差 4 秒內）的
            val q = if (artist.isBlank()) enc(title) else enc("$title $artist")
            get("https://lrclib.net/api/search?q=$q")?.let { txt ->
                val arr = JSONArray(txt)
                var best: JSONObject? = null
                var bestDiff = Int.MAX_VALUE
                for (i in 0 until arr.length()) {
                    val o = arr.getJSONObject(i)
                    val hasLyrics = o.optString("syncedLyrics", "").isNotBlank() || o.optString("plainLyrics", "").isNotBlank()
                    if (!hasLyrics) continue
                    val diff = Math.abs(o.optDouble("duration", 0.0).toInt() - secs)
                    if (diff <= 4 && diff < bestDiff) { best = o; bestDiff = diff }
                }
                body = best
            }
        }
        val synced = body?.optString("syncedLyrics", "")?.takeIf { it != "null" } ?: ""
        val plain = body?.optString("plainLyrics", "")?.takeIf { it != "null" } ?: ""
        val res = LyricsResult(parseLrc(synced), plain)
        File(dir(ctx), "${song.id}.json").writeText(JSONObject().put("synced", synced).put("plain", plain).toString())
        return res
    }
}
