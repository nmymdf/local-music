package com.archiekuo.localmusic

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.gestures.detectVerticalDragGestures
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.wrapContentHeight
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Slider
import androidx.compose.material3.SliderDefaults
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.media3.common.Player
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/** 全螢幕播放：整頁鋪滿，背景用封面的顏色；往下滑收起 */
@Composable
fun PlayerScreen(
    vm: LibraryViewModel,
    conn: PlayerConnection,
    version: String,
    onClose: () -> Unit,
    onClip: (Song) -> Unit = {},
) {
    val p = LocalPal.current
    val ctx = LocalContext.current
    val song = vm.songs.firstOrNull { it.id == conn.currentId }
    var drag by remember { mutableStateOf<Float?>(null) }
    var sheet by remember { mutableStateOf(0) } // 0 無, 1 速度, 2 睡眠, 3 加入清單, 4 接下來, 5 歌詞, 6 A-B, 7 音效

    BackHandler(enabled = sheet != 0) { sheet = 0 }

    val fetched = if (song == null) null else CoverStore.map[coverKey(song)]
    val tint by produceState(Color(0xFF2F6F6A), song?.id, fetched) {
        if (song != null) {
            val c = withContext(Dispatchers.IO) {
                val b = (fetched?.let { CoverFile.load(it, 64) } ?: CoverCache.get(ctx, song, 64))
                if (b == null) null else {
                    val px = android.graphics.Bitmap.createScaledBitmap(b, 1, 1, true).getPixel(0, 0)
                    Color(px)
                }
            }
            if (c != null) value = c
        }
    }
    val top = lerp(tint, Color.Black, 0.45f)
    val bg = Brush.verticalGradient(listOf(top, lerp(tint, Color(0xFF0A0F16), 0.8f), Color(0xFF0A0F16)))

    Box(
        Modifier
            .fillMaxSize()
            .background(bg)
            .pointerInput(Unit) { detectTapGestures { } }
            .pointerInput(Unit) {
                var total = 0f
                detectVerticalDragGestures(
                    onDragStart = { total = 0f },
                    onVerticalDrag = { _, dy -> total += dy },
                    onDragEnd = { if (total > 180f) onClose() },
                )
            },
    ) {
        Column(Modifier.fillMaxSize().statusBarsPadding().navigationBarsPadding()) {
            CreditBar(version)
            Box(Modifier.fillMaxWidth().padding(top = 2.dp), contentAlignment = Alignment.Center) {
                Box(Modifier.width(44.dp).height(5.dp).clip(RoundedCornerShape(3.dp)).background(Color.White.copy(alpha = 0.35f)))
            }
            if (song == null) {
                Box(Modifier.weight(1f).fillMaxWidth(), contentAlignment = Alignment.Center) {
                    Text("目前沒有在播放的歌", color = Color.White.copy(alpha = 0.7f), fontSize = 15.sp)
                }
                return@Column
            }

            val screenW = LocalConfiguration.current.screenWidthDp
            val screenH = LocalConfiguration.current.screenHeightDp
            val art = minOf(320, screenW - 64, screenH - 640).coerceAtLeast(140).dp
            val dur = conn.durationMs.coerceAtLeast(1L)
            val value = drag ?: (conn.positionMs.toFloat() / dur).coerceIn(0f, 1f)
            val soft = Color.White.copy(alpha = 0.7f)

            Text(
                "播放中" + if (song.album.isNotBlank()) " · ${song.album}" else "",
                color = soft, fontSize = 13.sp, letterSpacing = 1.sp, maxLines = 1, overflow = TextOverflow.Ellipsis,
                textAlign = TextAlign.Center,
                modifier = Modifier.fillMaxWidth().padding(horizontal = 24.dp, vertical = 8.dp),
            )
            Box(Modifier.fillMaxWidth().padding(top = 6.dp), contentAlignment = Alignment.Center) {
                CoverArt(song, art, 28.dp)
            }
            Row(Modifier.fillMaxWidth().padding(start = 26.dp, end = 14.dp, top = 22.dp), verticalAlignment = Alignment.CenterVertically) {
                Column(Modifier.weight(1f)) {
                    Text(song.title, style = SerifBold, color = Color.White, fontSize = 24.sp, maxLines = 3, overflow = TextOverflow.Ellipsis)
                    Text(song.artistLabel, color = soft, fontSize = 16.sp, maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.padding(top = 4.dp))
                }
                val fav = vm.isFav(song.id)
                IconTap(
                    if (fav) IcHeartFill else IcHeart,
                    if (fav) "取消最愛" else "加入最愛",
                    if (fav) Color(0xFFE5677D) else soft,
                    { vm.toggleFav(song.id) },
                    28.dp, 52.dp,
                )
            }
            Column(Modifier.padding(start = 20.dp, end = 20.dp, top = 6.dp)) {
                Slider(
                    value = value,
                    onValueChange = { drag = it },
                    onValueChangeFinished = {
                        val d = drag
                        if (d != null) conn.seekTo((d * dur).toLong())
                        drag = null
                    },
                    colors = SliderDefaults.colors(
                        thumbColor = Color.White,
                        activeTrackColor = p.accent,
                        inactiveTrackColor = Color.White.copy(alpha = 0.2f),
                    ),
                )
                Row(Modifier.fillMaxWidth().padding(horizontal = 8.dp)) {
                    Text(fmtTime((value * dur).toLong()), color = soft, fontSize = 13.sp, style = NumStyle, modifier = Modifier.weight(1f))
                    Text(fmtTime(conn.durationMs), color = soft, fontSize = 13.sp, style = NumStyle)
                }
            }
            Row(
                Modifier.fillMaxWidth().padding(horizontal = 24.dp, vertical = 6.dp),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                IconTap(IcShuffle, "隨機播放", if (conn.shuffle) p.accent else soft, { conn.toggleShuffle() }, 24.dp, 48.dp)
                IconTap(IcPrev, "上一首", Color.White, { conn.prev() }, 32.dp, 56.dp)
                Box(
                    Modifier.size(72.dp).clip(CircleShape).background(p.accent).clickable { conn.toggle() },
                    contentAlignment = Alignment.Center,
                ) { Ico(if (conn.isPlaying) IcPause else IcPlay, p.onAccent, 34.dp) }
                IconTap(IcNext, "下一首", Color.White, { conn.next() }, 32.dp, 56.dp)
                IconTap(
                    IcRepeat,
                    "重複播放",
                    if (conn.repeatMode != Player.REPEAT_MODE_OFF) p.accent else soft,
                    { conn.cycleRepeat() },
                    24.dp, 48.dp,
                )
            }
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.Center, verticalAlignment = Alignment.CenterVertically) {
                if (conn.shuffle) {
                    Text("亂數播放", color = p.accent, fontSize = 17.sp)
                    Box(Modifier.width(18.dp))
                }
                Text(
                    when (conn.repeatMode) {
                        Player.REPEAT_MODE_ALL -> "全部重複"
                        Player.REPEAT_MODE_ONE -> "單曲重複"
                        else -> "不重複"
                    },
                    color = if (conn.repeatMode != Player.REPEAT_MODE_OFF) p.accent else soft,
                    fontSize = 17.sp,
                )
            }
            Box(Modifier.weight(1f))
            val sleepLeft = if (conn.sleepEndMs > 0) ((conn.sleepEndMs - System.currentTimeMillis()) / 60000L + 1).toInt() else 0
            Row(Modifier.fillMaxWidth().padding(start = 12.dp, end = 12.dp, bottom = 18.dp)) {
                BottomAction(IcSpeed, "速度 " + String.format(java.util.Locale.US, "%.2f", conn.speed) + "×", conn.speed != 1f, Modifier.weight(1f)) { sheet = 1 }
                BottomAction(
                    IcMoon,
                    if (sleepLeft > 0) "睡眠 $sleepLeft 分" else if (conn.sleepAfterTrack) "播完這首" else "睡眠計時",
                    sleepLeft > 0 || conn.sleepAfterTrack,
                    Modifier.weight(1f),
                ) { sheet = 2 }
                BottomAction(IcList, "加入清單", false, Modifier.weight(1f)) { sheet = 3 }
                BottomAction(IcQueue, "接下來", false, Modifier.weight(1f)) { sheet = 4 }
            }
            Row(Modifier.fillMaxWidth().padding(start = 12.dp, end = 12.dp, bottom = 14.dp)) {
                BottomAction(IcLyrics, "歌詞", false, Modifier.weight(1f)) { sheet = 5 }
                BottomAction(IcScissors, "剪成 mp3", false, Modifier.weight(1f)) { onClip(song) }
                BottomAction(IcAB, "A-B 重複", conn.abA >= 0, Modifier.weight(1f)) { sheet = 6 }
                BottomAction(IcEq, "音效", Prefs.eqPreset(ctx) != 0 || Prefs.gainDb(ctx) > 0 || Prefs.bass(ctx), Modifier.weight(1f)) { sheet = 7 }
            }
        }

        if (sheet != 0 && song != null) {
            Box(
                Modifier
                    .fillMaxSize()
                    .background(Color.Black.copy(alpha = 0.5f))
                    .pointerInput(Unit) { detectTapGestures { sheet = 0 } },
            )
            Column(
                Modifier
                    .align(Alignment.BottomCenter)
                    .fillMaxWidth()
                    .clip(RoundedCornerShape(topStart = 24.dp, topEnd = 24.dp))
                    .background(Color(0xFF18212B))
                    .pointerInput(Unit) { detectTapGestures { } }
                    .navigationBarsPadding()
                    .padding(horizontal = 16.dp, vertical = 14.dp),
            ) {
                Box(Modifier.fillMaxWidth().padding(bottom = 10.dp), contentAlignment = Alignment.Center) {
                    Box(Modifier.width(40.dp).height(5.dp).clip(RoundedCornerShape(3.dp)).background(p.border))
                }
                androidx.compose.runtime.CompositionLocalProvider(LocalPal provides DarkPal) {
                when (sheet) {
                    1 -> SpeedCard(vm, conn, song)
                    2 -> SleepSheet(conn) { sheet = 0 }
                    3 -> ListAddPanel(vm, listOf(song)) { sheet = 0 }
                    4 -> QueueEditSheet(conn) { sheet = 0 }
                    5 -> LyricsSheet(vm, conn, song)
                    6 -> ABSheet(conn)
                    else -> FxSheet(conn)
                }
                }
            }
        }
    }
}

@Composable
private fun BottomAction(icon: androidx.compose.ui.graphics.vector.ImageVector, label: String, on: Boolean, modifier: Modifier, onClick: () -> Unit) {
    val p = LocalPal.current
    val c = if (on) p.accent else Color.White
    Column(
        modifier.clickable(onClick = onClick),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(4.dp),
    ) {
        Box(Modifier.size(46.dp).clip(CircleShape).background(Color.White.copy(alpha = 0.1f)), contentAlignment = Alignment.Center) {
            Ico(icon, c, 22.dp)
        }
        Text(label, color = c, fontSize = 14.sp, maxLines = 1)
    }
}

@Composable
private fun SleepSheet(conn: PlayerConnection, onDone: () -> Unit) {
    val p = LocalPal.current
    Text("睡眠計時", color = p.text, fontSize = 17.sp, fontWeight = FontWeight.Bold, modifier = Modifier.padding(bottom = 10.dp))
    Row(Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        listOf(15, 30, 45, 60).forEach { m ->
            Chip("$m 分鐘", false, { conn.setSleepMinutes(m); onDone() })
        }
        Chip("播完這首", conn.sleepAfterTrack, { conn.setSleepAfterTrack(); onDone() })
    }
    if (conn.sleepEndMs > 0 || conn.sleepAfterTrack) {
        Box(Modifier.padding(top = 12.dp)) {
            PillButton("取消計時", enabled = true, primary = false, modifier = Modifier.fillMaxWidth()) {
                conn.clearSleep()
                onDone()
            }
        }
    }
    Box(Modifier.height(8.dp))
}

/** 播放速度：只有微調（每次 0.01），沒有 0.75、1.5 那種預設按鈕 */
@Composable
private fun SpeedCard(vm: LibraryViewModel, conn: PlayerConnection, song: Song) {
    val p = LocalPal.current
    val scope = rememberCoroutineScope()
    val remembered = song.id in vm.speeds

    fun change(x: Float) {
        conn.applySpeed(x)
        if (remembered) vm.setSpeed(song.id, Math.round(conn.speed * 100)) else conn.sessionSpeed = conn.speed
    }

    @Composable
    fun StepButton(label: String, delta: Float) {
        Box(
            Modifier
                .size(48.dp)
                .clip(CircleShape)
                .border(1.dp, p.border, CircleShape)
                .pointerInput(delta) {
                    detectTapGestures(onPress = {
                        change(conn.speed + delta)
                        val job = scope.launch {
                            delay(450)
                            while (true) {
                                change(conn.speed + delta)
                                delay(90)
                            }
                        }
                        tryAwaitRelease()
                        job.cancel()
                    })
                },
            contentAlignment = Alignment.Center,
        ) { Text(label, color = p.text, fontSize = 24.sp) }
    }

    Column(
        Modifier
            .padding(horizontal = 16.dp, vertical = 6.dp)
            .fillMaxWidth()
            .clip(RoundedCornerShape(18.dp))
            .background(p.surface)
            .border(1.dp, p.border, RoundedCornerShape(18.dp))
            .padding(horizontal = 14.dp, vertical = 12.dp),
    ) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text("播放速度", color = p.muted, fontSize = 13.sp, modifier = Modifier.weight(1f))
            Box(
                Modifier
                    .height(36.dp)
                    .clip(RoundedCornerShape(18.dp))
                    .border(1.dp, p.border, RoundedCornerShape(18.dp))
                    .clickable { change(1f) }
                    .padding(horizontal = 14.dp),
                contentAlignment = Alignment.Center,
            ) { Text("回到 1.00", color = p.accent, fontSize = 13.sp) }
        }
        Row(
            Modifier.fillMaxWidth().padding(top = 6.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            StepButton("−", -0.01f)
            Row(Modifier.weight(1f), horizontalArrangement = Arrangement.Center, verticalAlignment = Alignment.Bottom) {
                Text(String.format(java.util.Locale.US, "%.2f", conn.speed), color = p.text, fontSize = 30.sp, fontWeight = FontWeight.Bold, style = NumStyle)
                Text(" ×", color = p.muted, fontSize = 16.sp, modifier = Modifier.padding(bottom = 5.dp))
            }
            StepButton("＋", 0.01f)
        }
        Slider(
            value = conn.speed,
            onValueChange = { change(it) },
            valueRange = 0.5f..2f,
            colors = SliderDefaults.colors(
                thumbColor = p.text,
                activeTrackColor = p.accent,
                inactiveTrackColor = p.border,
            ),
        )
        Row(Modifier.fillMaxWidth().padding(horizontal = 4.dp)) {
            Text("0.50", color = p.muted, fontSize = 11.sp, style = NumStyle, modifier = Modifier.weight(1f))
            Text("1.00", color = p.muted, fontSize = 11.sp, style = NumStyle)
            Text("2.00", color = p.muted, fontSize = 11.sp, style = NumStyle, textAlign = TextAlign.End, modifier = Modifier.weight(1f))
        }
        Row(
            Modifier
                .fillMaxWidth()
                .clickable {
                    if (remembered) {
                        vm.setSpeed(song.id, null)
                        conn.sessionSpeed = conn.speed
                    } else {
                        vm.setSpeed(song.id, Math.round(conn.speed * 100))
                    }
                },
            verticalAlignment = Alignment.CenterVertically,
        ) {
            CheckBox(checked = remembered, onToggle = {
                if (remembered) {
                    vm.setSpeed(song.id, null)
                    conn.sessionSpeed = conn.speed
                } else {
                    vm.setSpeed(song.id, Math.round(conn.speed * 100))
                }
            })
            Text("這首歌記住速度", color = p.sub, fontSize = 14.sp)
        }
    }
}
