package com.archiekuo.localmusic

import android.content.ContentUris
import android.content.Context
import android.net.Uri
import android.provider.MediaStore
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.json.JSONArray
import org.json.JSONObject
import java.io.File

data class Song(
    val id: Long,
    val title: String,
    val artist: String,
    val album: String,
    val durationMs: Long,
    val folder: String,
    val genre: String,
    val year: Int = 0,
    val dateAdded: Long = 0,
) {
    val uri: Uri
        get() = ContentUris.withAppendedId(MediaStore.Audio.Media.EXTERNAL_CONTENT_URI, id)

    // 自動分類用：歌名、歌手、專輯、資料夾、曲風全部串在一起比對
    val haystack: String = "$title $artist $album $folder $genre".lowercase()

    val artistLabel: String
        get() = artist.ifBlank { "未知歌手" }
}

enum class RuleType(val label: String) {
    MANUAL("手動"),
    LANG_ZH("語言：中文"),
    LANG_EN("語言：英文"),
    KEYWORDS("資料夾／關鍵字"),
    FREQUENT("播放次數"),
    TEMPO_FAST("節拍：快歌"),
    TEMPO_SLOW("節拍：慢歌"),
    AUDIO_QUIET("音訊：安靜"),
}

/** 自己建的清單；folder 不是 null 代表「只限那個資料夾」的「我挑的」 */
data class UserList(
    val id: String,
    val name: String,
    val ids: List<Long>,
    val folder: String? = null,
)

data class Category(
    val id: String,
    val name: String,
    val rule: RuleType,
    val param: String = "",
) {
    val keywords: List<String>
        get() = param.split(',', '，', '、', '\n').map { it.trim().lowercase() }.filter { it.isNotEmpty() }

    val isSystem: Boolean
        get() = rule == RuleType.FREQUENT

    val minPlays: Int
        get() = param.trim().toIntOrNull()?.coerceAtLeast(1) ?: 10

    val isTempo: Boolean
        get() = rule == RuleType.TEMPO_FAST || rule == RuleType.TEMPO_SLOW

    /** 每分鐘幾拍的界線；沒填就用預設（快歌 ≥ 125，慢歌 ≤ 85） */
    val bpmLimit: Int
        get() = param.trim().toIntOrNull()?.coerceIn(40, 220)
            ?: if (rule == RuleType.TEMPO_FAST) 125 else 85

    /** 平均音量上限（dB），例如 -24；數字越小越安靜 */
    val loudLimit: Int
        get() = param.trim().toIntOrNull()?.coerceIn(-60, -5) ?: -24

    fun ruleText(): String = when (rule) {
        RuleType.AUDIO_QUIET -> "音量 ≤ $loudLimit dB"
        RuleType.TEMPO_FAST -> "節拍 ≥ $bpmLimit"
        RuleType.TEMPO_SLOW -> "節拍 ≤ $bpmLimit"
        RuleType.FREQUENT -> "播放 ≥ $minPlays 次"
        RuleType.KEYWORDS -> if (keywords.isEmpty()) "資料夾／關鍵字" else "關鍵字：" + keywords.joinToString("、")
        else -> rule.label
    }
}

data class StoreData(
    val cats: List<Category>,
    val added: Map<Long, Set<String>>,
    val removed: Map<Long, Set<String>>,
    val plays: Map<Long, Int>,
    val onboarded: Boolean,
    val bpm: Map<Long, Int> = emptyMap(),
    val loud: Map<Long, Int> = emptyMap(),
    val folderCats: Map<String, Set<String>> = emptyMap(),
    val hiddenFolders: Set<String> = emptySet(),
    val hiddenSongs: Set<Long> = emptySet(),
    val favs: Set<Long> = emptySet(),
    val lists: List<UserList> = emptyList(),
    val recent: List<Long> = emptyList(),
    val speeds: Map<Long, Int> = emptyMap(),
    val covers: Map<String, String> = emptyMap(),
    val coverMiss: Set<String> = emptySet(),
    val autoCover: Boolean = true,
    val wifiOnly: Boolean = true,
    val albumCols: Int = 3,
    val bigFont: Boolean = false,
    /** 自己改過的歌名／歌手／專輯：歌曲 id → [歌名, 歌手, 專輯] */
    val edits: Map<Long, List<String>> = emptyMap(),
)

/** 資料夾規則：歌在這個資料夾，或它的子資料夾 */
fun inFolder(songFolder: String, rule: String): Boolean =
    if (rule.isEmpty()) songFolder.isEmpty() else songFolder.startsWith(rule)

class Store(private val file: File) {

    companion object {
        fun defaultCats(): List<Category> = listOf(
            Category("frequent", "常聽", RuleType.FREQUENT, "10"),
            Category("zh", "中文", RuleType.LANG_ZH),
            Category("en", "英文", RuleType.LANG_EN),
            Category("lyric", "抒情", RuleType.MANUAL),
            Category("quiet", "安靜", RuleType.AUDIO_QUIET, "-24"),
            Category(
                "buddhist", "佛曲", RuleType.KEYWORDS,
                "佛,南無,南无,心經,心经,大悲咒,觀音,观音,阿彌陀,阿弥陀,念佛,梵唄,梵呗,法師,法师,佛曲,佛歌,佛號,佛号,誦經,诵经,晨課,晚課"
            ),
            Category("run", "跑步", RuleType.TEMPO_FAST, "140"),
            Category("slow", "慢音樂", RuleType.TEMPO_SLOW, "85"),
        )

        const val OLD_RUN_KEYWORDS = "跑步,慢跑,running,workout"
    }

    fun load(): StoreData {
        val fallback = StoreData(defaultCats(), emptyMap(), emptyMap(), emptyMap(), false)
        if (!file.exists()) return fallback
        return try {
            val o = JSONObject(file.readText())
            val cats = ArrayList<Category>()
            val ca = o.optJSONArray("cats") ?: JSONArray()
            for (i in 0 until ca.length()) {
                val c = ca.getJSONObject(i)
                val rule = try {
                    RuleType.valueOf(c.getString("rule"))
                } catch (e: Exception) {
                    RuleType.MANUAL
                }
                cats.add(Category(c.getString("id"), c.getString("name"), rule, c.optString("param", "")))
            }
            if (cats.none { it.rule == RuleType.FREQUENT }) cats.add(0, defaultCats()[0])
            if (o.optInt("v", 1) < 2) {
                // v0.1 → v0.2：跑步改用節拍判斷（只換沒被改過的預設值），並補上慢音樂
                for (i in cats.indices) {
                    val c = cats[i]
                    if (c.id == "run" && c.rule == RuleType.KEYWORDS && c.param == OLD_RUN_KEYWORDS) {
                        cats[i] = c.copy(rule = RuleType.TEMPO_FAST, param = "140")
                    }
                }
                if (cats.none { it.id == "slow" }) cats.add(defaultCats().first { it.id == "slow" })
            }
            if (o.optInt("v", 1) < 3) {
                // v0.3：安靜改成看音量（手動加進去的歌還是留著）
                for (i in cats.indices) {
                    val c = cats[i]
                    if (c.id == "quiet" && c.rule == RuleType.MANUAL) {
                        cats[i] = c.copy(rule = RuleType.AUDIO_QUIET, param = "-24")
                    }
                }
            }
            StoreData(
                cats = cats,
                added = readSetMap(o.optJSONObject("added")),
                removed = readSetMap(o.optJSONObject("removed")),
                plays = readPlays(o.optJSONObject("plays")),
                onboarded = o.optBoolean("onboarded", false),
                bpm = readPlays(o.optJSONObject("bpm")),
                loud = readPlays(o.optJSONObject("loud")),
                folderCats = readFolderCats(o.optJSONObject("folderCats")),
                hiddenFolders = readStrSet(o.optJSONArray("hiddenFolders")),
                hiddenSongs = readStrSet(o.optJSONArray("hiddenSongs")).mapNotNull { it.toLongOrNull() }.toSet(),
                favs = readStrSet(o.optJSONArray("favs")).mapNotNull { it.toLongOrNull() }.toSet(),
                lists = readLists(o.optJSONArray("lists")),
                recent = readLongList(o.optJSONArray("recent")),
                speeds = readPlays(o.optJSONObject("speeds")),
                covers = readStrMap(o.optJSONObject("covers")),
                coverMiss = readStrSet(o.optJSONArray("coverMiss")),
                autoCover = o.optBoolean("autoCover", true),
                wifiOnly = o.optBoolean("wifiOnly", true),
                albumCols = o.optInt("albumCols", 3).coerceIn(2, 4),
                bigFont = o.optBoolean("bigFont", false),
                edits = readEdits(o.optJSONObject("edits")),
            )
        } catch (e: Exception) {
            fallback
        }
    }

    private fun readEdits(o: JSONObject?): Map<Long, List<String>> {
        val out = HashMap<Long, List<String>>()
        if (o == null) return out
        for (k in o.keys()) {
            val id = k.toLongOrNull() ?: continue
            val a = o.optJSONArray(k) ?: continue
            if (a.length() == 3) out[id] = listOf(a.optString(0), a.optString(1), a.optString(2))
        }
        return out
    }

    fun save(d: StoreData) {
        try {
            val o = JSONObject()
            o.put("v", 6)
            o.put("onboarded", d.onboarded)
            val ca = JSONArray()
            for (c in d.cats) {
                ca.put(
                    JSONObject()
                        .put("id", c.id)
                        .put("name", c.name)
                        .put("rule", c.rule.name)
                        .put("param", c.param)
                )
            }
            o.put("cats", ca)
            o.put("added", writeSetMap(d.added))
            o.put("removed", writeSetMap(d.removed))
            val po = JSONObject()
            for ((k, v) in d.plays) po.put(k.toString(), v)
            o.put("plays", po)
            val bo = JSONObject()
            for ((k, v) in d.bpm) bo.put(k.toString(), v)
            o.put("bpm", bo)
            val lo = JSONObject()
            for ((k, v) in d.loud) lo.put(k.toString(), v)
            o.put("loud", lo)
            val fc = JSONObject()
            for ((k, v) in d.folderCats) {
                val arr = JSONArray()
                for (x in v) arr.put(x)
                fc.put(k, arr)
            }
            o.put("folderCats", fc)
            val hf = JSONArray()
            for (x in d.hiddenFolders) hf.put(x)
            o.put("hiddenFolders", hf)
            val hs = JSONArray()
            for (x in d.hiddenSongs) hs.put(x.toString())
            o.put("hiddenSongs", hs)
            val fv = JSONArray()
            for (x in d.favs) fv.put(x.toString())
            o.put("favs", fv)
            val la = JSONArray()
            for (l in d.lists) {
                val lo2 = JSONObject().put("id", l.id).put("name", l.name)
                val ia = JSONArray()
                for (x in l.ids) ia.put(x.toString())
                lo2.put("ids", ia)
                if (l.folder != null) lo2.put("folder", l.folder)
                la.put(lo2)
            }
            o.put("lists", la)
            val ra = JSONArray()
            for (x in d.recent) ra.put(x.toString())
            o.put("recent", ra)
            val so = JSONObject()
            for ((k, v) in d.speeds) so.put(k.toString(), v)
            o.put("speeds", so)
            val cv = JSONObject()
            for ((k, v) in d.covers) cv.put(k, v)
            o.put("covers", cv)
            val cm = JSONArray()
            for (x in d.coverMiss) cm.put(x)
            o.put("coverMiss", cm)
            o.put("autoCover", d.autoCover)
            o.put("wifiOnly", d.wifiOnly)
            o.put("albumCols", d.albumCols)
            o.put("bigFont", d.bigFont)
            val ed = JSONObject()
            for ((k, v) in d.edits) ed.put(k.toString(), JSONArray(v))
            o.put("edits", ed)
            val tmp = File(file.parentFile, file.name + ".tmp")
            tmp.writeText(o.toString())
            if (!tmp.renameTo(file)) {
                file.writeText(o.toString())
                tmp.delete()
            }
        } catch (e: Exception) {
            // 存檔失敗就算了，下次再存
        }
    }

    private fun readStrSet(a: JSONArray?): Set<String> {
        val out = HashSet<String>()
        if (a == null) return out
        for (i in 0 until a.length()) out.add(a.getString(i))
        return out
    }

    private fun readStrMap(o: JSONObject?): Map<String, String> {
        val out = HashMap<String, String>()
        if (o == null) return out
        val keys = o.keys()
        while (keys.hasNext()) {
            val k = keys.next()
            out[k] = o.optString(k, "")
        }
        return out
    }

    private fun readLongList(a: JSONArray?): List<Long> {
        val out = ArrayList<Long>()
        if (a == null) return out
        for (i in 0 until a.length()) a.getString(i).toLongOrNull()?.let { out.add(it) }
        return out
    }

    private fun readLists(a: JSONArray?): List<UserList> {
        val out = ArrayList<UserList>()
        if (a == null) return out
        for (i in 0 until a.length()) {
            val o = a.optJSONObject(i) ?: continue
            out.add(
                UserList(
                    id = o.getString("id"),
                    name = o.getString("name"),
                    ids = readLongList(o.optJSONArray("ids")),
                    folder = if (o.has("folder")) o.getString("folder") else null,
                )
            )
        }
        return out
    }

    private fun readFolderCats(o: JSONObject?): Map<String, Set<String>> {
        val out = HashMap<String, Set<String>>()
        if (o == null) return out
        val keys = o.keys()
        while (keys.hasNext()) {
            val k = keys.next()
            val set = readStrSet(o.optJSONArray(k))
            if (set.isNotEmpty()) out[k] = set
        }
        return out
    }

    private fun readSetMap(o: JSONObject?): Map<Long, Set<String>> {
        val out = HashMap<Long, Set<String>>()
        if (o == null) return out
        val keys = o.keys()
        while (keys.hasNext()) {
            val k = keys.next()
            val id = k.toLongOrNull() ?: continue
            val arr = o.optJSONArray(k) ?: continue
            val set = HashSet<String>()
            for (i in 0 until arr.length()) set.add(arr.getString(i))
            if (set.isNotEmpty()) out[id] = set
        }
        return out
    }

    private fun writeSetMap(m: Map<Long, Set<String>>): JSONObject {
        val o = JSONObject()
        for ((k, v) in m) {
            val arr = JSONArray()
            for (s in v) arr.put(s)
            o.put(k.toString(), arr)
        }
        return o
    }

    private fun readPlays(o: JSONObject?): Map<Long, Int> {
        val out = HashMap<Long, Int>()
        if (o == null) return out
        val keys = o.keys()
        while (keys.hasNext()) {
            val k = keys.next()
            val id = k.toLongOrNull() ?: continue
            out[id] = o.optInt(k, 0)
        }
        return out
    }
}

object Classifier {
    private fun isHan(cp: Int) = cp in 0x4E00..0x9FFF || cp in 0x3400..0x4DBF
    private fun isKana(cp: Int) = cp in 0x3040..0x30FF
    private fun isHangul(cp: Int) = cp in 0xAC00..0xD7AF || cp in 0x1100..0x11FF

    fun isZh(s: Song): Boolean {
        var han = false
        for (ch in s.title + s.artist) {
            val cp = ch.code
            if (isKana(cp) || isHangul(cp)) return false
            if (isHan(cp)) han = true
        }
        return han
    }

    fun isEn(s: Song): Boolean {
        var latin = false
        for (ch in s.title + " " + s.artist) {
            val cp = ch.code
            if (isHan(cp) || isKana(cp) || isHangul(cp)) return false
            if (ch in 'a'..'z' || ch in 'A'..'Z') latin = true
        }
        return latin
    }

    fun match(c: Category, keywords: List<String>, s: Song, plays: Int, bpm: Int, loud: Int): Boolean = when (c.rule) {
        RuleType.MANUAL -> false
        RuleType.LANG_ZH -> isZh(s)
        RuleType.LANG_EN -> isEn(s)
        RuleType.KEYWORDS -> keywords.any { s.haystack.contains(it) }
        RuleType.FREQUENT -> plays >= c.minPlays
        RuleType.TEMPO_FAST -> bpm > 0 && bpm >= c.bpmLimit
        RuleType.TEMPO_SLOW -> bpm > 0 && bpm <= c.bpmLimit
        RuleType.AUDIO_QUIET -> loud != LOUD_NONE && loud <= c.loudLimit * 10
    }
}

object Scanner {
    suspend fun scan(ctx: Context): List<Song> = withContext(Dispatchers.IO) {
        val out = ArrayList<Song>()
        val m = MediaStore.Audio.Media.EXTERNAL_CONTENT_URI
        val proj = arrayOf(
            MediaStore.Audio.Media._ID,
            MediaStore.Audio.Media.TITLE,
            MediaStore.Audio.Media.ARTIST,
            MediaStore.Audio.Media.ALBUM,
            MediaStore.Audio.Media.DURATION,
            MediaStore.Audio.Media.RELATIVE_PATH,
            MediaStore.Audio.Media.DISPLAY_NAME,
            MediaStore.Audio.Media.GENRE,
            MediaStore.Audio.Media.YEAR,
            MediaStore.Audio.Media.DATE_ADDED,
        )
        val sel = "${MediaStore.Audio.Media.DURATION} >= 20000 AND " +
            "${MediaStore.Audio.Media.IS_RINGTONE} = 0 AND " +
            "${MediaStore.Audio.Media.IS_ALARM} = 0 AND " +
            "${MediaStore.Audio.Media.IS_NOTIFICATION} = 0"
        ctx.contentResolver.query(m, proj, sel, null, null)?.use { c ->
            val iId = c.getColumnIndexOrThrow(MediaStore.Audio.Media._ID)
            val iTitle = c.getColumnIndexOrThrow(MediaStore.Audio.Media.TITLE)
            val iArtist = c.getColumnIndexOrThrow(MediaStore.Audio.Media.ARTIST)
            val iAlbum = c.getColumnIndexOrThrow(MediaStore.Audio.Media.ALBUM)
            val iDur = c.getColumnIndexOrThrow(MediaStore.Audio.Media.DURATION)
            val iPath = c.getColumnIndexOrThrow(MediaStore.Audio.Media.RELATIVE_PATH)
            val iName = c.getColumnIndexOrThrow(MediaStore.Audio.Media.DISPLAY_NAME)
            val iGenre = c.getColumnIndexOrThrow(MediaStore.Audio.Media.GENRE)
            val iYear = c.getColumnIndexOrThrow(MediaStore.Audio.Media.YEAR)
            val iAdded = c.getColumnIndexOrThrow(MediaStore.Audio.Media.DATE_ADDED)
            while (c.moveToNext()) {
                val name = c.getString(iName) ?: ""
                var title = c.getString(iTitle) ?: ""
                if (title.isBlank()) title = name.substringBeforeLast('.')
                var artist = c.getString(iArtist) ?: ""
                if (artist == "<unknown>") artist = ""
                var album = c.getString(iAlbum) ?: ""
                if (album == "<unknown>") album = ""
                out.add(
                    Song(
                        id = c.getLong(iId),
                        title = title,
                        artist = artist,
                        album = album,
                        durationMs = c.getLong(iDur),
                        folder = c.getString(iPath) ?: "",
                        genre = c.getString(iGenre) ?: "",
                        year = c.getInt(iYear),
                        dateAdded = c.getLong(iAdded),
                    )
                )
            }
        }
        out.sortedBy { it.title.lowercase() }
    }
}
