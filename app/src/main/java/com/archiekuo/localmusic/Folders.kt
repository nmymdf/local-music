package com.archiekuo.localmusic

import android.widget.Toast
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.rememberScrollState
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
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp

fun folderName(folder: String): String =
    folder.trim('/').substringAfterLast('/').ifBlank { "（沒有資料夾）" }

/** 音樂 → 資料夾：列出手機裡有歌的資料夾；可以「選取」整個資料夾來加入清單或刪除 */
@Composable
fun FolderList(vm: LibraryViewModel, onDelete: (List<Song>) -> Unit, onOpen: (String) -> Unit) {
    val p = LocalPal.current
    val folders = remember(vm.songs) {
        vm.songs.groupBy { it.folder }.entries.sortedBy { it.key.lowercase() }.map { it.key to it.value }
    }
    var selecting by remember { mutableStateOf(false) }
    var selected by remember { mutableStateOf(setOf<String>()) }
    var confirmDelete by remember { mutableStateOf(false) }
    var listPanel by remember { mutableStateOf(false) }
    val chosenSongs = folders.filter { it.first in selected }.flatMap { it.second }
    fun exit() {
        selecting = false
        selected = emptySet()
        confirmDelete = false
        listPanel = false
    }
    BackHandler(enabled = selecting) { exit() }
    Column(Modifier.fillMaxSize()) {
        Row(
            Modifier.fillMaxWidth().padding(start = 20.dp, end = 12.dp, top = 8.dp, bottom = 4.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Text(
                if (selecting) "已選 ${fmtCount(selected.size)} 個資料夾 · ${fmtCount(chosenSongs.size)} 首"
                else "${fmtCount(folders.size)} 個資料夾 · 點進去可以挑幾首來播",
                color = if (selecting) p.accent else p.muted, fontSize = 14.sp, style = NumStyle,
                modifier = Modifier.weight(1f),
            )
            if (selecting) {
                Box(
                    Modifier.height(40.dp).clip(RoundedCornerShape(20.dp)).border(1.dp, p.border, RoundedCornerShape(20.dp))
                        .clickable {
                            val all = folders.map { it.first }.toSet()
                            selected = if (selected.containsAll(all)) emptySet() else all
                        }.padding(horizontal = 14.dp),
                    contentAlignment = Alignment.Center,
                ) { Text("全選", color = p.text, fontSize = 14.sp) }
                Box(Modifier.width(8.dp))
                Box(
                    Modifier.height(40.dp).clip(RoundedCornerShape(20.dp)).clickable { exit() }.padding(horizontal = 12.dp),
                    contentAlignment = Alignment.Center,
                ) { Text("取消", color = p.muted, fontSize = 14.sp) }
            } else if (folders.isNotEmpty()) {
                Box(
                    Modifier.height(40.dp).clip(RoundedCornerShape(20.dp)).border(1.dp, p.border, RoundedCornerShape(20.dp))
                        .clickable { selecting = true }.padding(horizontal = 16.dp),
                    contentAlignment = Alignment.Center,
                ) { Text("選取", color = p.text, fontSize = 14.sp) }
            }
        }
        LazyColumn(Modifier.weight(1f).fillMaxWidth()) {
            items(folders, key = { it.first }) { (path, songs) ->
                Row(
                    Modifier
                        .fillMaxWidth()
                        .height(72.dp)
                        .background(if (path in selected) p.selected else Color.Transparent)
                        .clickable {
                            if (selecting) selected = if (path in selected) selected - path else selected + path
                            else onOpen(path)
                        }
                        .padding(horizontal = 20.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(14.dp),
                ) {
                    if (selecting) CheckCircle(path in selected)
                    Box(
                        Modifier.size(50.dp).clip(RoundedCornerShape(12.dp)).background(p.surface2),
                        contentAlignment = Alignment.Center,
                    ) { Ico(IcFolder, p.amber, 26.dp) }
                    Column(Modifier.weight(1f)) {
                        Text(folderName(path), color = p.text, fontSize = 16.sp, fontWeight = FontWeight.Medium, maxLines = 1, overflow = TextOverflow.Ellipsis)
                        Text(path.ifBlank { "（沒有資料夾）" }, color = p.muted, fontSize = 13.sp, maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.padding(top = 2.dp))
                    }
                    Text(fmtCount(songs.size), color = p.text, fontSize = 16.sp, style = NumStyle)
                    Text("首", color = p.muted, fontSize = 13.sp)
                }
            }
        }
        if (selecting) {
            Column(Modifier.fillMaxWidth().background(p.navBg)) {
                if (confirmDelete) {
                    ConfirmBar(
                        message = "刪除 ${fmtCount(selected.size)} 個資料夾裡的 ${fmtCount(chosenSongs.size)} 首歌？會從手機刪掉檔案，無法復原",
                        okText = "確定刪除",
                        onCancel = { confirmDelete = false },
                        onOk = {
                            val toDelete = chosenSongs
                            exit()
                            onDelete(toDelete)
                        },
                    )
                }
                if (listPanel) ListAddPanel(vm, chosenSongs) { exit() }
                Row(Modifier.fillMaxWidth().padding(16.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    PillButton(if (listPanel) "收起" else "加入清單", selected.isNotEmpty(), true, Modifier.weight(1f)) {
                        listPanel = !listPanel
                        confirmDelete = false
                    }
                    PillButton("刪除", selected.isNotEmpty(), false, Modifier.weight(1f)) {
                        confirmDelete = true
                        listPanel = false
                    }
                }
            }
        }
    }
}

/** 資料夾裡面：長按選幾首來播，挑過的歌自動記進這個資料夾的「我挑的」 */
@Composable
fun FolderOpenScreen(vm: LibraryViewModel, conn: PlayerConnection, folder: String, onDelete: (List<Song>) -> Unit, onBack: () -> Unit) {
    val p = LocalPal.current
    val ctx = LocalContext.current
    var selecting by remember { mutableStateOf(false) }
    var selected by remember { mutableStateOf(setOf<Long>()) }
    var showPicks by remember { mutableStateOf(false) }
    var listPanel by remember { mutableStateOf(false) }
    var confirmHide by remember { mutableStateOf(false) }
    var confirmDelete by remember { mutableStateOf(false) }
    val all = vm.songs.filter { it.folder == folder }
    val picks = vm.picksOf(folder)
    val pickSongs = if (picks == null) emptyList() else vm.listSongs(picks)
    val list = if (showPicks) pickSongs else all

    BackHandler {
        if (selecting) {
            selecting = false
            selected = emptySet()
            listPanel = false
        } else onBack()
    }

    Column(Modifier.fillMaxSize().background(p.bg).pointerInput(Unit) { detectTapGestures { } }) {
        Row(
            Modifier.fillMaxWidth().padding(start = 8.dp, end = 12.dp, top = 6.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            IconTap(IcBack, "返回", p.text, onBack, 26.dp, 48.dp)
            Column(Modifier.weight(1f)) {
                Text(folderName(folder), style = SerifBold, color = p.text, fontSize = 21.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
                Text(folder.ifBlank { "（沒有資料夾）" } + " · ${fmtCount(all.size)} 首", color = p.muted, fontSize = 13.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
            }
            if (selecting) {
                Text("已選 ${selected.size} 首", color = p.accent, fontSize = 14.sp, style = NumStyle)
                Box(Modifier.width(8.dp))
                Box(
                    Modifier.height(36.dp).clip(RoundedCornerShape(18.dp)).border(1.dp, p.border, RoundedCornerShape(18.dp))
                        .clickable {
                            val ids = list.map { it.id }.toSet()
                            selected = if (selected.containsAll(ids)) emptySet() else ids
                        }.padding(horizontal = 12.dp),
                    contentAlignment = Alignment.Center,
                ) { Text("全選", color = p.text, fontSize = 13.sp) }
            } else {
                Box(
                    Modifier.height(36.dp).clip(RoundedCornerShape(18.dp)).border(1.dp, p.border, RoundedCornerShape(18.dp))
                        .clickable { selecting = true; selected = list.map { it.id }.toSet() }.padding(horizontal = 12.dp),
                    contentAlignment = Alignment.Center,
                ) { Text("全選", color = p.text, fontSize = 13.sp) }
                Box(Modifier.width(8.dp))
                Box(
                    Modifier.height(36.dp).clip(RoundedCornerShape(18.dp)).border(1.dp, p.border, RoundedCornerShape(18.dp))
                        .clickable { confirmHide = true }.padding(horizontal = 12.dp),
                    contentAlignment = Alignment.Center,
                ) { Text("不是歌", color = p.sub, fontSize = 13.sp) }
            }
        }
        if (confirmHide) {
            ConfirmBar(
                message = "把整個資料夾標成「不是歌」？之後可在 設定 → 已隱藏 恢復",
                okText = "確定",
                onCancel = { confirmHide = false },
                onOk = {
                    vm.hideFolders(setOf(folder))
                    confirmHide = false
                    onBack()
                },
            )
        }
        Row(
            Modifier
                .padding(horizontal = 16.dp, vertical = 8.dp)
                .fillMaxWidth()
                .height(58.dp)
                .clip(RoundedCornerShape(14.dp))
                .background(if (showPicks) p.selected else p.surface)
                .border(1.dp, if (showPicks) p.accent.copy(alpha = 0.5f) else p.border, RoundedCornerShape(14.dp))
                .clickable {
                    showPicks = !showPicks
                    selecting = false
                    selected = emptySet()
                }
                .padding(horizontal = 14.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            Ico(IcStar, p.amber, 22.dp)
            Column(Modifier.weight(1f)) {
                Text("我挑的", color = p.text, fontSize = 15.sp, fontWeight = FontWeight.Medium)
                Text("只限這個資料夾 · 挑過的歌自動記在這裡", color = p.muted, fontSize = 12.5.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
            }
            Text("${fmtCount(pickSongs.size)} 首", color = p.sub, fontSize = 14.sp, style = NumStyle)
        }
        Text(
            if (showPicks) "我挑的" else "長按選歌，再按「播放所選」",
            color = p.muted, fontSize = 14.sp, modifier = Modifier.padding(start = 20.dp, top = 4.dp, bottom = 4.dp),
        )
        LazyColumn(Modifier.weight(1f).fillMaxWidth()) {
            itemsIndexed(list, key = { _, s -> s.id }) { index, s ->
                SongRow(
                    song = s,
                    playing = conn.currentId == s.id,
                    selecting = selecting,
                    selected = s.id in selected,
                    onClick = {
                        if (selecting) selected = if (s.id in selected) selected - s.id else selected + s.id
                        else conn.playList(list, index)
                    },
                    onLongClick = {
                        selecting = true
                        selected = selected + s.id
                    },
                    fav = vm.isFav(s.id),
                    onFav = { vm.toggleFav(s.id) },
                )
            }
        }
        if (selecting) {
            val chosen = list.filter { it.id in selected }
            Column(Modifier.fillMaxWidth().background(p.navBg)) {
                if (confirmDelete) {
                    ConfirmBar(
                        message = "刪除 ${selected.size} 首？會從手機刪掉檔案，無法復原",
                        okText = "確定刪除",
                        onCancel = { confirmDelete = false },
                        onOk = {
                            confirmDelete = false
                            selecting = false
                            selected = emptySet()
                            onDelete(chosen)
                        },
                    )
                }
                if (listPanel) ListAddPanel(vm, chosen) {
                    listPanel = false
                    selecting = false
                    selected = emptySet()
                }
                Row(Modifier.fillMaxWidth().padding(start = 16.dp, end = 16.dp, top = 12.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    PillButton("取消", true, false, Modifier.weight(1f)) {
                        selecting = false
                        selected = emptySet()
                        listPanel = false
                        confirmDelete = false
                    }
                    PillButton("刪除", chosen.isNotEmpty(), false, Modifier.weight(1f)) {
                        confirmDelete = true
                        listPanel = false
                    }
                }
                Row(Modifier.fillMaxWidth().padding(16.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    PillButton("播放所選", chosen.isNotEmpty(), true, Modifier.weight(1.2f)) {
                        vm.addToPicks(folder, chosen.map { it.id })
                        conn.playList(chosen, 0)
                        Toast.makeText(ctx, "播放 ${chosen.size} 首，已記在「我挑的」", Toast.LENGTH_SHORT).show()
                        selecting = false
                        selected = emptySet()
                    }
                    if (!showPicks) {
                        PillButton("加入「我挑的」", chosen.isNotEmpty(), false, Modifier.weight(1.5f)) {
                            vm.addToPicks(folder, chosen.map { it.id })
                            Toast.makeText(ctx, "已加入「我挑的」${chosen.size} 首", Toast.LENGTH_SHORT).show()
                            selecting = false
                            selected = emptySet()
                        }
                    }
                    PillButton(if (listPanel) "收起" else "加入清單", chosen.isNotEmpty(), false, Modifier.weight(1f)) { listPanel = !listPanel }
                }
            }
        }
    }
}

/** 管理 → 已隱藏：被隱藏的資料夾和標成「不是歌」的檔案 */
@Composable
fun HiddenScreen(vm: LibraryViewModel, onClose: () -> Unit) {
    val p = LocalPal.current
    BackHandler { onClose() }
    var sel by remember { mutableStateOf(setOf<String>()) }

    val folders = vm.hiddenFolders.toList().sortedBy { it.lowercase() }
    val songs = vm.allSongs.filter { it.id in vm.hiddenSongs }

    Column(
        Modifier
            .fillMaxSize()
            .background(p.bg)
            .pointerInput(Unit) { detectTapGestures { } },
    ) {
        Row(
            Modifier.fillMaxWidth().padding(horizontal = 8.dp, vertical = 4.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            IconTap(IcBack, "返回", p.text, onClose, 24.dp)
            Text("已隱藏", style = SerifBold, color = p.text, fontSize = 20.sp, modifier = Modifier.weight(1f))
        }
        Text(
            "隱藏的資料夾和歌不會出現在曲庫、分類，也不會被分析。檔案沒有刪，隨時可以取消隱藏。",
            color = p.muted,
            fontSize = 12.sp,
            lineHeight = 17.sp,
            modifier = Modifier.padding(start = 20.dp, end = 20.dp, bottom = 8.dp),
        )
        LazyColumn(Modifier.weight(1f).fillMaxWidth()) {
            item(key = "h1") {
                Text("資料夾", color = p.muted, fontSize = 13.sp, modifier = Modifier.padding(start = 20.dp, top = 8.dp, bottom = 6.dp))
            }
            if (folders.isEmpty()) {
                item(key = "e1") { Text("沒有隱藏的資料夾", color = p.muted, fontSize = 13.sp, modifier = Modifier.padding(start = 20.dp, bottom = 8.dp)) }
            }
            items(folders, key = { "f:$it" }) { f ->
                val k = "f:$f"
                val n = vm.allSongs.count { inFolder(it.folder, f) }
                HiddenRow(k in sel, folderName(f), f.ifBlank { "（沒有資料夾）" }, n, true) { sel = if (k in sel) sel - k else sel + k }
            }
            item(key = "h2") {
                Text("單獨標成「不是歌」的檔案", color = p.muted, fontSize = 13.sp, modifier = Modifier.padding(start = 20.dp, top = 14.dp, bottom = 6.dp))
            }
            if (songs.isEmpty()) {
                item(key = "e2") { Text("沒有", color = p.muted, fontSize = 13.sp, modifier = Modifier.padding(start = 20.dp, bottom = 8.dp)) }
            }
            items(songs, key = { "s:${it.id}" }) { s ->
                val k = "s:${s.id}"
                HiddenRow(k in sel, s.title, "${fmtTime(s.durationMs)} · ${s.artistLabel}", 0, false) { sel = if (k in sel) sel - k else sel + k }
            }
        }
        Box(Modifier.fillMaxWidth().background(p.navBg).padding(horizontal = 16.dp, vertical = 10.dp)) {
            PillButton(
                "取消隱藏 ${sel.size} 項",
                enabled = sel.isNotEmpty(),
                primary = true,
                modifier = Modifier.fillMaxWidth(),
            ) {
                vm.unhideFolders(sel.filter { it.startsWith("f:") }.map { it.removePrefix("f:") }.toSet())
                vm.unhideSongs(sel.filter { it.startsWith("s:") }.mapNotNull { it.removePrefix("s:").toLongOrNull() }.toSet())
                sel = emptySet()
            }
        }
    }
}

@Composable
private fun HiddenRow(on: Boolean, title: String, sub: String, n: Int, folder: Boolean, onToggle: () -> Unit) {
    val p = LocalPal.current
    Row(
        Modifier
            .fillMaxWidth()
            .height(64.dp)
            .background(if (on) p.selected else Color.Transparent)
            .clickable(onClick = onToggle)
            .padding(horizontal = 20.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        CheckCircle(on)
        Box(
            Modifier.size(44.dp).clip(RoundedCornerShape(11.dp)).background(p.surface2),
            contentAlignment = Alignment.Center,
        ) { Ico(if (folder) IcFolder else IcNote, if (folder) p.amber else p.muted, 22.dp) }
        Column(Modifier.weight(1f)) {
            Text(title, color = p.text, fontSize = 15.sp, fontWeight = FontWeight.Medium, maxLines = 1, overflow = TextOverflow.Ellipsis)
            Text(sub, color = p.muted, fontSize = 12.sp, maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.padding(top = 2.dp))
        }
        if (folder) Text(fmtCount(n), color = p.text, fontSize = 15.sp, style = NumStyle, textAlign = TextAlign.End, modifier = Modifier.width(44.dp))
    }
}
