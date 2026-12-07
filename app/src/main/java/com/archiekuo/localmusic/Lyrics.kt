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

    /** 把「01 歌名 (官方版)」「歌名 - 歌手」這類雜訊去掉，找歌詞比較容易中 */
    fun cleanTitle(t: String): String {
        var s = t.trim()
        s = s.replace(Regex("^\\s*\\d{1,3}\\s*[-_.、)）]?\\s+"), "")
        s = s.replace(Regex("[\\(（\\[【].*?[\\)）\\]】]"), " ")
        s = s.replace(Regex("\\s+"), " ").trim()
        return s.ifBlank { t.trim() }
    }

    private fun pick(arr: JSONArray, secs: Int, tol: Int): JSONObject? {
        var best: JSONObject? = null
        var bestDiff = Int.MAX_VALUE
        for (i in 0 until arr.length()) {
            val o = arr.getJSONObject(i)
            val hasLyrics = o.optString("syncedLyrics", "").isNotBlank() || o.optString("plainLyrics", "").isNotBlank()
            if (!hasLyrics) continue
            val diff = if (secs <= 0) 0 else Math.abs(o.optDouble("duration", 0.0).toInt() - secs)
            if (diff <= tol && diff < bestDiff) { best = o; bestDiff = diff }
        }
        return best
    }

    private fun save(ctx: Context, songId: Long, synced: String, plain: String): LyricsResult {
        File(dir(ctx), "$songId.json").writeText(JSONObject().put("synced", synced).put("plain", plain).toString())
        return LyricsResult(parseLrc(synced), plain)
    }

    /** 自己貼上的歌詞：有 [00:12.30] 時間標記就當同步歌詞，沒有就當整段文字 */
    fun savePasted(ctx: Context, songId: Long, text: String): LyricsResult {
        val t = text.trim()
        return if (parseLrc(t).isNotEmpty()) save(ctx, songId, t, "") else save(ctx, songId, "", t)
    }

    /** 上網找（LRCLIB，免費、只送歌名／歌手／專輯／長度）。title／artist 可手動指定。找不到回傳空結果並記住；網路出問題丟 IOException。 */
    fun fetch(ctx: Context, song: Song, title0: String = song.title, artist0: String = song.artist, manual: Boolean = false): LyricsResult {
        val artist = artist0.trim()
        val title = title0.trim()
        val secs = (song.durationMs / 1000).toInt()
        var body: JSONObject? = null
        if (!manual) {
            val exact = "https://lrclib.net/api/get?track_name=${enc(title)}&artist_name=${enc(artist)}" +
                (if (song.album.isNotBlank()) "&album_name=${enc(song.album)}" else "") + "&duration=$secs"
            get(exact)?.let { body = JSONObject(it) }
        }
        if (body == null) {
            // 沒有精準符合：用搜尋（先用清理過的歌名，再試只用歌名），挑長度最接近的
            val clean = cleanTitle(title)
            val queries = listOfNotNull(
                if (artist.isBlank()) clean else "$clean $artist",
                if (artist.isNotBlank()) clean else null,
                if (clean != title) title else null,
            ).distinct()
            val tol = if (manual) 20 else 4
            for (q in queries) {
                val txt = get("https://lrclib.net/api/search?q=${enc(q)}") ?: continue
                body = pick(JSONArray(txt), secs, tol)
                if (body != null) break
            }
        }
        val synced = body?.optString("syncedLyrics", "")?.takeIf { it != "null" } ?: ""
        val plain = body?.optString("plainLyrics", "")?.takeIf { it != "null" } ?: ""
        return save(ctx, song.id, synced, plain)
    }
}
