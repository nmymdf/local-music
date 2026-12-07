package com.archiekuo.localmusic

import android.app.Application
import android.content.Context
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File

class LibraryViewModel(app: Application) : AndroidViewModel(app) {

    private val store = Store(File(app.filesDir, "data.json"))

    private var rawSongsBase by mutableStateOf<List<Song>>(emptyList())
    var edits by mutableStateOf<Map<Long, List<String>>>(emptyMap())
        private set

    /** 掃到的歌，再套上自己改過的歌名／歌手／專輯 */
    private var rawSongs: List<Song>
        get() = rawSongsBase.map { s ->
            val e = edits[s.id]
            if (e == null) s else s.copy(title = e[0], artist = e[1], album = e[2])
        }
        set(v) { rawSongsBase = v }
    var folderCats by mutableStateOf<Map<String, Set<String>>>(emptyMap())
        private set
    var hiddenFolders by mutableStateOf<Set<String>>(emptySet())
        private set
    var hiddenSongs by mutableStateOf<Set<Long>>(emptySet())
        private set

    /** 手機裡找到的全部歌（含被隱藏的），給「已隱藏」畫面用 */
    val allSongs: List<Song> get() = rawSongs

    /** 曲庫裡看得到的歌（已排除隱藏的資料夾和「不是歌」） */
    val songs: List<Song> by derivedStateOf {
        if (hiddenFolders.isEmpty() && hiddenSongs.isEmpty()) {
            rawSongs
        } else {
            rawSongs.filter { s -> s.id !in hiddenSongs && hiddenFolders.none { inFolder(s.folder, it) } }
        }
    }
    var favs by mutableStateOf<Set<Long>>(emptySet())
        private set
    var lists by mutableStateOf<List<UserList>>(emptyList())
        private set
    var recent by mutableStateOf<List<Long>>(emptyList())
        private set
    /** 每首歌記住的播放速度（×100，例如 95 = 0.95 倍） */
    var speeds by mutableStateOf<Map<Long, Int>>(emptyMap())
        private set
    var covers by mutableStateOf<Map<String, String>>(emptyMap())
        private set
    var coverMiss by mutableStateOf<Set<String>>(emptySet())
        private set
    var autoCover by mutableStateOf(true)
        private set
    var wifiOnly by mutableStateOf(true)
        private set
    var albumCols by mutableStateOf(3)
        private set
    var bigFont by mutableStateOf(false)
        private set
    var coverBusy by mutableStateOf(false)
        private set
    var coverDone by mutableStateOf(0)
        private set
    var coverTotal by mutableStateOf(0)
        private set
    var coverMessage by mutableStateOf("")
        private set
    private var coverJob: Job? = null
    var cats by mutableStateOf<List<Category>>(Store.defaultCats())
        private set
    var added by mutableStateOf<Map<Long, Set<String>>>(emptyMap())
        private set
    var removed by mutableStateOf<Map<Long, Set<String>>>(emptyMap())
        private set
    var plays by mutableStateOf<Map<Long, Int>>(emptyMap())
        private set
    var bpm by mutableStateOf<Map<Long, Int>>(emptyMap())
        private set
    var loud by mutableStateOf<Map<Long, Int>>(emptyMap())
        private set
    /** 還在背景分析節拍的歌曲數（0 = 沒有在分析） */
    var analyzing by mutableStateOf(0)
        private set
    var onboarded by mutableStateOf(false)
        private set
    var scanned by mutableStateOf(false)
        private set
    var scanning by mutableStateOf(false)
        private set

    private var refreshing = false
    private var analyzeJob: Job? = null

    init {
        val d = store.load()
        cats = d.cats
        added = d.added
        removed = d.removed
        plays = d.plays
        bpm = d.bpm
        loud = d.loud
        folderCats = d.folderCats
        hiddenFolders = d.hiddenFolders
        hiddenSongs = d.hiddenSongs
        favs = d.favs
        lists = d.lists
        recent = d.recent
        speeds = d.speeds
        covers = d.covers
        coverMiss = d.coverMiss
        autoCover = d.autoCover
        wifiOnly = d.wifiOnly
        albumCols = d.albumCols
        bigFont = d.bigFont
        edits = d.edits
        CoverStore.dir = File(app.filesDir, "covers").also { it.mkdirs() }
        CoverStore.map = d.covers
        onboarded = d.onboarded
    }

    /** 每個分類裡有哪些歌（自動規則 + 手動加入 − 手動移出） */
    val byCat: Map<String, List<Song>> by derivedStateOf { computeByCat() }

    /** 沒有被任何分類（常聽除外）收進去的歌 */
    val unclassified: List<Song> by derivedStateOf {
        val covered = HashSet<Long>()
        for (c in cats) {
            if (c.rule != RuleType.FREQUENT) byCat[c.id]?.forEach { covered.add(it.id) }
        }
        songs.filter { it.id !in covered }
    }

    private fun computeByCat(): Map<String, List<Song>> {
        val kw = HashMap<String, List<String>>()
        for (c in cats) kw[c.id] = c.keywords
        val fr = HashMap<String, ArrayList<String>>()
        for ((folder, ids) in folderCats) for (cid in ids) fr.getOrPut(cid) { ArrayList() }.add(folder)
        val res = LinkedHashMap<String, ArrayList<Song>>()
        for (c in cats) res[c.id] = ArrayList()
        for (s in songs) {
            val p = plays[s.id] ?: 0
            val rem = removed[s.id]
            val add = added[s.id]
            for (c in cats) {
                val folderHit = fr[c.id]?.any { inFolder(s.folder, it) } == true
                val auto = folderHit || Classifier.match(c, kw[c.id] ?: emptyList(), s, p, bpm[s.id] ?: 0, loud[s.id] ?: LOUD_NONE)
                val inCat = (auto && rem?.contains(c.id) != true) || add?.contains(c.id) == true
                if (inCat) res[c.id]?.add(s)
            }
        }
        // 常聽：播放次數多的排前面
        for (c in cats) {
            if (c.rule == RuleType.FREQUENT) {
                res[c.id]?.sortByDescending { plays[it.id] ?: 0 }
            }
        }
        return res
    }

    // ---- 瀏覽：專輯、演出者、類型 ----

    val albums: List<Pair<String, List<Song>>> by derivedStateOf {
        songs.filter { it.album.isNotBlank() }.groupBy { it.album }.entries
            .sortedBy { it.key.lowercase() }.map { it.key to it.value.sortedBy { s -> s.title.lowercase() } }
    }
    val artists: List<Pair<String, List<Song>>> by derivedStateOf {
        songs.groupBy { it.artistLabel }.entries
            .sortedBy { it.key.lowercase() }.map { it.key to it.value }
    }
    val genres: List<Pair<String, List<Song>>> by derivedStateOf {
        songs.groupBy { it.genre.ifBlank { "未標類型" } }.entries
            .sortedByDescending { it.value.size }.map { it.key to it.value }
    }

    // ---- 最愛、清單、最近播放、速度 ----

    fun isFav(id: Long): Boolean = id in favs

    fun setFav(id: Long, on: Boolean) {
        favs = if (on) favs + id else favs - id
        persist()
    }

    fun toggleFav(id: Long) {
        favs = if (id in favs) favs - id else favs + id
        persist()
    }

    private fun byId(ids: List<Long>): List<Song> {
        val m = HashMap<Long, Song>()
        for (s in songs) m[s.id] = s
        return ids.mapNotNull { m[it] }
    }

    fun favSongs(): List<Song> = songs.filter { it.id in favs }
    fun recentSongs(): List<Song> = byId(recent)
    fun topSongs(): List<Song> = songs.filter { (plays[it.id] ?: 0) > 0 }.sortedByDescending { plays[it.id] ?: 0 }.take(50)
    fun newestSongs(): List<Song> = songs.sortedByDescending { it.dateAdded }.take(50)
    fun listSongs(l: UserList): List<Song> = byId(l.ids)

    /** 資料夾裡自己挑的清單（只限那個資料夾） */
    fun picksOf(folder: String): UserList? = lists.firstOrNull { it.folder == folder }

    fun createList(name: String, ids: List<Long>): String {
        val id = "l" + System.currentTimeMillis()
        lists = lists + UserList(id, name.trim().ifEmpty { "我的清單" }, ids.distinct())
        persist()
        return id
    }

    fun addToList(listId: String, ids: List<Long>) {
        lists = lists.map { if (it.id == listId) it.copy(ids = (it.ids + ids).distinct()) else it }
        persist()
    }

    /** 加進這個資料夾的「我挑的」（沒有就自動建立） */
    fun addToPicks(folder: String, ids: List<Long>) {
        val ex = picksOf(folder)
        lists = if (ex == null) {
            lists + UserList("pick:$folder", "我挑的", ids.distinct(), folder)
        } else {
            lists.map { if (it.id == ex.id) it.copy(ids = (it.ids + ids).distinct()) else it }
        }
        persist()
    }

    fun removeFromList(listId: String, ids: Set<Long>) {
        lists = lists.map { if (it.id == listId) it.copy(ids = it.ids.filter { x -> x !in ids }) else it }
        persist()
    }

    fun renameList(listId: String, name: String) {
        if (name.isBlank()) return
        lists = lists.map { if (it.id == listId) it.copy(name = name.trim()) else it }
        persist()
    }

    fun deleteLists(ids: Set<String>) {
        lists = lists.filter { it.id !in ids }
        persist()
    }

    fun recordRecent(id: Long) {
        recent = (listOf(id) + recent.filter { it != id }).take(100)
        persist()
    }

    fun setSpeed(id: Long, x100: Int?) {
        speeds = if (x100 == null) speeds - id else speeds + (id to x100)
        persist()
    }

    /** 依這批歌的共同點，給清單幾個建議名稱 */
    fun suggestNames(picked: List<Song>): List<String> {
        if (picked.isEmpty()) return listOf("我的清單")
        val out = LinkedHashSet<String>()
        val month = java.util.Calendar.getInstance().get(java.util.Calendar.MONTH) + 1
        val n = picked.size
        picked.groupBy { it.artist }.entries.filter { it.key.isNotBlank() }.maxByOrNull { it.value.size }
            ?.let { if (it.value.size * 10 >= n * 6) out.add(it.key) }
        picked.groupBy { it.album }.entries.filter { it.key.isNotBlank() }.maxByOrNull { it.value.size }
            ?.let { if (it.value.size * 10 >= n * 6) out.add(it.key) }
        picked.groupBy { folderName(it.folder) }.entries.maxByOrNull { it.value.size }
            ?.let { if (it.value.size * 10 >= n * 6) out.add(it.key) }
        val g = picked.groupBy { it.genre }.entries.filter { it.key.isNotBlank() }.maxByOrNull { it.value.size }
        if (g != null && g.value.size * 10 >= n * 6) out.add("${g.key} $month 月")
        out.add("我的清單 $month 月")
        return out.filter { name -> lists.none { it.name == name } }.take(4)
    }

    fun moveInList(listId: String, from: Int, to: Int) {
        lists = lists.map { l ->
            if (l.id != listId || from !in l.ids.indices || to !in l.ids.indices) l
            else l.copy(ids = l.ids.toMutableList().also { it.add(to, it.removeAt(from)) })
        }
        persist()
    }

    // ---- 資料夾歸類與隱藏 ----

    fun assignFolders(folders: Set<String>, catId: String) {
        val m = folderCats.toMutableMap()
        for (f in folders) m[f] = (m[f] ?: emptySet()) + catId
        folderCats = m
        persist()
    }

    /** catId 為 null 時，把這些資料夾的歸屬全部取消 */
    fun unassignFolders(folders: Set<String>, catId: String?) {
        val m = folderCats.toMutableMap()
        for (f in folders) {
            val s = if (catId == null) emptySet() else (m[f] ?: emptySet()) - catId
            if (s.isEmpty()) m.remove(f) else m[f] = s
        }
        folderCats = m
        persist()
    }

    fun hideFolders(folders: Set<String>) {
        hiddenFolders = hiddenFolders + folders
        persist()
    }

    fun unhideFolders(folders: Set<String>) {
        hiddenFolders = hiddenFolders - folders
        persist()
        // 剛恢復的歌還沒分析過，補算
        startAnalysis(getApplication<Application>().applicationContext)
    }

    fun hideSongs(ids: Set<Long>) {
        hiddenSongs = hiddenSongs + ids
        persist()
    }

    fun unhideSongs(ids: Set<Long>) {
        hiddenSongs = hiddenSongs - ids
        persist()
        startAnalysis(getApplication<Application>().applicationContext)
    }

    /** 修改歌名／歌手／專輯（只改 app 裡顯示的，檔案和系統資料庫不動，所以不會被系統重新掃描蓋掉） */
    fun editSong(id: Long, title: String, artist: String, album: String) {
        edits = edits + (id to listOf(title, artist, album))
        persist()
    }

    fun playCount(id: Long): Int = plays[id] ?: 0

    fun refresh(ctx: Context) {
        if (refreshing) return
        refreshing = true
        viewModelScope.launch {
            if (!scanned) scanning = true
            val list = try {
                Scanner.scan(ctx)
            } catch (e: Exception) {
                emptyList()
            }
            rawSongs = list
            scanned = true
            scanning = false
            refreshing = false
            startCoverFetch(ctx.applicationContext)
        }
    }

    // ---- 封面 ----

    fun setAutoCover(ctx: Context, on: Boolean) {
        autoCover = on
        persist()
        if (on) startCoverFetch(ctx.applicationContext) else {
            coverJob?.cancel()
            coverBusy = false
        }
    }

    fun applyWifiOnly(on: Boolean) {
        wifiOnly = on
        persist()
    }

    fun applyAlbumCols(n: Int) {
        albumCols = n.coerceIn(2, 4)
        persist()
    }

    fun applyBigFont(on: Boolean) {
        bigFont = on
        persist()
    }

    /** 找過、但沒找到的封面（一張專輯只列一首代表） */
    fun missingCovers(): List<Song> {
        val seen = HashSet<String>()
        val out = ArrayList<Song>()
        for (s in songs) {
            val k = coverKey(s)
            if (k in coverMiss && k !in covers && seen.add(k)) out.add(s)
        }
        return out
    }

    fun retryCover(ctx: Context, key: String) {
        coverMiss = coverMiss - key
        persist()
        startCoverFetch(ctx.applicationContext, force = true)
    }

    fun retryAllCovers(ctx: Context) {
        coverMiss = emptySet()
        persist()
        startCoverFetch(ctx.applicationContext, force = true)
    }

    fun setCover(ctx: Context, key: String, uri: android.net.Uri) {
        viewModelScope.launch {
            val name = CoverFile.nameFor(key)
            val ok = withContext(Dispatchers.IO) { saveCoverFromUri(ctx.applicationContext, name, uri) }
            if (ok) {
                covers = covers + (key to name)
                coverMiss = coverMiss - key
                CoverStore.map = covers
                persist()
            }
        }
    }

    /** 手機裡沒有封面的歌，一張一張上網找（慢慢找，避免被對方擋）；找過的記起來，不再重找 */
    fun startCoverFetch(ctx: Context, force: Boolean = false) {
        if (!autoCover && !force) return
        if (coverJob?.isActive == true) return
        coverJob = viewModelScope.launch {
            if (!hasNetwork(ctx)) {
                coverMessage = "沒有網路"
                return@launch
            }
            if (wifiOnly && !onUnmeteredNetwork(ctx)) {
                coverMessage = "等連上 Wi-Fi 再找"
                return@launch
            }
            coverMessage = ""
            val todo = withContext(Dispatchers.IO) {
                val seen = HashSet<String>()
                val list = ArrayList<Song>()
                for (s in songs) {
                    val k = coverKey(s)
                    if (k in covers || k in coverMiss || !seen.add(k)) continue
                    if (CoverCache.get(ctx, s, 48) != null) continue
                    list.add(s)
                }
                list
            }
            if (todo.isEmpty()) return@launch
            coverBusy = true
            coverTotal = todo.size
            coverDone = 0
            for (s in todo) {
                val k = coverKey(s)
                val result: ByteArray? = try {
                    withContext(Dispatchers.IO) { CoverFetcher.find(s) }
                } catch (e: java.io.IOException) {
                    coverMessage = "網路不穩，先停在這裡"
                    break
                } catch (e: Throwable) {
                    null
                }
                val name = CoverFile.nameFor(k)
                val saved = result != null && withContext(Dispatchers.IO) { saveCoverBytes(name, result) }
                if (saved) {
                    covers = covers + (k to name)
                    CoverStore.map = covers
                } else {
                    coverMiss = coverMiss + k
                }
                coverDone++
                persist()
            }
            coverBusy = false
        }
    }

    /** 有分類用到節拍時，在背景一首一首算；算過的不再算（0 代表算不出來，也不重試） */
    fun startAnalysis(ctx: Context) {
        analyzing = 0
        if (true) return
        if (cats.none { it.isTempo || it.rule == RuleType.AUDIO_QUIET }) {
            analyzing = 0
            return
        }
        if (analyzeJob?.isActive == true) return
        val todo = songs.filter { it.id !in loud }
        if (todo.isEmpty()) {
            analyzing = 0
            return
        }
        analyzeJob = viewModelScope.launch {
            var left = todo.size
            analyzing = left
            val batch = HashMap<Long, Int>()
            val batchLoud = HashMap<Long, Int>()
            for (s in todo) {
                val v = withContext(Dispatchers.Default) { BpmAnalyzer.analyze(ctx, s.uri, s.durationMs) }
                batch[s.id] = v.bpm
                batchLoud[s.id] = v.loud
                left--
                if (batch.size >= 8 || left == 0) {
                    bpm = bpm + batch
                    loud = loud + batchLoud
                    batch.clear()
                    batchLoud.clear()
                    persist()
                }
                analyzing = left
            }
            analyzing = 0
        }
    }

    fun markOnboarded() {
        onboarded = true
        persist()
    }

    fun addPlay(id: Long) {
        plays = plays + (id to ((plays[id] ?: 0) + 1))
        persist()
    }

    fun assign(ids: Set<Long>, catId: String) {
        val a = added.toMutableMap()
        val r = removed.toMutableMap()
        for (id in ids) {
            a[id] = (a[id] ?: emptySet()) + catId
            val rs = (r[id] ?: emptySet()) - catId
            if (rs.isEmpty()) r.remove(id) else r[id] = rs
        }
        added = a
        removed = r
        persist()
    }

    fun unassign(ids: Set<Long>, catId: String) {
        val a = added.toMutableMap()
        val r = removed.toMutableMap()
        for (id in ids) {
            val s = (a[id] ?: emptySet()) - catId
            if (s.isEmpty()) a.remove(id) else a[id] = s
            r[id] = (r[id] ?: emptySet()) + catId
        }
        added = a
        removed = r
        persist()
    }

    private fun checkName(name: String, selfId: String?): String? {
        val n = name.trim()
        if (n.isEmpty()) return "名稱不能空白"
        if (n == "全部" || n == "未分類") return "這個名稱系統已經在用"
        if (cats.any { it.id != selfId && it.name.equals(n, ignoreCase = true) }) {
            return "名稱已經有了，這一列不會存"
        }
        return null
    }

    fun addCategory(name: String): String? {
        val err = checkName(name, null)
        if (err != null) return err
        cats = cats + Category("c" + System.currentTimeMillis(), name.trim(), RuleType.MANUAL)
        persist()
        return null
    }

    fun renameCategory(id: String, name: String): String? {
        val err = checkName(name, id)
        if (err != null) return err
        cats = cats.map { if (it.id == id) it.copy(name = name.trim()) else it }
        persist()
        return null
    }

    fun setRule(id: String, rule: RuleType, param: String) {
        cats = cats.map { if (it.id == id) it.copy(rule = rule, param = param.trim()) else it }
        persist()
        startAnalysis(getApplication<Application>().applicationContext)
    }

    fun deleteCategories(ids: Set<String>) {
        cats = cats.filter { it.id !in ids || it.isSystem }
        folderCats = folderCats.mapValues { (_, v) -> v - ids }.filterValues { it.isNotEmpty() }
        added = added.mapValues { (_, v) -> v - ids }.filterValues { it.isNotEmpty() }
        removed = removed.mapValues { (_, v) -> v - ids }.filterValues { it.isNotEmpty() }
        persist()
    }

    /** 檔案已經被系統刪掉之後，把它們從清單和記憶裡拿掉 */
    fun removeSongs(ids: Set<Long>) {
        rawSongs = rawSongs.filter { it.id !in ids }
        hiddenSongs = hiddenSongs - ids
        added = added - ids
        removed = removed - ids
        plays = plays - ids
        bpm = bpm - ids
        loud = loud - ids
        favs = favs - ids
        recent = recent.filter { it !in ids }
        speeds = speeds - ids
        lists = lists.map { it.copy(ids = it.ids.filter { x -> x !in ids }) }
        persist()
    }

    private fun persist() {
        val d = StoreData(
            cats, added, removed, plays, onboarded, bpm, loud, folderCats, hiddenFolders, hiddenSongs, favs, lists, recent, speeds,
            covers, coverMiss, autoCover, wifiOnly, albumCols, bigFont, edits,
        )
        viewModelScope.launch(Dispatchers.IO) { store.save(d) }
    }
}
