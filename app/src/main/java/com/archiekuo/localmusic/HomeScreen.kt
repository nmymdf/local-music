package com.archiekuo.localmusic

import android.widget.Toast
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.gestures.scrollBy
import androidx.compose.foundation.gestures.detectDragGesturesAfterLongPress
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.width
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.snapshots.SnapshotStateMap
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.boundsInRoot
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.layout.positionInRoot
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.zIndex
import kotlinx.coroutines.delay
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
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
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp

@Composable
fun PillButton(
    text: String,
    enabled: Boolean,
    primary: Boolean,
    modifier: Modifier = Modifier,
    onClick: () -> Unit,
) {
    val p = LocalPal.current
    val bg = if (primary) (if (enabled) p.accent else p.accent.copy(alpha = 0.3f)) else Color.Transparent
    val fg = if (primary) p.onAccent else if (enabled) p.text else p.muted
    Box(
        modifier
            .height(48.dp)
            .clip(RoundedCornerShape(24.dp))
            .background(bg)
            .border(1.dp, if (primary) bg else p.border, RoundedCornerShape(24.dp))
            .clickable(enabled = enabled, onClick = onClick),
        contentAlignment = Alignment.Center,
    ) {
        Text(text, color = fg, fontSize = 15.sp, fontWeight = if (primary) FontWeight.Bold else FontWeight.Normal, maxLines = 1)
    }
}

@Composable
private fun SearchField(query: String, onChange: (String) -> Unit) {
    val p = LocalPal.current
    Row(
        Modifier
            .padding(horizontal = 16.dp)
            .fillMaxWidth()
            .height(44.dp)
            .clip(RoundedCornerShape(22.dp))
            .background(p.surface)
            .border(1.dp, p.border, RoundedCornerShape(22.dp))
            .padding(horizontal = 16.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        Ico(IcSearch, p.muted, 20.dp)
        Box(Modifier.weight(1f)) {
            if (query.isEmpty()) Text("搜尋歌名、歌手", color = p.muted, fontSize = 15.sp)
            BasicTextField(
                value = query,
                onValueChange = onChange,
                singleLine = true,
                textStyle = TextStyle(color = p.text, fontSize = 15.sp),
                cursorBrush = SolidColor(p.accent),
                keyboardOptions = KeyboardOptions(imeAction = ImeAction.Search),
                modifier = Modifier.fillMaxWidth(),
            )
        }
    }
}

@Composable
fun HomeScreen(
    vm: LibraryViewModel,
    conn: PlayerConnection,
    sub: Int,
    onSub: (Int) -> Unit,
    selecting: Boolean,
    onSelecting: (Boolean) -> Unit,
    onDelete: (List<Song>) -> Unit,
) {
    val p = LocalPal.current
    val ctx = LocalContext.current
    var query by remember { mutableStateOf("") }
    var searching by remember { mutableStateOf(false) }
    var selected by remember { mutableStateOf(setOf<Long>()) }
    var confirmDelete by remember { mutableStateOf(false) }
    var detail by remember { mutableStateOf<Detail?>(null) }
    var openFolder by remember { mutableStateOf<String?>(null) }
    var newListInput by remember { mutableStateOf(false) }
    var newListName by remember { mutableStateOf("") }

    // 拖曳加入清單
    val chipRects: SnapshotStateMap<String, Rect> = remember { mutableStateMapOf() }
    var dragSong by remember { mutableStateOf<Song?>(null) }
    var dragPos by remember { mutableStateOf(Offset.Zero) }
    var listOrigin by remember { mutableStateOf(Offset.Zero) }
    var listHeight by remember { mutableStateOf(0) }
    var homeOrigin by remember { mutableStateOf(Offset.Zero) }
    val lstate = rememberLazyListState()

    LaunchedEffect(selecting) {
        if (!selecting) {
            selected = emptySet()
            confirmDelete = false
        }
    }

    BackHandler(enabled = detail != null && openFolder == null) { detail = null }

    val base = vm.songs
    val list = remember(base, query) {
        if (query.isBlank()) base
        else base.filter { it.title.contains(query, ignoreCase = true) || it.artist.contains(query, ignoreCase = true) }
    }
    val myLists = vm.lists.filter { it.folder == null }
    val hoverKey = if (dragSong != null) chipRects.entries.firstOrNull { it.value.contains(dragPos) }?.key else null

    LaunchedEffect(dragSong != null) {
        while (dragSong != null) {
            val y = dragPos.y - listOrigin.y
            if (y < 90f) lstate.scrollBy(-20f) else if (y > listHeight - 90f) lstate.scrollBy(20f)
            delay(16)
        }
    }

    val f = openFolder
    if (f != null) {
        FolderOpenScreen(vm, conn, f) { openFolder = null }
        return
    }
    val d = detail
    if (d != null && !selecting) {
        DetailScreen(vm, conn, d) { detail = null }
        return
    }

    Box(Modifier.fillMaxSize().onGloballyPositioned { homeOrigin = it.positionInRoot() }) {
    Column(Modifier.fillMaxSize()) {
        if (selecting) {
            Row(
                Modifier.fillMaxWidth().padding(start = 8.dp, end = 8.dp, top = 8.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Box(
                    Modifier.height(48.dp).clip(RoundedCornerShape(24.dp)).clickable { onSelecting(false) }.padding(horizontal = 12.dp),
                    contentAlignment = Alignment.Center,
                ) { Text("取消", color = p.muted, fontSize = 16.sp) }
                Text(
                    "已選 ${selected.size} 首",
                    style = SerifBold,
                    color = p.text,
                    fontSize = 19.sp,
                    textAlign = TextAlign.Center,
                    modifier = Modifier.weight(1f),
                )
                Box(
                    Modifier.height(48.dp).clip(RoundedCornerShape(24.dp)).clickable {
                        val all = list.map { it.id }.toSet()
                        selected = if (selected.containsAll(all)) emptySet() else all
                    }.padding(horizontal = 12.dp),
                    contentAlignment = Alignment.Center,
                ) { Text("全選", color = p.accent, fontSize = 16.sp) }
            }
        } else {
            Row(
                Modifier.fillMaxWidth().padding(start = 20.dp, end = 8.dp, top = 12.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Text("手機音樂", style = SerifBold, color = p.text, fontSize = 26.sp, modifier = Modifier.weight(1f))
                if (sub == 0) {
                    IconTap(IcSearch, "搜尋", if (searching) p.accent else p.text, {
                        searching = !searching
                        if (!searching) query = ""
                    }, 24.dp, 48.dp)
                }
            }
            if (sub == 0 && searching) {
                Box(Modifier.padding(bottom = 6.dp)) { SearchField(query) { query = it } }
            }
            BrowseTabRow(sub) { i ->
                detail = null
                onSub(i)
            }
            if (sub == 0) {
                // 我的清單：點一下打開；把歌拖到這裡就加進去
                Row(
                    Modifier
                        .horizontalScroll(rememberScrollState())
                        .padding(horizontal = 16.dp, vertical = 10.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    DropChip("我的最愛", hoverKey == "fav", IcHeartFill, Modifier.onGloballyPositioned { chipRects["fav"] = it.boundsInRoot() }) {
                        detail = Detail("auto", "fav", "我的最愛")
                    }
                    myLists.forEach { l ->
                        DropChip(l.name, hoverKey == l.id, null, Modifier.onGloballyPositioned { chipRects[l.id] = it.boundsInRoot() }) {
                            detail = Detail("list", l.id, l.name)
                        }
                    }
                    if (newListInput) {
                        Box(
                            Modifier
                                .height(44.dp)
                                .width(150.dp)
                                .clip(RoundedCornerShape(22.dp))
                                .background(p.selected)
                                .border(1.5.dp, p.accent, RoundedCornerShape(22.dp))
                                .padding(horizontal = 16.dp),
                            contentAlignment = Alignment.CenterStart,
                        ) {
                            if (newListName.isEmpty()) Text("清單名稱", color = p.muted, fontSize = 15.sp)
                            BasicTextField(
                                value = newListName,
                                onValueChange = { newListName = it },
                                singleLine = true,
                                textStyle = TextStyle(color = p.text, fontSize = 15.sp),
                                cursorBrush = SolidColor(p.accent),
                                keyboardOptions = KeyboardOptions(imeAction = ImeAction.Done),
                                keyboardActions = androidx.compose.foundation.text.KeyboardActions(onDone = {
                                    if (newListName.isNotBlank()) vm.createList(newListName, emptyList())
                                    newListName = ""
                                    newListInput = false
                                }),
                                modifier = Modifier.fillMaxWidth(),
                            )
                        }
                    } else {
                        Box(
                            Modifier
                                .height(44.dp)
                                .clip(RoundedCornerShape(22.dp))
                                .border(1.5.dp, p.border, RoundedCornerShape(22.dp))
                                .clickable { newListInput = true }
                                .padding(horizontal = 18.dp),
                            contentAlignment = Alignment.Center,
                        ) { Ico(IcPlus, p.muted, 18.dp) }
                    }
                }
            }
        }

        if (selecting || sub == 0) {
            Row(
                Modifier.fillMaxWidth().padding(start = 20.dp, end = 16.dp, top = 2.dp, bottom = 6.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Text(
                    if (dragSong != null) "放開就加進清單" else "${fmtCount(list.size)} 首",
                    color = if (dragSong != null) p.accent else p.muted,
                    fontSize = 14.sp,
                    style = NumStyle,
                    modifier = Modifier.weight(1f),
                )
                if (!selecting && list.isNotEmpty()) {
                    Box(
                        Modifier
                            .padding(end = 8.dp)
                            .height(38.dp)
                            .clip(RoundedCornerShape(19.dp))
                            .border(1.dp, p.border, RoundedCornerShape(19.dp))
                            .clickable { onSelecting(true) }
                            .padding(horizontal = 16.dp),
                        contentAlignment = Alignment.Center,
                    ) { Text("選取", color = p.text, fontSize = 14.sp) }
                    Box(
                        Modifier
                            .height(38.dp)
                            .clip(RoundedCornerShape(19.dp))
                            .border(1.dp, p.border, RoundedCornerShape(19.dp))
                            .clickable { conn.playList(list.shuffled(), 0) }
                            .padding(horizontal = 16.dp),
                        contentAlignment = Alignment.Center,
                    ) { Text("隨機播放", color = p.text, fontSize = 14.sp) }
                }
            }
        }

        Box(
            Modifier
                .weight(1f)
                .fillMaxWidth()
                .onGloballyPositioned {
                    listOrigin = it.positionInRoot()
                    listHeight = it.size.height
                },
        ) {
            if (selecting || sub == 0) {
                if (list.isEmpty()) {
                    Text(
                        if (query.isNotBlank()) "找不到符合的歌" else "手機裡還沒有找到音樂",
                        color = p.muted,
                        fontSize = 15.sp,
                        textAlign = TextAlign.Center,
                        modifier = Modifier.align(Alignment.Center).padding(32.dp),
                    )
                } else {
                    LazyColumn(
                        Modifier
                            .fillMaxSize()
                            .pointerInput(selecting) {
                                if (!selecting) {
                                    detectDragGesturesAfterLongPress(
                                        onDragStart = { off ->
                                            val item = lstate.layoutInfo.visibleItemsInfo
                                                .firstOrNull { off.y >= it.offset && off.y <= it.offset + it.size }
                                            dragSong = item?.let { list.getOrNull(it.index) }
                                            dragPos = listOrigin + off
                                        },
                                        onDrag = { change, _ ->
                                            change.consume()
                                            dragPos = listOrigin + change.position
                                        },
                                        onDragEnd = {
                                            val s = dragSong
                                            val key = chipRects.entries.firstOrNull { it.value.contains(dragPos) }?.key
                                            if (s != null && key != null) {
                                                if (key == "fav") {
                                                    vm.setFav(s.id, true)
                                                    Toast.makeText(ctx, "已加入「我的最愛」", Toast.LENGTH_SHORT).show()
                                                } else {
                                                    vm.addToList(key, listOf(s.id))
                                                    val n = vm.lists.firstOrNull { it.id == key }?.name ?: ""
                                                    Toast.makeText(ctx, "已加入「$n」", Toast.LENGTH_SHORT).show()
                                                }
                                            }
                                            dragSong = null
                                        },
                                        onDragCancel = { dragSong = null },
                                    )
                                }
                            },
                        state = lstate,
                    ) {
                        itemsIndexed(list, key = { _, s -> s.id }) { index, s ->
                            SongRow(
                                song = s,
                                playing = conn.currentId == s.id,
                                selecting = selecting,
                                selected = s.id in selected || dragSong?.id == s.id,
                                onClick = {
                                    if (selecting) {
                                        selected = if (s.id in selected) selected - s.id else selected + s.id
                                    } else {
                                        conn.playList(list, index)
                                    }
                                },
                                onLongClick = { },
                                fav = vm.isFav(s.id),
                                onFav = { vm.toggleFav(s.id) },
                            )
                        }
                    }
                }
            } else {
                when (sub) {
                    1 -> AlbumGrid(vm) { detail = it }
                    2 -> GroupList(vm, "artist") { detail = it }
                    3 -> FolderList(vm) { openFolder = it }
                    else -> RecentPane(vm, conn)
                }
            }
        }

        if (selecting) {
            val chosen = vm.songs.filter { it.id in selected }
            Column(Modifier.fillMaxWidth().background(p.navBg)) {
                if (confirmDelete) {
                    ConfirmBar(
                        message = "刪除 ${selected.size} 首？會從手機刪掉檔案，無法復原",
                        okText = "確定刪除",
                        onCancel = { confirmDelete = false },
                        onOk = {
                            confirmDelete = false
                            onDelete(chosen)
                            onSelecting(false)
                        },
                    )
                }
                ListAddPanel(vm, chosen) { onSelecting(false) }
                Row(
                    Modifier.fillMaxWidth().padding(start = 16.dp, end = 16.dp, bottom = 12.dp),
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    PillButton(
                        text = "不是歌",
                        enabled = selected.isNotEmpty(),
                        primary = false,
                        modifier = Modifier.weight(1f),
                    ) {
                        vm.hideSongs(selected)
                        Toast.makeText(ctx, "已隱藏 ${selected.size} 首（在 設定 → 已隱藏 可以恢復）", Toast.LENGTH_SHORT).show()
                        onSelecting(false)
                    }
                    Box(
                        Modifier
                            .size(48.dp)
                            .clip(CircleShape)
                            .border(1.dp, if (selected.isNotEmpty()) p.red.copy(alpha = 0.6f) else p.border, CircleShape)
                            .clickable(enabled = selected.isNotEmpty()) { confirmDelete = true },
                        contentAlignment = Alignment.Center,
                    ) {
                        Ico(IcTrash, if (selected.isNotEmpty()) p.red else p.muted, 20.dp)
                    }
                }
            }
        }
    }

    // 拖曳中的歌：跟著手指走
    val ds = dragSong
    if (ds != null) {
        Row(
            Modifier
                .zIndex(10f)
                .offset { IntOffset((dragPos.x - homeOrigin.x - 150f).toInt(), (dragPos.y - homeOrigin.y - 34f).toInt()) }
                .width(300.dp)
                .height(66.dp)
                .clip(RoundedCornerShape(16.dp))
                .background(p.surface2)
                .border(1.5.dp, p.accent, RoundedCornerShape(16.dp))
                .padding(horizontal = 12.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            CoverArt(ds, 44.dp, 10.dp)
            Column(Modifier.weight(1f)) {
                Text(ds.title, color = p.text, fontSize = 15.sp, fontWeight = FontWeight.Medium, maxLines = 1)
                Text(ds.artistLabel, color = p.muted, fontSize = 12.sp, maxLines = 1)
            }
        }
    }
    }
}

@Composable
private fun DropChip(text: String, hover: Boolean, icon: androidx.compose.ui.graphics.vector.ImageVector?, modifier: Modifier, onClick: () -> Unit) {
    val p = LocalPal.current
    Row(
        modifier
            .height(44.dp)
            .clip(RoundedCornerShape(22.dp))
            .background(if (hover) p.selected else p.surface)
            .border(if (hover) 2.dp else 1.dp, if (hover) p.accent else p.border, RoundedCornerShape(22.dp))
            .clickable(onClick = onClick)
            .padding(horizontal = 18.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(6.dp),
    ) {
        if (icon != null) Ico(icon, Color(0xFFE5677D), 16.dp)
        Text(text, color = if (hover) p.accent else p.sub, fontSize = 15.sp, fontWeight = if (hover) FontWeight.Bold else FontWeight.Normal, maxLines = 1)
    }
}
