package com.archiekuo.localmusic

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.net.ConnectivityManager
import android.net.NetworkCapabilities
import android.net.Uri
import android.util.LruCache
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import org.json.JSONObject
import java.io.File
import java.io.IOException
import java.net.HttpURLConnection
import java.net.URL
import java.net.URLEncoder

/** 同一張專輯共用一張封面；沒有專輯名稱的歌，用歌名＋歌手 */
fun coverKey(s: Song): String =
    if (s.album.isNotBlank()) "a:" + s.album.lowercase()
    else "s:" + s.title.lowercase() + "|" + s.artist.lowercase()

/** 上網找到的、或自己從相簿選的封面，存在手機裡 */
object CoverStore {
    var map by mutableStateOf<Map<String, String>>(emptyMap())
    var dir: File? = null

    fun file(name: String): File? = dir?.let { File(it, name) }
}

object CoverFile {
    private val cache = object : LruCache<String, Bitmap>(16 * 1024 * 1024) {
        override fun sizeOf(key: String, value: Bitmap): Int = value.byteCount
    }

    fun load(name: String, px: Int): Bitmap? {
        val key = "${name}_$px"
        cache.get(key)?.let { return it }
        val f = CoverStore.file(name) ?: return null
        if (!f.exists()) return null
        return try {
            val o = BitmapFactory.Options().apply { inJustDecodeBounds = true }
            BitmapFactory.decodeFile(f.path, o)
            var sample = 1
            while (o.outWidth / (sample * 2) >= px && o.outHeight / (sample * 2) >= px) sample *= 2
            val b = BitmapFactory.decodeFile(f.path, BitmapFactory.Options().apply { inSampleSize = sample })
            if (b != null) cache.put(key, b)
            b
        } catch (e: Throwable) {
            null
        }
    }

    fun clear() = cache.evictAll()

    fun nameFor(key: String): String = Integer.toHexString(key.hashCode()) + ".jpg"
}

fun onUnmeteredNetwork(ctx: Context): Boolean {
    val cm = ctx.getSystemService(Context.CONNECTIVITY_SERVICE) as? ConnectivityManager ?: return false
    val caps = cm.getNetworkCapabilities(cm.activeNetwork) ?: return false
    return caps.hasCapability(NetworkCapabilities.NET_CAPABILITY_NOT_METERED)
}

fun hasNetwork(ctx: Context): Boolean {
    val cm = ctx.getSystemService(Context.CONNECTIVITY_SERVICE) as? ConnectivityManager ?: return false
    val caps = cm.getNetworkCapabilities(cm.activeNetwork) ?: return false
    return caps.hasCapability(NetworkCapabilities.NET_CAPABILITY_INTERNET)
}

/**
 * 上網找封面：先問 iTunes，再問 MusicBrainz／Cover Art Archive。
 * 只送歌名、專輯、歌手。回傳 null = 查過了但沒有；丟 IOException = 網路出問題（不要記成沒有）。
 */
object CoverFetcher {
    private const val UA = "LocalMusic/2.0 (personal music player)"

    private fun http(url: String, accept404: Boolean = true): ByteArray? {
        val c = URL(url).openConnection() as HttpURLConnection
        c.connectTimeout = 10_000
        c.readTimeout = 15_000
        c.setRequestProperty("User-Agent", UA)
        c.instanceFollowRedirects = true
        try {
            val code = c.responseCode
            if (code == 404 && accept404) return null
            if (code != 200) throw IOException("HTTP $code")
            val out = java.io.ByteArrayOutputStream()
            c.inputStream.use { ins ->
                val buf = ByteArray(8192)
                while (true) {
                    val n = ins.read(buf)
                    if (n < 0) break
                    out.write(buf, 0, n)
                    if (out.size() > 4_000_000) throw IOException("too big")
                }
            }
            return out.toByteArray()
        } finally {
            c.disconnect()
        }
    }

    private fun norm(s: String): String = s.lowercase().filter { it.isLetterOrDigit() }

    private fun enc(s: String): String = URLEncoder.encode(s, "UTF-8")

    private fun itunes(song: Song, country: String): String? {
        val hasAlbum = song.album.isNotBlank()
        val term = if (hasAlbum) "${song.artist} ${song.album}".trim() else "${song.title} ${song.artist}".trim()
        val entity = if (hasAlbum) "album" else "song"
        val bytes = http("https://itunes.apple.com/search?term=${enc(term)}&entity=$entity&limit=5&country=$country") ?: return null
        val arr = JSONObject(String(bytes, Charsets.UTF_8)).optJSONArray("results") ?: return null
        val wantAlbum = norm(song.album)
        val wantTitle = norm(song.title)
        val wantArtist = norm(song.artist)
        for (i in 0 until arr.length()) {
            val o = arr.getJSONObject(i)
            val art = norm(o.optString("artistName"))
            val artistOk = wantArtist.isEmpty() || art.contains(wantArtist) || wantArtist.contains(art)
            val nameOk = if (hasAlbum) {
                val n = norm(o.optString("collectionName"))
                n.contains(wantAlbum) || wantAlbum.contains(n)
            } else {
                val n = norm(o.optString("trackName"))
                n.contains(wantTitle) || wantTitle.contains(n)
            }
            val ok = if (hasAlbum && wantArtist.isEmpty()) nameOk else (nameOk && artistOk)
            val url = o.optString("artworkUrl100")
            if (ok && url.isNotEmpty()) return url.replace("100x100bb", "600x600bb")
        }
        return null
    }

    private fun musicBrainz(song: Song): ByteArray? {
        if (song.album.isBlank()) return null
        val q = "release:\"${song.album}\"" + if (song.artist.isNotBlank()) " AND artist:\"${song.artist}\"" else ""
        val bytes = http("https://musicbrainz.org/ws/2/release/?query=${enc(q)}&fmt=json&limit=3") ?: return null
        val arr = JSONObject(String(bytes, Charsets.UTF_8)).optJSONArray("releases") ?: return null
        for (i in 0 until arr.length()) {
            val o = arr.getJSONObject(i)
            if (o.optInt("score", 0) < 90) continue
            Thread.sleep(1100)
            val img = http("https://coverartarchive.org/release/${o.getString("id")}/front-500")
            if (img != null) return img
        }
        return null
    }

    /** 找到回傳圖檔內容；查過沒有回傳 null；網路出問題丟 IOException */
    fun find(song: Song): ByteArray? {
        for (country in listOf("TW", "US")) {
            val url = itunes(song, country)
            if (url != null) {
                val img = http(url)
                if (img != null) return img
            }
            Thread.sleep(2500)
        }
        Thread.sleep(1100)
        return musicBrainz(song)
    }
}

fun saveCoverBytes(name: String, bytes: ByteArray): Boolean {
    val bmp = BitmapFactory.decodeByteArray(bytes, 0, bytes.size) ?: return false
    val f = CoverStore.file(name) ?: return false
    return try {
        val scaled = if (maxOf(bmp.width, bmp.height) > 800) {
            val r = 800f / maxOf(bmp.width, bmp.height)
            Bitmap.createScaledBitmap(bmp, (bmp.width * r).toInt(), (bmp.height * r).toInt(), true)
        } else bmp
        f.outputStream().use { scaled.compress(Bitmap.CompressFormat.JPEG, 88, it) }
        CoverFile.clear()
        true
    } catch (e: Throwable) {
        false
    }
}

fun saveCoverFromUri(ctx: Context, name: String, uri: Uri): Boolean = try {
    val bytes = ctx.contentResolver.openInputStream(uri)?.use { it.readBytes() }
    bytes != null && saveCoverBytes(name, bytes)
} catch (e: Throwable) {
    false
}

@Composable
private fun Toggle(on: Boolean, onToggle: () -> Unit) {
    val p = LocalPal.current
    Box(
        Modifier
            .width(50.dp)
            .height(30.dp)
            .clip(RoundedCornerShape(15.dp))
            .background(if (on) p.accent else p.border)
            .clickable(onClick = onToggle),
    ) {
        Box(
            Modifier
                .padding(3.dp)
                .size(24.dp)
                .align(if (on) Alignment.CenterEnd else Alignment.CenterStart)
                .clip(CircleShape)
                .background(if (on) p.onAccent else p.muted),
        )
    }
}

/** 設定 → 封面 */
@Composable
fun CoversScreen(vm: LibraryViewModel, onClose: () -> Unit) {
    val p = LocalPal.current
    val ctx = LocalContext.current
    BackHandler { onClose() }
    var pickKey by remember { mutableStateOf<String?>(null) }
    val picker = rememberLauncherForActivityResult(ActivityResultContracts.GetContent()) { uri ->
        val k = pickKey
        if (uri != null && k != null) vm.setCover(ctx, k, uri)
        pickKey = null
    }
    val missing = vm.missingCovers()

    Column(
        Modifier
            .fillMaxSize()
            .background(p.bg)
            .pointerInput(Unit) { detectTapGestures { } },
    ) {
        Row(Modifier.fillMaxWidth().padding(horizontal = 8.dp, vertical = 4.dp), verticalAlignment = Alignment.CenterVertically) {
            IconTap(IcBack, "返回", p.text, onClose, 24.dp)
            Column(Modifier.weight(1f)) {
                Text("封面", style = SerifBold, color = p.text, fontSize = 21.sp)
                Text("設定 › 封面", color = p.muted, fontSize = 13.sp)
            }
        }
        Column(
            Modifier
                .padding(horizontal = 16.dp, vertical = 8.dp)
                .fillMaxWidth()
                .clip(RoundedCornerShape(16.dp))
                .background(p.surface)
                .border(1.dp, p.border, RoundedCornerShape(16.dp))
                .padding(16.dp),
        ) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text("自動上網找封面", color = p.text, fontSize = 16.sp, fontWeight = FontWeight.Medium, modifier = Modifier.weight(1f))
                Toggle(vm.autoCover) { vm.setAutoCover(ctx, !vm.autoCover) }
            }
            Text(
                "只會把歌名、專輯和歌手送去查封面，歌曲內容不會上傳。找到的圖存在手機裡，之後不用再查。",
                color = p.muted, fontSize = 13.sp, lineHeight = 20.sp, modifier = Modifier.padding(top = 8.dp),
            )
            Row(Modifier.padding(top = 12.dp).clickable { vm.applyWifiOnly(!vm.wifiOnly) }, verticalAlignment = Alignment.CenterVertically) {
                CheckCircle(vm.wifiOnly)
                Text("只在 Wi-Fi 時找", color = p.text, fontSize = 15.sp, modifier = Modifier.padding(start = 10.dp))
            }
        }
        Row(Modifier.fillMaxWidth().padding(horizontal = 20.dp, vertical = 6.dp)) {
            Text(
                if (vm.coverBusy) "正在找… ${fmtCount(vm.coverDone)} ／ ${fmtCount(vm.coverTotal)}" else "已找到 ${fmtCount(vm.covers.size)} 張",
                color = p.sub, fontSize = 14.sp, style = NumStyle, modifier = Modifier.weight(1f),
            )
            Text(vm.coverMessage, color = p.muted, fontSize = 13.sp)
        }
        if (vm.coverBusy && vm.coverTotal > 0) {
            Box(Modifier.padding(horizontal = 20.dp).fillMaxWidth().height(7.dp).clip(RoundedCornerShape(4.dp)).background(p.border)) {
                Box(Modifier.fillMaxWidth(vm.coverDone.toFloat() / vm.coverTotal).height(7.dp).clip(RoundedCornerShape(4.dp)).background(p.accent))
            }
        }
        Row(Modifier.fillMaxWidth().padding(start = 20.dp, end = 12.dp, top = 12.dp, bottom = 2.dp), verticalAlignment = Alignment.CenterVertically) {
            Text("找不到的（${fmtCount(missing.size)} 張）", color = p.muted, fontSize = 14.sp, modifier = Modifier.weight(1f))
            if (missing.isNotEmpty()) {
                Box(
                    Modifier.height(36.dp).clip(RoundedCornerShape(18.dp)).border(1.dp, p.border, RoundedCornerShape(18.dp))
                        .clickable { vm.retryAllCovers(ctx) }.padding(horizontal = 14.dp),
                    contentAlignment = Alignment.Center,
                ) { Text("全部重找", color = p.accent, fontSize = 13.sp) }
            }
        }
        LazyColumn(Modifier.weight(1f).fillMaxWidth()) {
            items(missing, key = { coverKey(it) }) { s ->
                Row(
                    Modifier.fillMaxWidth().height(68.dp).padding(horizontal = 16.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(10.dp),
                ) {
                    CoverArt(s, 48.dp, 12.dp)
                    Column(Modifier.weight(1f)) {
                        Text(if (s.album.isNotBlank()) s.album else s.title, color = p.text, fontSize = 15.sp, fontWeight = FontWeight.Medium, maxLines = 1, overflow = TextOverflow.Ellipsis)
                        Text(s.artistLabel, color = p.muted, fontSize = 13.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
                    }
                    Box(
                        Modifier.height(36.dp).clip(RoundedCornerShape(18.dp)).border(1.dp, p.border, RoundedCornerShape(18.dp))
                            .clickable { vm.retryCover(ctx, coverKey(s)) }.padding(horizontal = 12.dp),
                        contentAlignment = Alignment.Center,
                    ) { Text("重找", color = p.text, fontSize = 13.sp) }
                    Box(
                        Modifier.height(36.dp).clip(RoundedCornerShape(18.dp)).border(1.dp, p.border, RoundedCornerShape(18.dp))
                            .clickable {
                                pickKey = coverKey(s)
                                picker.launch("image/*")
                            }.padding(horizontal = 12.dp),
                        contentAlignment = Alignment.Center,
                    ) { Text("從相簿選", color = p.text, fontSize = 13.sp) }
                }
            }
        }
    }
}
