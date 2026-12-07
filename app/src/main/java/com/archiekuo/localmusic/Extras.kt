package com.archiekuo.localmusic

import android.content.Context
import android.content.Intent
import android.widget.Toast
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

/** 每首歌右邊的「⋯」：點了就打開這首歌的選單 */
class SongActions(val open: (Song) -> Unit)

val LocalSongActions = staticCompositionLocalOf<SongActions?> { null }

fun shareSong(ctx: Context, song: Song) {
    val i = Intent(Intent.ACTION_SEND).apply {
        type = "audio/*"
        putExtra(Intent.EXTRA_STREAM, song.uri)
        putExtra(Intent.EXTRA_SUBJECT, song.title)
        addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
    }
    ctx.startActivity(Intent.createChooser(i, "分享「${song.title}」").addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
}

@Composable
private fun MenuItem(icon: androidx.compose.ui.graphics.vector.ImageVector, text: String, onClick: () -> Unit) {
    val p = LocalPal.current
    Row(
        Modifier.fillMaxWidth().height(58.dp).clickable(onClick = onClick).padding(horizontal = 8.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(16.dp),
    ) {
        Ico(icon, p.accent, 24.dp)
        Text(text, color = p.text, fontSize = 18.sp)
    }
}

/** 底部選單的外殼：點外面關閉 */
@Composable
fun BottomSheetDialog(onClose: () -> Unit, content: @Composable () -> Unit) {
    val p = LocalPal.current
    Dialog(onDismissRequest = onClose, properties = DialogProperties(usePlatformDefaultWidth = false)) {
        Box(Modifier.fillMaxSize().background(Color(0x99000000)).clickable(onClick = onClose), contentAlignment = Alignment.BottomCenter) {
            Column(
                Modifier
                    .fillMaxWidth()
                    .clip(RoundedCornerShape(topStart = 24.dp, topEnd = 24.dp))
                    .background(p.surface)
                    .clickable(enabled = false) {}
                    .navigationBarsPadding()
                    .padding(horizontal = 16.dp, vertical = 14.dp),
            ) { content() }
        }
    }
}

@Composable
fun SongMenuSheet(
    song: Song,
    vm: LibraryViewModel,
    conn: PlayerConnection,
    onClip: (Song) -> Unit,
    onEdit: (Song) -> Unit,
    onClose: () -> Unit,
) {
    val p = LocalPal.current
    val ctx = LocalContext.current
    var addList by remember { mutableStateOf(false) }
    BottomSheetDialog(onClose) {
        Text(song.title, color = p.text, fontSize = 19.sp, fontWeight = FontWeight.Bold, maxLines = 1, overflow = TextOverflow.Ellipsis)
        Text(song.artistLabel, color = p.muted, fontSize = 14.sp, maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.padding(bottom = 6.dp))
        if (addList) {
            ListAddPanel(vm, listOf(song)) { onClose() }
        } else {
            MenuItem(IcNext, "下一首播放") { conn.playNext(song); Toast.makeText(ctx, "下一首會播這首", Toast.LENGTH_SHORT).show(); onClose() }
            MenuItem(IcQueue, "加到播放佇列最後面") { conn.addToQueue(song); Toast.makeText(ctx, "已加到最後面", Toast.LENGTH_SHORT).show(); onClose() }
            MenuItem(IcList, "加入清單") { addList = true }
            MenuItem(IcScissors, "剪成 mp3") { onClip(song); onClose() }
            MenuItem(IcEdit, "修改歌名／歌手／專輯") { onEdit(song); onClose() }
            MenuItem(IcShare, "分享") { shareSong(ctx, song); onClose() }
        }
    }
}

/** 修改歌曲資料：只改 app 裡顯示的歌名、歌手、專輯（檔案本身不動） */
@Composable
fun EditSongDialog(song: Song, onSave: (String, String, String) -> Unit, onClose: () -> Unit) {
    val p = LocalPal.current
    var title by remember { mutableStateOf(song.title) }
    var artist by remember { mutableStateOf(song.artist) }
    var album by remember { mutableStateOf(song.album) }
    Dialog(onDismissRequest = onClose, properties = DialogProperties(usePlatformDefaultWidth = false)) {
        Box(
            Modifier.fillMaxSize().background(Color(0x99000000)).clickable(onClick = onClose).statusBarsPadding().padding(12.dp),
            contentAlignment = Alignment.TopCenter,
        ) {
            Column(
                Modifier
                    .fillMaxWidth()
                    .clip(RoundedCornerShape(20.dp))
                    .background(p.surface)
                    .border(1.dp, p.border, RoundedCornerShape(20.dp))
                    .clickable(enabled = false) {}
                    .padding(16.dp),
            ) {
                Text("修改歌曲資料", color = p.text, fontSize = 20.sp)
                @Composable
                fun Field(label: String, value: String, onChange: (String) -> Unit) {
                    Text(label, color = p.muted, fontSize = 14.sp, modifier = Modifier.padding(top = 10.dp, bottom = 4.dp))
                    Box(
                        Modifier.fillMaxWidth().height(52.dp).clip(RoundedCornerShape(12.dp)).background(p.selected)
                            .border(1.dp, p.border, RoundedCornerShape(12.dp)).padding(horizontal = 14.dp),
                        contentAlignment = Alignment.CenterStart,
                    ) {
                        BasicTextField(
                            value = value, onValueChange = onChange, singleLine = true,
                            textStyle = TextStyle(color = p.text, fontSize = 18.sp),
                            cursorBrush = SolidColor(p.accent),
                            keyboardOptions = KeyboardOptions(imeAction = ImeAction.Next),
                            modifier = Modifier.fillMaxWidth(),
                        )
                    }
                }
                Field("歌名", title) { title = it }
                Field("歌手", artist) { artist = it }
                Field("專輯", album) { album = it }
                Row(Modifier.padding(top = 14.dp), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                    PillButton("取消", enabled = true, primary = false, modifier = Modifier.weight(1f)) { onClose() }
                    PillButton("儲存", enabled = title.isNotBlank(), primary = true, modifier = Modifier.weight(1f)) { onSave(title.trim(), artist.trim(), album.trim()) }
                }
            }
        }
    }
}

// ---------------- 歌詞 ----------------

private sealed interface LyricState {
    data object Loading : LyricState
    data object Offline : LyricState
    class Done(val r: LyricsResult) : LyricState
}

@Composable
private fun LyricField(label: String, value: String, onChange: (String) -> Unit, onDone: () -> Unit, modifier: Modifier = Modifier) {
    val p = LocalPal.current
    Text(label, color = p.muted, fontSize = 14.sp, modifier = Modifier.padding(top = 8.dp, bottom = 4.dp))
    Box(
        modifier.fillMaxWidth().height(52.dp).clip(RoundedCornerShape(12.dp)).background(p.selected)
            .border(1.dp, p.border, RoundedCornerShape(12.dp)).padding(horizontal = 14.dp),
        contentAlignment = Alignment.CenterStart,
    ) {
        BasicTextField(
            value = value, onValueChange = onChange, singleLine = true,
            textStyle = TextStyle(color = p.text, fontSize = 18.sp),
            cursorBrush = SolidColor(p.accent),
            keyboardOptions = KeyboardOptions(imeAction = ImeAction.Done),
            keyboardActions = androidx.compose.foundation.text.KeyboardActions(onDone = { onDone() }),
            modifier = Modifier.fillMaxWidth(),
        )
    }
}

@Composable
fun LyricsSheet(vm: LibraryViewModel, conn: PlayerConnection, song: Song) {
    val p = LocalPal.current
    val ctx = LocalContext.current
    var retry by remember { mutableIntStateOf(0) }
    // 0 = 看歌詞；1 = 重新搜尋；2 = 貼上歌詞
    var mode by remember { mutableIntStateOf(0) }
    var qTitle by remember { mutableStateOf(Lyrics.cleanTitle(song.title)) }
    var qArtist by remember { mutableStateOf(song.artist) }
    var pasted by remember { mutableStateOf("") }
    var manualQuery by remember { mutableStateOf<Pair<String, String>?>(null) }
    var override by remember { mutableStateOf<LyricsResult?>(null) }

    val state by produceState<LyricState>(LyricState.Loading, song.id, retry) {
        value = LyricState.Loading
        val c = withContext(Dispatchers.IO) { Lyrics.cached(ctx, song.id) }
        if (c != null && manualQuery == null) {
            value = LyricState.Done(c)
            return@produceState
        }
        val allowed = hasNetwork(ctx) && (!vm.wifiOnly || onUnmeteredNetwork(ctx))
        if (!allowed) {
            value = LyricState.Offline
            return@produceState
        }
        val mq = manualQuery
        value = try {
            LyricState.Done(withContext(Dispatchers.IO) {
                if (mq != null) Lyrics.fetch(ctx, song, mq.first, mq.second, manual = true) else Lyrics.fetch(ctx, song)
            })
        } catch (e: Exception) {
            LyricState.Offline
        }
    }
    val shown: LyricState = override?.let { LyricState.Done(it) } ?: state

    Text("歌詞", color = p.text, fontSize = 19.sp, fontWeight = FontWeight.Bold, modifier = Modifier.padding(bottom = 8.dp))
    when (mode) {
        1 -> Column(Modifier.fillMaxWidth().height(380.dp)) {
            Text("改成正確的歌名、歌手再找一次", color = p.muted, fontSize = 15.sp)
            fun go() {
                if (qTitle.isBlank()) return
                override = null
                manualQuery = qTitle to qArtist
                Lyrics.clearCache(ctx, song.id)
                retry++
                mode = 0
            }
            LyricField("歌名", qTitle, { qTitle = it }, { go() })
            LyricField("歌手", qArtist, { qArtist = it }, { go() })
            Row(Modifier.padding(top = 16.dp), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                PillButton("取消", enabled = true, primary = false, modifier = Modifier.weight(1f)) { mode = 0 }
                PillButton("搜尋", enabled = qTitle.isNotBlank(), primary = true, modifier = Modifier.weight(1f)) { go() }
            }
        }

        2 -> Column(Modifier.fillMaxWidth().height(380.dp)) {
            Text("把歌詞貼在下面（有 [00:12.30] 時間的也可以）", color = p.muted, fontSize = 15.sp)
            Box(
                Modifier.fillMaxWidth().weight(1f).padding(top = 8.dp).clip(RoundedCornerShape(12.dp)).background(p.selected)
                    .border(1.dp, p.border, RoundedCornerShape(12.dp)).padding(14.dp),
            ) {
                BasicTextField(
                    value = pasted, onValueChange = { pasted = it },
                    textStyle = TextStyle(color = p.text, fontSize = 18.sp, lineHeight = 26.sp),
                    cursorBrush = SolidColor(p.accent),
                    modifier = Modifier.fillMaxSize().verticalScroll(rememberScrollState()),
                )
            }
            Row(Modifier.padding(top = 12.dp), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                PillButton("取消", enabled = true, primary = false, modifier = Modifier.weight(1f)) { mode = 0 }
                PillButton("儲存", enabled = pasted.isNotBlank(), primary = true, modifier = Modifier.weight(1f)) {
                    override = Lyrics.savePasted(ctx, song.id, pasted)
                    mode = 0
                }
            }
        }

        else -> Box(Modifier.fillMaxWidth().height(380.dp), contentAlignment = Alignment.Center) {
            when (val s = shown) {
                LyricState.Loading -> Text("找歌詞中…", color = p.muted, fontSize = 17.sp)
                LyricState.Offline -> Column(horizontalAlignment = Alignment.CenterHorizontally) {
                    Text("未知", color = p.muted, fontSize = 40.sp, fontWeight = FontWeight.Bold)
                    Text(
                        if (vm.wifiOnly && hasNetwork(ctx) && !onUnmeteredNetwork(ctx)) "現在不是 Wi‑Fi，沒有上網找" else "現在沒有網路",
                        color = p.muted, fontSize = 15.sp, modifier = Modifier.padding(top = 6.dp),
                    )
                    LyricButtons(onSearch = { mode = 1 }, onPaste = { mode = 2 }, extra = "再試一次" to { retry++ })
                }

                is LyricState.Done -> {
                    val r = s.r
                    if (!r.found) {
                        Column(horizontalAlignment = Alignment.CenterHorizontally) {
                            Text("未知", color = p.muted, fontSize = 40.sp, fontWeight = FontWeight.Bold)
                            LyricButtons(onSearch = { mode = 1 }, onPaste = { mode = 2 }, extra = null)
                        }
                    } else {
                        Column(Modifier.fillMaxSize()) {
                            Box(Modifier.weight(1f).fillMaxWidth()) {
                                if (r.lines.isNotEmpty()) {
                                    val idx = Lyrics.currentIndex(r.lines, conn.positionMs)
                                    val ls = rememberLazyListState()
                                    LaunchedEffect(idx) { if (idx >= 0) ls.animateScrollToItem((idx - 2).coerceAtLeast(0)) }
                                    LazyColumn(Modifier.fillMaxSize(), state = ls) {
                                        itemsIndexed(r.lines) { i, l ->
                                            Text(
                                                l.text.ifBlank { "♪" },
                                                color = if (i == idx) p.accent else p.text.copy(alpha = 0.75f),
                                                fontSize = if (i == idx) 24.sp else 20.sp,
                                                fontWeight = if (i == idx) FontWeight.Bold else FontWeight.Normal,
                                                textAlign = TextAlign.Center,
                                                modifier = Modifier.fillMaxWidth().clickable { conn.seekTo(l.timeMs) }.padding(vertical = 9.dp),
                                            )
                                        }
                                    }
                                } else {
                                    Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState())) {
                                        Text(r.plain, color = p.text, fontSize = 20.sp, lineHeight = 32.sp, textAlign = TextAlign.Center, modifier = Modifier.fillMaxWidth())
                                    }
                                }
                            }
                            Row(Modifier.padding(top = 8.dp), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                                PillButton("重新搜尋", enabled = true, primary = false, modifier = Modifier.weight(1f)) { mode = 1 }
                                PillButton("貼上歌詞", enabled = true, primary = false, modifier = Modifier.weight(1f)) { mode = 2 }
                            }
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun LyricButtons(onSearch: () -> Unit, onPaste: () -> Unit, extra: Pair<String, () -> Unit>?) {
    Row(Modifier.padding(top = 20.dp), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
        PillButton("重新搜尋", enabled = true, primary = true, modifier = Modifier.width(150.dp)) { onSearch() }
        PillButton("貼上歌詞", enabled = true, primary = false, modifier = Modifier.width(150.dp)) { onPaste() }
    }
    if (extra != null) {
        PillButton(extra.first, enabled = true, primary = false, modifier = Modifier.padding(top = 10.dp).width(150.dp)) { extra.second() }
    }
}

// ---------------- 音效 ----------------

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun FxSheet(conn: PlayerConnection) {
    val p = LocalPal.current
    val ctx = LocalContext.current
    var preset by remember { mutableIntStateOf(Prefs.eqPreset(ctx)) }
    var gain by remember { mutableIntStateOf(Prefs.gainDb(ctx)) }
    var bass by remember { mutableStateOf(Prefs.bass(ctx)) }
    var fade by remember { mutableStateOf(Prefs.fade(ctx)) }
    Text("音效", color = p.text, fontSize = 19.sp, fontWeight = FontWeight.Bold, modifier = Modifier.padding(bottom = 8.dp))
    Column(Modifier.heightIn(max = 400.dp).verticalScroll(rememberScrollState())) {
        Text("音色", color = p.muted, fontSize = 14.sp, modifier = Modifier.padding(bottom = 6.dp))
        FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            FxPresets.names.forEachIndexed { i, n ->
                Chip(n, preset == i, { preset = i; Prefs.setEqPreset(ctx, i); conn.refreshSettings() })
            }
        }
        Text("音量加大（太小聲時用）", color = p.muted, fontSize = 14.sp, modifier = Modifier.padding(top = 14.dp, bottom = 6.dp))
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            listOf(0 to "關", 3 to "稍大", 6 to "更大", 9 to "最大").forEach { (db, n) ->
                Chip(n, gain == db, { gain = db; Prefs.setGainDb(ctx, db); conn.refreshSettings() })
            }
        }
        Text("其他", color = p.muted, fontSize = 14.sp, modifier = Modifier.padding(top = 14.dp, bottom = 6.dp))
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            Chip("低音加強", bass, { bass = !bass; Prefs.setBass(ctx, bass); conn.refreshSettings() })
            Chip("淡入淡出", fade, { fade = !fade; Prefs.setFade(ctx, fade); conn.refreshSettings() })
        }
        Text(
            "音量加大太多可能會有破音，覺得雜音就調小一點。",
            color = p.muted, fontSize = 13.sp, modifier = Modifier.padding(top = 12.dp),
        )
    }
}

// ---------------- A-B 重複 ----------------

@Composable
fun ABSheet(conn: PlayerConnection) {
    val p = LocalPal.current
    Text("A-B 重複", color = p.text, fontSize = 19.sp, fontWeight = FontWeight.Bold)
    Text("只反覆播這首歌的一段，適合學歌、練唱。", color = p.muted, fontSize = 14.sp, modifier = Modifier.padding(top = 4.dp, bottom = 12.dp))
    val a = conn.abA
    val b = conn.abB
    Text(
        when {
            a >= 0 && b > a -> "正在重複：${fmtTimeMs(a)} → ${fmtTimeMs(b)}"
            a >= 0 -> "起點 A：${fmtTimeMs(a)}　（還沒設終點 B）"
            else -> "還沒設定"
        },
        color = if (a >= 0) p.accent else p.muted, fontSize = 18.sp, fontWeight = FontWeight.Medium,
        modifier = Modifier.padding(bottom = 12.dp),
    )
    Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
        PillButton("設 A（從現在這裡）", enabled = true, primary = a < 0, modifier = Modifier.weight(1f)) { conn.markA() }
        PillButton("設 B（到現在這裡）", enabled = a >= 0, primary = a >= 0 && b < 0, modifier = Modifier.weight(1f)) { conn.markB() }
    }
    if (a >= 0) {
        PillButton("取消重複", enabled = true, primary = false, modifier = Modifier.padding(top = 10.dp).fillMaxWidth()) { conn.clearAB() }
    }
}

fun fmtTimeMs(ms: Long): String {
    val t = ms.coerceAtLeast(0)
    val m = t / 60000
    val s = (t / 1000) % 60
    val d = (t % 1000) / 100
    return "$m:" + s.toString().padStart(2, '0') + "." + d
}

// ---------------- 播放佇列（可調順序、移除） ----------------

@Composable
fun QueueEditSheet(conn: PlayerConnection, onDone: () -> Unit) {
    val p = LocalPal.current
    var rev by remember { mutableIntStateOf(0) }
    val q = remember(rev, conn.currentId, conn.isPlaying) { conn.upcoming() }
    Text("接下來", color = p.text, fontSize = 19.sp, fontWeight = FontWeight.Bold, modifier = Modifier.padding(bottom = 6.dp))
    if (q.isEmpty()) {
        Text("後面沒有歌了", color = p.muted, fontSize = 16.sp, modifier = Modifier.padding(vertical = 14.dp))
    } else {
        LazyColumn(Modifier.height(340.dp)) {
            itemsIndexed(q, key = { _, it -> it.first }) { n, (idx, label) ->
                Row(Modifier.fillMaxWidth().height(60.dp), verticalAlignment = Alignment.CenterVertically) {
                    Text(
                        label, color = p.text, fontSize = 16.sp, maxLines = 1, overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.weight(1f).clickable { conn.playIndex(idx); onDone() }.padding(horizontal = 6.dp),
                    )
                    IconTap(IcArrowUp, "往上", if (n > 0) p.text else p.muted.copy(alpha = 0.3f), { if (n > 0) { conn.moveQueue(idx, idx - 1); rev++ } }, 20.dp, 44.dp)
                    IconTap(IcArrowDown, "往下", if (n < q.size - 1) p.text else p.muted.copy(alpha = 0.3f), { if (n < q.size - 1) { conn.moveQueue(idx, idx + 1); rev++ } }, 20.dp, 44.dp)
                    IconTap(IcClose, "移除", p.muted, { conn.removeFromQueue(idx); rev++ }, 20.dp, 44.dp)
                }
            }
        }
    }
}
