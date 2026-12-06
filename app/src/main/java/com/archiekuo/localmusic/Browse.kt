package com.archiekuo.localmusic

import android.widget.Toast
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.calculateZoom
import androidx.compose.foundation.gestures.detectDragGesturesAfterLongPress
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.ui.input.pointer.pointerInput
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
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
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
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp

val BrowseTabs = listOf("歌曲", "專輯", "演出者", "資料夾", "最近播放")

/** 頂端可左右滑的分頁 */
@Composable
fun BrowseTabRow(active: Int, onTab: (Int) -> Unit) {
    val p = LocalPal.current
    Row(
        Modifier
            .fillMaxWidth()
            .horizontalScroll(rememberScrollState())
            .padding(horizontal = 6.dp),
    ) {
        BrowseTabs.forEachIndexed { i, name ->
            val on = i == active
            Column(
                Modifier
                    .height(44.dp)
                    .clickable { onTab(i) }
                    .padding(horizontal = 14.dp),
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.Center,
            ) {
                Text(
                    name,
                    color = if (on) p.accent else p.muted,
                    fontSize = 15.sp,
                    fontWeight = if (on) FontWeight.Bold else FontWeight.Normal,
                    maxLines = 1,
                )
                Box(
                    Modifier
                        .padding(top = 6.dp)
                        .width(if (on) 22.dp else 0.dp)
                        .height(2.5.dp)
                        .background(p.accent),
                )
            }
        }
    }
    Box(Modifier.fillMaxWidth().height(1.dp).background(p.border))
}

/** 點進去看的清單：專輯、演出者、類型、自己的清單、自動清單 */
data class Detail(val kind: String, val key: String, val title: String)

fun resolveDetail(vm: LibraryViewModel, d: Detail): List<Song> = when (d.kind) {
    "album" -> vm.albums.firstOrNull { it.first == d.key }?.second ?: emptyList()
    "artist" -> vm.artists.firstOrNull { it.first == d.key }?.second ?: emptyList()
    "genre" -> vm.genres.firstOrNull { it.first == d.key }?.second ?: emptyList()
    "list" -> vm.lists.firstOrNull { it.id == d.key }?.let { vm.listSongs(it) } ?: emptyList()
    "auto" -> when (d.key) {
        "fav" -> vm.favSongs()
        "top" -> vm.topSongs()
        "recent" -> vm.recentSongs()
        else -> vm.newestSongs()
    }

    else -> emptyList()
}

@Composable
private fun CountText(text: String) {
    val p = LocalPal.current
    Text(text, color = p.muted, fontSize = 13.sp, style = NumStyle, modifier = Modifier.padding(start = 20.dp, top = 12.dp, bottom = 6.dp))
}

private fun Modifier.pinchColumns(cols: Int, onCols: (Int) -> Unit): Modifier = pointerInput(cols) {
    awaitEachGesture {
        awaitFirstDown(requireUnconsumed = false, pass = PointerEventPass.Initial)
        var acc = 1f
        do {
            val ev = awaitPointerEvent(PointerEventPass.Initial)
            if (ev.changes.size >= 2) {
                acc *= ev.calculateZoom()
                if (acc > 1.25f && cols > 2) {
                    onCols(cols - 1)
                    return@awaitEachGesture
                }
                if (acc < 0.8f && cols < 4) {
                    onCols(cols + 1)
                    return@awaitEachGesture
                }
            }
        } while (ev.changes.any { it.pressed })
    }
}

/** 專輯：預設一排 3 張；右上角「大／中／小」或兩指張開、捏合可以改一排幾張 */
@Composable
fun AlbumGrid(vm: LibraryViewModel, onOpen: (Detail) -> Unit) {
    val p = LocalPal.current
    val w = LocalConfiguration.current.screenWidthDp
    val cols = vm.albumCols
    val pad = when (cols) { 2 -> 16; 3 -> 14; else -> 12 }
    val gap = when (cols) { 2 -> 14; 3 -> 10; else -> 8 }
    val size = ((w - pad * 2 - gap * (cols - 1)) / cols).dp
    val nameSize = if (cols == 2) 15.sp else 13.5.sp
    val subSize = if (cols == 2) 13.sp else 12.sp
    val radius = if (cols == 2) 16.dp else 12.dp
    val albumList = vm.albums
    Column(Modifier.fillMaxSize().pinchColumns(cols) { vm.applyAlbumCols(it) }) {
        Row(Modifier.fillMaxWidth().padding(start = 20.dp, end = 16.dp, top = 10.dp, bottom = 6.dp), verticalAlignment = Alignment.CenterVertically) {
            Text("${fmtCount(albumList.size)} 張專輯", color = p.muted, fontSize = 14.sp, style = NumStyle, modifier = Modifier.weight(1f))
            Row(Modifier.clip(RoundedCornerShape(17.dp)).border(1.dp, p.border, RoundedCornerShape(17.dp))) {
                listOf("大" to 2, "中" to 3, "小" to 4).forEach { (label, n) ->
                    Box(
                        Modifier
                            .height(34.dp)
                            .background(if (cols == n) p.accent else Color.Transparent)
                            .clickable { vm.applyAlbumCols(n) }
                            .padding(horizontal = 14.dp),
                        contentAlignment = Alignment.Center,
                    ) { Text(label, color = if (cols == n) p.onAccent else p.muted, fontSize = 14.sp, fontWeight = if (cols == n) FontWeight.Bold else FontWeight.Normal) }
                }
            }
        }
        if (albumList.isEmpty()) {
            Text("歌曲檔裡沒有專輯資料", color = p.muted, fontSize = 14.sp, modifier = Modifier.padding(32.dp))
        }
        LazyVerticalGrid(
            columns = GridCells.Fixed(cols),
            modifier = Modifier.fillMaxSize(),
            contentPadding = androidx.compose.foundation.layout.PaddingValues(horizontal = pad.dp, vertical = 6.dp),
            horizontalArrangement = Arrangement.spacedBy(gap.dp),
            verticalArrangement = Arrangement.spacedBy(14.dp),
        ) {
            items(albumList, key = { it.first }) { (name, songs) ->
                Column(Modifier.clickable { onOpen(Detail("album", name, name)) }) {
                    CoverArt(songs.first(), size, radius)
                    Text(name, color = p.text, fontSize = nameSize, fontWeight = FontWeight.Medium, maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.padding(top = 6.dp))
                    Text(
                        songs.firstOrNull { it.artist.isNotBlank() }?.artist ?: "未知歌手",
                        color = p.muted, fontSize = subSize, maxLines = 1, overflow = TextOverflow.Ellipsis,
                    )
                }
            }
        }
    }
}

@Composable
fun GroupList(vm: LibraryViewModel, kind: String, onOpen: (Detail) -> Unit) {
    val p = LocalPal.current
    val rows = if (kind == "artist") vm.artists else vm.genres
    Column(Modifier.fillMaxSize()) {
        CountText(if (kind == "artist") "${fmtCount(rows.size)} 位演出者" else "${fmtCount(rows.size)} 種類型")
        if (kind == "genre" && rows.size <= 1) {
            Text("大部分歌曲檔沒有類型標籤，可以到 管理 → 標籤檢查 看看", color = p.muted, fontSize = 12.sp, modifier = Modifier.padding(horizontal = 20.dp, vertical = 4.dp))
        }
        LazyColumn(Modifier.fillMaxSize()) {
            items(rows.size, key = { rows[it].first }) { i ->
                val (name, songs) = rows[i]
                Row(
                    Modifier
                        .fillMaxWidth()
                        .height(66.dp)
                        .clickable { onOpen(Detail(kind, name, name)) }
                        .padding(horizontal = 20.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(14.dp),
                ) {
                    CoverArt(songs.first(), 50.dp, if (kind == "artist") 25.dp else 12.dp)
                    Column(Modifier.weight(1f)) {
                        Text(name, color = p.text, fontSize = 15.sp, fontWeight = FontWeight.Medium, maxLines = 1, overflow = TextOverflow.Ellipsis)
                        val albums = songs.map { it.album }.filter { it.isNotBlank() }.distinct().size
                        if (kind == "artist" && albums > 0) Text("$albums 張專輯", color = p.muted, fontSize = 12.sp, modifier = Modifier.padding(top = 2.dp))
                    }
                    Text(fmtCount(songs.size), color = p.text, fontSize = 15.sp, style = NumStyle)
                    Text("首", color = p.muted, fontSize = 12.sp)
                }
            }
        }
    }
}

@Composable
fun RecentPane(vm: LibraryViewModel, conn: PlayerConnection) {
    val p = LocalPal.current
    val list = vm.recentSongs()
    Column(Modifier.fillMaxSize()) {
        CountText("${fmtCount(list.size)} 首")
        if (list.isEmpty()) {
            Text("播過的歌會出現在這裡", color = p.muted, fontSize = 14.sp, modifier = Modifier.padding(32.dp))
        }
        LazyColumn(Modifier.fillMaxSize()) {
            itemsIndexed(list, key = { _, s -> s.id }) { index, s ->
                SongRow(
                    song = s,
                    playing = conn.currentId == s.id,
                    selecting = false,
                    selected = false,
                    onClick = { conn.playList(list, index) },
                    onLongClick = { },
                    fav = vm.isFav(s.id),
                    onFav = { vm.toggleFav(s.id) },
                )
            }
        }
    }
}

@Composable
private fun Mosaic(songs: List<Song>, size: androidx.compose.ui.unit.Dp) {
    val p = LocalPal.current
    val h = size / 2
    Box(Modifier.size(size).clip(RoundedCornerShape(12.dp)).background(p.surface2)) {
        if (songs.isEmpty()) {
            Box(Modifier.size(size), contentAlignment = Alignment.Center) { Ico(IcNote, p.muted, size / 2.2f) }
        } else {
            val four = if (songs.size >= 4) songs.take(4) else List(4) { songs[it % songs.size] }
            Column {
                Row { CoverArt(four[0], h, 0.dp); CoverArt(four[1], h, 0.dp) }
                Row { CoverArt(four[2], h, 0.dp); CoverArt(four[3], h, 0.dp) }
            }
        }
    }
}

@Composable
private fun AutoTile(label: String, n: Int, tint: Color, icon: androidx.compose.ui.graphics.vector.ImageVector, modifier: Modifier, onClick: () -> Unit) {
    val p = LocalPal.current
    Column(
        modifier
            .height(68.dp)
            .clip(RoundedCornerShape(16.dp))
            .background(p.surface)
            .border(1.dp, p.border, RoundedCornerShape(16.dp))
            .clickable(onClick = onClick)
            .padding(horizontal = 12.dp, vertical = 10.dp),
        verticalArrangement = Arrangement.SpaceBetween,
    ) {
        Ico(icon, tint, 18.dp)
        Row(verticalAlignment = Alignment.Bottom) {
            Text(label, color = p.text, fontSize = 13.sp, fontWeight = FontWeight.Medium, maxLines = 1, modifier = Modifier.weight(1f))
            Text(fmtCount(n), color = p.muted, fontSize = 12.sp, style = NumStyle)
        }
    }
}

@Composable
fun PlaylistsPane(vm: LibraryViewModel, onOpen: (Detail) -> Unit) {
    val p = LocalPal.current
    val ctx = LocalContext.current
    var newName by remember { mutableStateOf("") }
    fun commit() {
        if (newName.isBlank()) return
        vm.createList(newName, emptyList())
        newName = ""
    }
    LazyColumn(Modifier.fillMaxSize()) {
        item(key = "auto") {
            Column(Modifier.padding(horizontal = 16.dp, vertical = 14.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                    AutoTile("我的最愛", vm.favSongs().size, Color(0xFFE5677D), IcHeartFill, Modifier.weight(1f)) { onOpen(Detail("auto", "fav", "我的最愛")) }
                    AutoTile("最常播放", vm.topSongs().size, p.amber, IcStar, Modifier.weight(1f)) { onOpen(Detail("auto", "top", "最常播放")) }
                }
                Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                    AutoTile("最近播放", vm.recent.size, p.accent, IcBars, Modifier.weight(1f)) { onOpen(Detail("auto", "recent", "最近播放")) }
                    AutoTile("最近新增", vm.newestSongs().size, Color(0xFF6FA8E6), IcPlus, Modifier.weight(1f)) { onOpen(Detail("auto", "new", "最近新增")) }
                }
            }
        }
        item(key = "mine") {
            Text("我的清單 · ${vm.lists.size} 個", color = p.muted, fontSize = 13.sp, modifier = Modifier.padding(start = 20.dp, top = 4.dp, bottom = 6.dp))
        }
        items(vm.lists.size, key = { vm.lists[it].id }) { i ->
            val l = vm.lists[i]
            val songs = vm.listSongs(l)
            Row(
                Modifier
                    .fillMaxWidth()
                    .height(72.dp)
                    .clickable { onOpen(Detail("list", l.id, l.name)) }
                    .padding(horizontal = 20.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(14.dp),
            ) {
                Mosaic(songs, 56.dp)
                Column(Modifier.weight(1f)) {
                    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        Text(l.name, color = p.text, fontSize = 15.sp, fontWeight = FontWeight.Medium, maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.weight(1f, fill = false))
                        if (l.folder != null) {
                            Box(Modifier.clip(RoundedCornerShape(9.dp)).border(1.dp, p.border, RoundedCornerShape(9.dp)).padding(horizontal = 7.dp, vertical = 1.dp)) {
                                Text("只限資料夾", color = p.muted, fontSize = 10.5.sp, maxLines = 1)
                            }
                        }
                    }
                    Text(
                        if (l.folder != null) folderName(l.folder) + " 資料夾內" else "跨資料夾 · 自己挑的",
                        color = p.muted, fontSize = 12.sp, maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.padding(top = 3.dp),
                    )
                }
                Text(fmtCount(songs.size), color = p.text, fontSize = 15.sp, style = NumStyle)
                Text("首", color = p.muted, fontSize = 12.sp)
            }
        }
        item(key = "new") {
            Row(
                Modifier.padding(horizontal = 16.dp, vertical = 8.dp).fillMaxWidth().height(52.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Box(Modifier.size(44.dp), contentAlignment = Alignment.Center) { Ico(IcPlus, p.muted, 18.dp) }
                BasicTextField(
                    value = newName,
                    onValueChange = { newName = it },
                    singleLine = true,
                    textStyle = TextStyle(color = p.text, fontSize = 15.sp),
                    cursorBrush = SolidColor(p.accent),
                    keyboardOptions = KeyboardOptions(imeAction = ImeAction.Done),
                    keyboardActions = KeyboardActions(onDone = {
                        commit()
                        Toast.makeText(ctx, "已建立清單，到 歌曲 長按選歌再加入", Toast.LENGTH_SHORT).show()
                    }),
                    modifier = Modifier
                        .weight(1f)
                        .height(40.dp)
                        .clip(RoundedCornerShape(8.dp))
                        .border(1.5.dp, p.border, RoundedCornerShape(8.dp))
                        .padding(horizontal = 10.dp),
                    decorationBox = { inner ->
                        Box(Modifier.fillMaxSize(), contentAlignment = Alignment.CenterStart) {
                            if (newName.isEmpty()) Text("新清單名稱，Enter 建立", color = p.muted, fontSize = 15.sp)
                            inner()
                        }
                    },
                )
            }
        }
    }
}


/** 點進專輯／演出者／清單等之後的歌曲列表 */
@Composable
fun DetailScreen(
    vm: LibraryViewModel,
    conn: PlayerConnection,
    d: Detail,
    onBack: () -> Unit,
) {
    val p = LocalPal.current
    val songs = resolveDetail(vm, d)
    val isList = d.kind == "list"
    val listId = if (isList) d.key else null
    var selecting by remember { mutableStateOf(false) }
    var selected by remember { mutableStateOf(setOf<Long>()) }
    var confirm by remember { mutableStateOf(false) }
    var renaming by remember { mutableStateOf(false) }
    var delList by remember { mutableStateOf(false) }
    val curName = if (isList) (vm.lists.firstOrNull { it.id == d.key }?.name ?: d.title) else d.title

    Column(Modifier.fillMaxSize()) {
        Row(
            Modifier.fillMaxWidth().padding(start = 8.dp, end = 12.dp, top = 6.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            IconTap(IcBack, "返回", p.text, onBack, 24.dp)
            if (renaming && isList) {
                var t by remember { mutableStateOf(curName) }
                BasicTextField(
                    value = t,
                    onValueChange = { t = it },
                    singleLine = true,
                    textStyle = TextStyle(color = p.text, fontSize = 18.sp),
                    cursorBrush = SolidColor(p.accent),
                    keyboardOptions = KeyboardOptions(imeAction = ImeAction.Done),
                    keyboardActions = KeyboardActions(onDone = {
                        vm.renameList(d.key, t)
                        renaming = false
                    }),
                    modifier = Modifier
                        .weight(1f)
                        .height(40.dp)
                        .clip(RoundedCornerShape(8.dp))
                        .border(1.5.dp, p.accent, RoundedCornerShape(8.dp))
                        .padding(horizontal = 10.dp, vertical = 8.dp),
                )
            } else {
                Column(Modifier.weight(1f).clickable(enabled = isList) { renaming = true }) {
                    Text(curName, style = SerifBold, color = p.text, fontSize = 20.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
                    Text(
                        "${fmtCount(songs.size)} 首" + if (isList) " · 長按歌曲上下拖動可排序" else "",
                        color = p.muted, fontSize = 12.sp, style = NumStyle,
                    )
                }
            }
            if (isList && songs.isNotEmpty()) {
                Box(
                    Modifier.height(36.dp).clip(RoundedCornerShape(18.dp)).border(1.dp, if (selecting) p.accent else p.border, RoundedCornerShape(18.dp))
                        .clickable {
                            selecting = !selecting
                            selected = emptySet()
                        }.padding(horizontal = 12.dp),
                    contentAlignment = Alignment.Center,
                ) { Text(if (selecting) "完成" else "選取", color = if (selecting) p.accent else p.text, fontSize = 13.sp) }
            }
            if (isList) {
                IconTap(IcTrash, "刪除清單", p.red, { delList = true }, 20.dp)
            }
        }
        if (delList) {
            ConfirmBar(
                message = "刪除清單「$curName」？歌曲檔不會被刪掉",
                okText = "確定刪除",
                onCancel = { delList = false },
                onOk = {
                    vm.deleteLists(setOf(d.key))
                    delList = false
                    onBack()
                },
            )
        }
        Row(
            Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 10.dp),
            horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            PillButton("播放全部", songs.isNotEmpty(), true, Modifier.weight(1f)) { conn.playList(songs, 0) }
            PillButton("隨機播放", songs.isNotEmpty(), false, Modifier.weight(1f)) {
                val sh = songs.shuffled()
                conn.playList(sh, 0)
            }
        }
        Box(Modifier.weight(1f).fillMaxWidth()) {
            if (songs.isEmpty()) {
                Text(
                    if (isList) "清單是空的，到 音樂 把歌拖進來" else "沒有歌",
                    color = p.muted, fontSize = 14.sp, textAlign = TextAlign.Center,
                    modifier = Modifier.align(Alignment.Center).padding(32.dp),
                )
            } else {
                val lstate = rememberLazyListState()
                var dragIdx by remember { mutableStateOf(-1) }
                val dragMod = if (isList && !selecting) {
                    Modifier.pointerInput(d.key) {
                        detectDragGesturesAfterLongPress(
                            onDragStart = { off ->
                                dragIdx = lstate.layoutInfo.visibleItemsInfo
                                    .firstOrNull { off.y >= it.offset && off.y <= it.offset + it.size }?.index ?: -1
                            },
                            onDrag = { change, _ ->
                                change.consume()
                                val y = change.position.y
                                val target = lstate.layoutInfo.visibleItemsInfo
                                    .firstOrNull { y >= it.offset && y <= it.offset + it.size }?.index
                                if (dragIdx >= 0 && target != null && target != dragIdx) {
                                    vm.moveInList(d.key, dragIdx, target)
                                    dragIdx = target
                                }
                            },
                            onDragEnd = { dragIdx = -1 },
                            onDragCancel = { dragIdx = -1 },
                        )
                    }
                } else Modifier
                LazyColumn(Modifier.fillMaxSize().then(dragMod), state = lstate) {
                    itemsIndexed(songs, key = { _, s -> s.id }) { index, s ->
                        SongRow(
                            song = s,
                            playing = conn.currentId == s.id,
                            selecting = selecting,
                            selected = s.id in selected || index == dragIdx,
                            onClick = {
                                if (selecting) selected = if (s.id in selected) selected - s.id else selected + s.id
                                else conn.playList(songs, index)
                            },
                            onLongClick = { },
                            fav = vm.isFav(s.id),
                            onFav = { vm.toggleFav(s.id) },
                        )
                    }
                }
            }
        }
        if (selecting && listId != null) {
            Column(Modifier.fillMaxWidth().background(p.navBg)) {
                if (confirm) {
                    ConfirmBar(
                        message = "從清單移出 ${selected.size} 首？歌曲檔不會被刪掉",
                        okText = "確定移出",
                        onCancel = { confirm = false },
                        onOk = {
                            vm.removeFromList(listId, selected)
                            confirm = false
                            selecting = false
                            selected = emptySet()
                        },
                    )
                }
                Row(Modifier.fillMaxWidth().padding(16.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    PillButton("取消", true, false, Modifier.weight(1f)) {
                        selecting = false
                        selected = emptySet()
                    }
                    PillButton("從清單移出 ${selected.size} 首", selected.isNotEmpty(), true, Modifier.weight(2f)) { confirm = true }
                }
            }
        }
    }
}

/** 選好歌之後：加進現有清單，或建新清單（名稱有建議，也可以直接改） */
@Composable
fun ListAddPanel(vm: LibraryViewModel, picked: List<Song>, onDone: () -> Unit) {
    val p = LocalPal.current
    val ctx = LocalContext.current
    var target by remember { mutableStateOf<String?>(null) } // null=還沒選, "new"=新清單, 其他=清單 id
    val suggestions = remember(picked.map { it.id }, vm.lists.size, vm.cats) { vm.suggestNames(picked) }
    var name by remember(suggestions) { mutableStateOf(suggestions.firstOrNull() ?: "我的清單") }
    val ids = picked.map { it.id }
    val targetName = vm.lists.firstOrNull { it.id == target }?.name

    Column(Modifier.fillMaxWidth().padding(start = 16.dp, end = 16.dp, top = 8.dp, bottom = 10.dp)) {
        Row(
            Modifier.horizontalScroll(rememberScrollState()),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            Text("加入清單", color = p.muted, fontSize = 13.sp)
            vm.lists.filter { it.folder == null }.forEach { l -> Chip(l.name, target == l.id, { target = l.id }) }
            Chip("新清單", target == "new", { target = "new" }, icon = IcPlus)
        }
        if (target == "new") {
            Row(
                Modifier
                    .padding(top = 10.dp)
                    .fillMaxWidth()
                    .height(46.dp)
                    .clip(RoundedCornerShape(12.dp))
                    .background(p.selected)
                    .border(1.5.dp, p.accent, RoundedCornerShape(12.dp))
                    .padding(horizontal = 14.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                Text("清單名稱", color = p.muted, fontSize = 13.sp)
                BasicTextField(
                    value = name,
                    onValueChange = { name = it },
                    singleLine = true,
                    textStyle = TextStyle(color = p.text, fontSize = 15.sp),
                    cursorBrush = SolidColor(p.accent),
                    keyboardOptions = KeyboardOptions(imeAction = ImeAction.Done),
                    keyboardActions = KeyboardActions(onDone = {
                        if (name.isNotBlank()) {
                            vm.createList(name, ids)
                            Toast.makeText(ctx, "已建立「${name.trim()}」，加入 ${ids.size} 首", Toast.LENGTH_SHORT).show()
                            onDone()
                        }
                    }),
                    modifier = Modifier.weight(1f),
                )
            }
            Row(
                Modifier.padding(top = 8.dp).horizontalScroll(rememberScrollState()),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                Text("建議名稱", color = p.muted, fontSize = 13.sp)
                suggestions.forEach { sname -> Chip(sname, name == sname, { name = sname }) }
            }
        }
        val label = when {
            target == "new" -> "建立清單並加入 ${ids.size} 首"
            targetName != null -> "加入「$targetName」"
            else -> "先選一個清單"
        }
        PillButton(
            label,
            enabled = ids.isNotEmpty() && (target == "new" && name.isNotBlank() || targetName != null),
            primary = true,
            modifier = Modifier.padding(top = 10.dp).fillMaxWidth(),
        ) {
            if (target == "new") {
                vm.createList(name, ids)
                Toast.makeText(ctx, "已建立「${name.trim()}」，加入 ${ids.size} 首", Toast.LENGTH_SHORT).show()
            } else {
                val t = target
                if (t != null) {
                    vm.addToList(t, ids)
                    Toast.makeText(ctx, "已加入「$targetName」${ids.size} 首", Toast.LENGTH_SHORT).show()
                }
            }
            onDone()
        }
    }
}
