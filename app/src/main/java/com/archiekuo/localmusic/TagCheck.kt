package com.archiekuo.localmusic

import android.widget.Toast
import androidx.activity.compose.BackHandler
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
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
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
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

@Composable
private fun TagRow(name: String, n: Int, total: Int, color: Color, hint: String?) {
    val p = LocalPal.current
    val pct = if (total == 0) 0 else n * 100 / total
    Column(Modifier.fillMaxWidth().padding(horizontal = 20.dp, vertical = 8.dp)) {
        Row(verticalAlignment = Alignment.Bottom) {
            Text(name, color = p.text, fontSize = 15.sp, fontWeight = FontWeight.Medium, modifier = Modifier.weight(1f))
            Text(fmtCount(n), color = p.text, fontSize = 15.sp, style = NumStyle)
            Text(" ／ ${fmtCount(total)}", color = p.muted, fontSize = 12.sp, style = NumStyle)
            Text("$pct%", color = p.muted, fontSize = 13.sp, style = NumStyle, textAlign = TextAlign.End, modifier = Modifier.width(48.dp))
        }
        Box(Modifier.padding(top = 6.dp).fillMaxWidth().height(7.dp).clip(RoundedCornerShape(4.dp)).background(p.border)) {
            Box(Modifier.fillMaxWidth(pct / 100f).height(7.dp).clip(RoundedCornerShape(4.dp)).background(color))
        }
        if (hint != null) Text(hint, color = p.muted, fontSize = 12.sp, modifier = Modifier.padding(top = 4.dp))
    }
}

/** 管理 → 標籤檢查：看歌曲檔裡到底帶了多少資料，分類才知道怎麼做最有效 */
@Composable
fun TagCheckScreen(vm: LibraryViewModel, onClose: () -> Unit) {
    val p = LocalPal.current
    val ctx = LocalContext.current
    BackHandler { onClose() }
    val songs = vm.songs
    val total = songs.size
    var coverN by remember { mutableIntStateOf(0) }
    var coverDone by remember { mutableStateOf(false) }

    LaunchedEffect(songs.size) {
        coverDone = false
        var n = 0
        withContext(Dispatchers.IO) {
            for ((i, s) in songs.withIndex()) {
                if (CoverCache.get(ctx, s, 48) != null) n++
                if (i % 40 == 0) coverN = n
            }
        }
        coverN = n
        coverDone = true
    }

    val genres = vm.genres.filter { it.first != "未標類型" }

    Column(
        Modifier
            .fillMaxSize()
            .background(p.bg)
            .pointerInput(Unit) { detectTapGestures { } },
    ) {
        Row(Modifier.fillMaxWidth().padding(horizontal = 8.dp, vertical = 4.dp), verticalAlignment = Alignment.CenterVertically) {
            IconTap(IcBack, "返回", p.text, onClose, 24.dp)
            Column(Modifier.weight(1f)) {
                Text("標籤檢查", style = SerifBold, color = p.text, fontSize = 20.sp)
                Text("看歌曲檔裡帶了多少資料", color = p.muted, fontSize = 12.sp)
            }
        }
        Column(Modifier.weight(1f).fillMaxWidth().verticalScroll(rememberScrollState())) {
            TagRow("有類型", songs.count { it.genre.isNotBlank() }, total, p.accent, "能直接拿來分類；太少的話可以在電腦用 Mp3tag 補")
            TagRow("有專輯", songs.count { it.album.isNotBlank() }, total, p.accent, null)
            TagRow("有演出者", songs.count { it.artist.isNotBlank() }, total, p.accent, null)
            TagRow("有年份", songs.count { it.year > 0 }, total, Color(0xFF6FA8E6), null)
            TagRow(
                "有封面",
                coverN,
                total,
                Color(0xFF6FA8E6),
                if (coverDone) "其餘的歌用漸層方塊代替" else "正在檢查封面…",
            )

            Text("最常見的類型（點一下就建成分類規則）", color = p.muted, fontSize = 13.sp, modifier = Modifier.padding(start = 20.dp, top = 14.dp, bottom = 8.dp))
            if (genres.isEmpty()) {
                Text("沒有任何歌帶類型標籤", color = p.muted, fontSize = 14.sp, modifier = Modifier.padding(horizontal = 20.dp))
            }
            Column(Modifier.padding(horizontal = 16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                genres.take(12).forEach { (g, list) ->
                    Row(
                        Modifier
                            .fillMaxWidth()
                            .height(48.dp)
                            .clip(RoundedCornerShape(12.dp))
                            .background(p.surface)
                            .border(1.dp, p.border, RoundedCornerShape(12.dp))
                            .clickable {
                                val ok = vm.addGenreCategory(g)
                                Toast.makeText(ctx, if (ok) "已建立分類「$g」（類型包含 $g）" else "已經有叫「$g」的分類", Toast.LENGTH_SHORT).show()
                            }
                            .padding(horizontal = 14.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Text(g, color = p.text, fontSize = 14.sp, modifier = Modifier.weight(1f), maxLines = 1)
                        Text(fmtCount(list.size) + " 首", color = p.muted, fontSize = 13.sp, style = NumStyle)
                        Box(Modifier.width(10.dp))
                        Ico(IcPlus, p.accent, 18.dp)
                    }
                }
            }
            Box(Modifier.height(20.dp))
        }
    }
}
