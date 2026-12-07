package com.archiekuo.localmusic

import android.content.ContentValues
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.provider.MediaStore
import android.provider.Settings
import android.widget.Toast
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectDragGestures
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlin.math.abs
import kotlin.math.roundToLong

private const val MIN_CLIP_MS = 500L

private fun cleanName(s: String): String =
    s.replace(Regex("[\\\\/:*?\"<>|\\n\\r]"), " ").trim().trimEnd('.').take(80)

private fun displayExists(ctx: Context, display: String): Boolean =
    ctx.contentResolver.query(
        MediaStore.Audio.Media.EXTERNAL_CONTENT_URI, arrayOf(MediaStore.Audio.Media._ID),
        "${MediaStore.Audio.Media.DISPLAY_NAME}=?", arrayOf(display), null,
    )?.use { it.count > 0 } ?: false

/** 沒填名字時用「歌名 剪輯1」，已經有就 2、3… */
fun nextClipName(ctx: Context, song: Song): String {
    val base = cleanName(song.title).ifEmpty { "歌曲" }
    var n = 1
    while (displayExists(ctx, "$base 剪輯$n.mp3")) n++
    return "$base 剪輯$n"
}

/** 剪一段存到 Music/剪輯，回傳新檔的 Uri */
fun saveClip(
    ctx: Context,
    song: Song,
    name: String,
    startMs: Long,
    endMs: Long,
    bitrate: Int,
    fadeMs: Int,
    onProgress: (Float) -> Unit,
): Uri {
    val resolver = ctx.contentResolver
    val values = ContentValues().apply {
        put(MediaStore.Audio.Media.DISPLAY_NAME, "$name.mp3")
        put(MediaStore.Audio.Media.MIME_TYPE, "audio/mpeg")
        put(MediaStore.Audio.Media.RELATIVE_PATH, "Music/剪輯")
        put(MediaStore.Audio.Media.TITLE, name)
        put(MediaStore.Audio.Media.ARTIST, song.artist)
        put(MediaStore.Audio.Media.ALBUM, song.album)
        put(MediaStore.Audio.Media.IS_PENDING, 1)
    }
    val uri = resolver.insert(MediaStore.Audio.Media.getContentUri(MediaStore.VOLUME_EXTERNAL_PRIMARY), values)
        ?: throw java.io.IOException("無法建立檔案")
    try {
        val out = resolver.openOutputStream(uri) ?: throw java.io.IOException("無法寫入檔案")
        out.use { AudioClip.clipToMp3(ctx, song.uri, startMs, endMs, it, bitrate, fadeMs, onProgress) }
        val done = ContentValues().apply { put(MediaStore.Audio.Media.IS_PENDING, 0) }
        resolver.update(uri, done, null, null)
        return uri
    } catch (e: Throwable) {
        try { resolver.delete(uri, null, null) } catch (_: Exception) {}
        throw e
    }
}

/** 把剪好的檔複製一份放到「鈴聲」資料夾，再設成來電鈴聲 */
private fun setAsRingtone(ctx: Context, src: Uri, name: String): Boolean {
    if (!Settings.System.canWrite(ctx)) {
        Toast.makeText(ctx, "請先允許「修改系統設定」，回來再按一次", Toast.LENGTH_LONG).show()
        ctx.startActivity(
            Intent(Settings.ACTION_MANAGE_WRITE_SETTINGS, Uri.parse("package:${ctx.packageName}")).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK),
        )
        return false
    }
    val resolver = ctx.contentResolver
    val values = ContentValues().apply {
        put(MediaStore.Audio.Media.DISPLAY_NAME, "$name.mp3")
        put(MediaStore.Audio.Media.MIME_TYPE, "audio/mpeg")
        put(MediaStore.Audio.Media.RELATIVE_PATH, "Ringtones")
        put(MediaStore.Audio.Media.TITLE, name)
        put(MediaStore.Audio.Media.IS_RINGTONE, 1)
        put(MediaStore.Audio.Media.IS_MUSIC, 0)
        put(MediaStore.Audio.Media.IS_PENDING, 1)
    }
    val dst = resolver.insert(MediaStore.Audio.Media.getContentUri(MediaStore.VOLUME_EXTERNAL_PRIMARY), values) ?: return false
    return try {
        resolver.openInputStream(src)!!.use { i -> resolver.openOutputStream(dst)!!.use { o -> i.copyTo(o) } }
        resolver.update(dst, ContentValues().apply { put(MediaStore.Audio.Media.IS_PENDING, 0) }, null, null)
        android.media.RingtoneManager.setActualDefaultRingtoneUri(ctx, android.media.RingtoneManager.TYPE_RINGTONE, dst)
        true
    } catch (e: Exception) {
        try { resolver.delete(dst, null, null) } catch (_: Exception) {}
        false
    }
}

@Composable
private fun StepBtn(label: String, onClick: () -> Unit, modifier: Modifier = Modifier) {
    val p = LocalPal.current
    Box(
        modifier.height(50.dp).clip(RoundedCornerShape(12.dp)).border(1.dp, p.border, RoundedCornerShape(12.dp)).clickable(onClick = onClick),
        contentAlignment = Alignment.Center,
    ) { Text(label, color = p.text, fontSize = 16.sp) }
}

@Composable
fun ClipScreen(vm: LibraryViewModel, conn: PlayerConnection, song: Song, onClose: () -> Unit) {
    val p = LocalPal.current
    val ctx = LocalContext.current
    val scope = rememberCoroutineScope()
    BackHandler { conn.cancelPreview(); onClose() }

    // 先掃一遍整首歌，畫出音波
    var waveFailed by remember { mutableStateOf(false) }
    val wave by produceState<Wave?>(null, song.id) {
        value = try {
            withContext(Dispatchers.IO) { AudioClip.waveform(ctx, song.uri, song.durationMs, 240) }
        } catch (e: Exception) {
            waveFailed = true
            null
        }
    }
    val dur = (wave?.durationMs?.takeIf { it > 1000 } ?: song.durationMs).coerceAtLeast(MIN_CLIP_MS * 2)

    var startMs by remember { mutableLongStateOf(0L) }
    var endMs by remember { mutableLongStateOf(dur) }
    var endTouched by remember { mutableStateOf(false) }
    // 音波掃完、長度確定後：結尾還沒動過就跟著歌的實際長度；動過的就只做範圍限制
    androidx.compose.runtime.LaunchedEffect(dur) {
        if (!endTouched) endMs = dur else if (endMs > dur) endMs = dur
        if (startMs > endMs - MIN_CLIP_MS) startMs = (endMs - MIN_CLIP_MS).coerceAtLeast(0L)
    }

    var name by remember { mutableStateOf("") }
    var bitrate by remember { mutableStateOf(192) }
    var fade by remember { mutableStateOf(false) }
    var progress by remember { mutableFloatStateOf(-1f) }
    var savedUri by remember { mutableStateOf<Uri?>(null) }
    var savedName by remember { mutableStateOf("") }
    var error by remember { mutableStateOf<String?>(null) }

    fun setStart(v: Long) { startMs = v.coerceIn(0L, endMs - MIN_CLIP_MS) }
    fun setEnd(v: Long) { endTouched = true; endMs = v.coerceIn(startMs + MIN_CLIP_MS, dur) }

    suspend fun ensureCurrent() {
        if (conn.currentId != song.id) {
            conn.playList(listOf(song), 0)
            var w = 0
            while (conn.currentId != song.id && w < 40) { delay(50); w++ }
        }
    }

    val previewing = conn.isPlaying && conn.currentId == song.id

    Column(Modifier.fillMaxSize().background(p.bg)) {
        Row(Modifier.fillMaxWidth().padding(horizontal = 8.dp, vertical = 4.dp), verticalAlignment = Alignment.CenterVertically) {
            IconTap(IcBack, "返回", p.text, { conn.cancelPreview(); onClose() }, 24.dp, 48.dp)
            Column(Modifier.weight(1f)) {
                Text("剪成 mp3", color = p.text, fontSize = 20.sp, fontWeight = FontWeight.Bold)
                Text(song.title, color = p.muted, fontSize = 14.sp, maxLines = 1, overflow = androidx.compose.ui.text.style.TextOverflow.Ellipsis)
            }
        }
        Column(Modifier.weight(1f).verticalScroll(rememberScrollState()).padding(horizontal = 16.dp)) {
            if (savedUri != null) {
                Column(
                    Modifier.padding(bottom = 14.dp).fillMaxWidth().clip(RoundedCornerShape(16.dp)).background(p.surface)
                        .border(1.5.dp, p.accent, RoundedCornerShape(16.dp)).padding(16.dp),
                ) {
                    Text("已存好", color = p.accent, fontSize = 20.sp, fontWeight = FontWeight.Bold)
                    Text("「$savedName.mp3」\n在手機的 Music／剪輯 資料夾，也已經出現在歌曲裡。", color = p.text, fontSize = 16.sp, modifier = Modifier.padding(top = 6.dp))
                    Row(Modifier.padding(top = 12.dp), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                        PillButton("分享", enabled = true, primary = false, modifier = Modifier.weight(1f)) {
                            val i = Intent(Intent.ACTION_SEND).apply {
                                type = "audio/mpeg"
                                putExtra(Intent.EXTRA_STREAM, savedUri)
                                addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
                            }
                            ctx.startActivity(Intent.createChooser(i, "分享").addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
                        }
                        PillButton("設成來電鈴聲", enabled = true, primary = false, modifier = Modifier.weight(1f)) {
                            val u = savedUri
                            if (u != null) {
                                scope.launch {
                                    val ok = withContext(Dispatchers.IO) { setAsRingtone(ctx, u, savedName) }
                                    if (ok) Toast.makeText(ctx, "已設成來電鈴聲", Toast.LENGTH_SHORT).show()
                                }
                            }
                        }
                    }
                    Row(Modifier.padding(top = 10.dp), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                        PillButton("再剪一段", enabled = true, primary = false, modifier = Modifier.weight(1f)) { savedUri = null; name = "" }
                        PillButton("完成", enabled = true, primary = true, modifier = Modifier.weight(1f)) { conn.cancelPreview(); onClose() }
                    }
                }
            }
            // ---- 音波＋兩個把手 ----
            Box(
                Modifier
                    .fillMaxWidth()
                    .height(150.dp)
                    .clip(RoundedCornerShape(16.dp))
                    .background(p.surface)
                    .border(1.dp, p.border, RoundedCornerShape(16.dp)),
            ) {
                var widthPx by remember { mutableStateOf(1f) }
                var active by remember { mutableStateOf(0) } // 1 = 開頭, 2 = 結尾
                fun msAt(x: Float): Long = ((x / widthPx).coerceIn(0f, 1f) * dur / 100f).roundToLong() * 100L
                fun nearest(x: Float): Int {
                    val sx = startMs.toFloat() / dur * widthPx
                    val ex = endMs.toFloat() / dur * widthPx
                    return if (abs(x - sx) <= abs(x - ex)) 1 else 2
                }
                Canvas(
                    Modifier
                        .fillMaxSize()
                        .pointerInput(dur) {
                            detectTapGestures { o ->
                                if (nearest(o.x) == 1) setStart(msAt(o.x)) else setEnd(msAt(o.x))
                            }
                        }
                        .pointerInput(dur) {
                            detectDragGestures(
                                onDragStart = { o -> active = nearest(o.x) },
                                onDragEnd = { active = 0 },
                                onDragCancel = { active = 0 },
                            ) { change, _ ->
                                change.consume()
                                if (active == 1) setStart(msAt(change.position.x)) else if (active == 2) setEnd(msAt(change.position.x))
                            }
                        },
                ) {
                    widthPx = size.width
                    val w = wave
                    val h = size.height
                    val sx = startMs.toFloat() / dur * size.width
                    val ex = endMs.toFloat() / dur * size.width
                    // 選到的範圍
                    drawRect(p.accent.copy(alpha = 0.16f), Offset(sx, 0f), Size(ex - sx, h))
                    if (w != null) {
                        val n = w.peaks.size
                        val bw = size.width / n
                        for (i in 0 until n) {
                            val x = i * bw
                            val inside = x + bw / 2 in sx..ex
                            val bh = (w.peaks[i] * (h * 0.78f)).coerceAtLeast(3f)
                            drawRect(
                                if (inside) p.accent else p.muted.copy(alpha = 0.5f),
                                Offset(x + bw * 0.15f, (h - bh) / 2f),
                                Size(bw * 0.7f, bh),
                            )
                        }
                    }
                    // 目前播放位置
                    if (conn.currentId == song.id && conn.durationMs > 0) {
                        val px = conn.positionMs.toFloat() / conn.durationMs * size.width
                        drawRect(Color.White.copy(alpha = 0.85f), Offset(px - 1f, 0f), Size(2f, h))
                    }
                    // 把手
                    drawRect(p.gold, Offset(sx - 2f, 0f), Size(4f, h))
                    drawRect(p.gold, Offset(ex - 2f, 0f), Size(4f, h))
                    drawCircle(p.gold, 13f, Offset(sx, 14f))
                    drawCircle(p.gold, 13f, Offset(ex, h - 14f))
                }
                if (wave == null) {
                    Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                        Text(if (waveFailed) "音波讀不出來，仍可用時間剪" else "分析聲音中…", color = p.muted, fontSize = 15.sp)
                    }
                }
            }
            Text("拖動金色的線，或點一下音波，選要留下的一段", color = p.muted, fontSize = 13.sp, modifier = Modifier.padding(top = 6.dp))

            // ---- 開頭、結尾 ----
            Row(Modifier.fillMaxWidth().padding(top = 14.dp), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                TimeBlock("開頭", startMs, Modifier.weight(1f)) { d -> setStart(startMs + d) }
                TimeBlock("結尾", endMs, Modifier.weight(1f)) { d -> setEnd(endMs + d) }
            }
            Text(
                "剪出來的長度：" + fmtTimeMs(endMs - startMs),
                color = p.text, fontSize = 18.sp, fontWeight = FontWeight.Medium, textAlign = TextAlign.Center,
                modifier = Modifier.fillMaxWidth().padding(top = 10.dp),
            )

            Row(Modifier.fillMaxWidth().padding(top = 10.dp), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                PillButton("開頭＝目前播放位置", enabled = conn.currentId == song.id, primary = false, modifier = Modifier.weight(1f)) { setStart(conn.positionMs) }
                PillButton("結尾＝目前播放位置", enabled = conn.currentId == song.id, primary = false, modifier = Modifier.weight(1f)) { setEnd(conn.positionMs) }
            }
            Row(Modifier.fillMaxWidth().padding(top = 10.dp), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                PillButton(if (previewing) "停止試聽" else "試聽這一段", enabled = true, primary = true, modifier = Modifier.weight(1f)) {
                    if (previewing) {
                        conn.cancelPreview()
                        conn.pauseNow()
                    } else {
                        scope.launch {
                            ensureCurrent()
                            conn.preview(startMs, endMs)
                        }
                    }
                }
                PillButton("只重複這一段", enabled = true, primary = false, modifier = Modifier.weight(1f)) {
                    scope.launch {
                        ensureCurrent()
                        conn.setAB(startMs, endMs)
                        conn.seekTo(startMs)
                        if (!conn.isPlaying) conn.toggle()
                        Toast.makeText(ctx, "正在重複這一段（播放畫面可取消）", Toast.LENGTH_SHORT).show()
                    }
                }
            }

            // ---- 選項 ----
            Text("音質", color = p.muted, fontSize = 14.sp, modifier = Modifier.padding(top = 16.dp, bottom = 6.dp))
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                listOf(128 to "標準", 192 to "高", 320 to "最高").forEach { (b, n) -> Chip("$n（$b）", bitrate == b, { bitrate = b }) }
                Chip("淡入淡出", fade, { fade = !fade })
            }

            Text("檔名（不填就用自動名字）", color = p.muted, fontSize = 14.sp, modifier = Modifier.padding(top = 16.dp, bottom = 6.dp))
            Box(
                Modifier.fillMaxWidth().height(52.dp).clip(RoundedCornerShape(12.dp)).background(p.selected)
                    .border(1.5.dp, p.accent, RoundedCornerShape(12.dp)).padding(horizontal = 14.dp),
                contentAlignment = Alignment.CenterStart,
            ) {
                if (name.isEmpty()) Text("${cleanName(song.title)} 剪輯1", color = p.muted, fontSize = 16.sp)
                BasicTextField(
                    value = name, onValueChange = { name = it }, singleLine = true,
                    textStyle = TextStyle(color = p.text, fontSize = 18.sp),
                    cursorBrush = SolidColor(p.accent),
                    keyboardOptions = KeyboardOptions(imeAction = ImeAction.Done),
                    keyboardActions = KeyboardActions(onDone = {}),
                    modifier = Modifier.fillMaxWidth(),
                )
            }


            Box(Modifier.height(12.dp))
        }
        if (savedUri == null) {
            Column(Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 10.dp)) {
                error?.let { Text(it, color = p.red, fontSize = 15.sp, modifier = Modifier.padding(bottom = 8.dp)) }
                PillButton(
                    if (progress >= 0f) "剪輯中 ${(progress * 100).toInt()}%…" else "存成 mp3",
                    enabled = progress < 0f && endMs - startMs >= MIN_CLIP_MS,
                    primary = true,
                    modifier = Modifier.fillMaxWidth(),
                ) {
                    error = null
                    progress = 0f
                    conn.cancelPreview()
                    val s = startMs
                    val e = endMs
                    val b = bitrate
                    val f = if (fade) 600 else 0
                    scope.launch {
                        try {
                            val (u, n) = withContext(Dispatchers.IO) {
                                val nm = cleanName(name).ifEmpty { nextClipName(ctx, song) }
                                val final = if (displayExists(ctx, "$nm.mp3")) nextClipName(ctx, song) else nm
                                saveClip(ctx, song, final, s, e, b, f) { progress = it } to final
                            }
                            savedUri = u
                            savedName = n
                            vm.refresh(ctx)
                        } catch (ex: Throwable) {
                            error = "剪輯失敗：" + (ex.message ?: "不明原因") + "\n（受保護的歌或損壞的檔案剪不了）"
                        } finally {
                            progress = -1f
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun TimeBlock(label: String, ms: Long, modifier: Modifier, onStep: (Long) -> Unit) {
    val p = LocalPal.current
    Column(modifier, horizontalAlignment = Alignment.CenterHorizontally) {
        Text(label, color = p.muted, fontSize = 15.sp)
        Text(fmtTimeMs(ms), color = p.gold, fontSize = 26.sp, fontWeight = FontWeight.Bold, style = NumStyle)
        Row(Modifier.padding(top = 6.dp), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
            StepBtn("−1秒", { onStep(-1000) }, Modifier.weight(1f))
            StepBtn("＋1秒", { onStep(1000) }, Modifier.weight(1f))
        }
        Row(Modifier.padding(top = 6.dp), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
            StepBtn("−0.1", { onStep(-100) }, Modifier.weight(1f))
            StepBtn("＋0.1", { onStep(100) }, Modifier.weight(1f))
        }
    }
}
