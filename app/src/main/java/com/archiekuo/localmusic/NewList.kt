package com.archiekuo.localmusic

import android.widget.Toast
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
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
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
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
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties

private val PRESET_NAMES = listOf(
    "早晨", "睡前", "開車", "運動", "做家事", "散步", "懷念老歌", "國語", "台語", "客語",
    "英文", "日韓", "輕音樂", "古典", "兒歌", "孫子們", "旅行", "聚會", "安靜", "快樂",
    "心情不好", "學習", "工作", "宗教", "每日精選",
)

/** 新增清單：名稱一開始是空的；點下面的選單就填進去，也可以自己打字。畫面固定在最上方，鍵盤不會擋住。 */
@OptIn(ExperimentalLayoutApi::class)
@Composable
fun NewListDialog(vm: LibraryViewModel, ids: List<Long>, onDone: () -> Unit) {
    val p = LocalPal.current
    val ctx = LocalContext.current
    var name by remember { mutableStateOf("") }
    val options = remember(vm.songs.size, vm.lists.size) {
        val used = vm.lists.map { it.name }.toSet()
        val artists = vm.songs.groupBy { it.artist }.filterKeys { it.isNotBlank() }
            .entries.sortedByDescending { it.value.size }.take(8).map { it.key }
        val albums = vm.songs.groupBy { it.album }.filterKeys { it.isNotBlank() }
            .entries.sortedByDescending { it.value.size }.take(6).map { it.key }
        (PRESET_NAMES + artists + albums).distinct().filter { it !in used }
    }
    fun create() {
        if (name.isBlank()) return
        vm.createList(name, ids)
        Toast.makeText(ctx, if (ids.isEmpty()) "已建立「${name.trim()}」" else "已建立「${name.trim()}」，加入 ${ids.size} 首", Toast.LENGTH_SHORT).show()
        onDone()
    }
    Dialog(
        onDismissRequest = onDone,
        properties = DialogProperties(usePlatformDefaultWidth = false),
    ) {
        Box(
            Modifier.fillMaxSize().background(Color(0x99000000)).clickable(onClick = onDone).statusBarsPadding().padding(12.dp),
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
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text("新增清單", color = p.text, fontSize = 20.sp, modifier = Modifier.weight(1f))
                    Text("取消", color = p.muted, fontSize = 16.sp, modifier = Modifier.clickable(onClick = onDone).padding(8.dp))
                }
                Box(
                    Modifier
                        .padding(top = 10.dp)
                        .fillMaxWidth()
                        .height(52.dp)
                        .clip(RoundedCornerShape(12.dp))
                        .background(p.selected)
                        .border(1.5.dp, p.accent, RoundedCornerShape(12.dp))
                        .padding(horizontal = 14.dp),
                    contentAlignment = Alignment.CenterStart,
                ) {
                    if (name.isEmpty()) Text("點下面的名字，或在這裡打字", color = p.muted, fontSize = 16.sp)
                    BasicTextField(
                        value = name,
                        onValueChange = { name = it },
                        singleLine = true,
                        textStyle = TextStyle(color = p.text, fontSize = 18.sp),
                        cursorBrush = SolidColor(p.accent),
                        keyboardOptions = KeyboardOptions(imeAction = ImeAction.Done),
                        keyboardActions = KeyboardActions(onDone = { create() }),
                        modifier = Modifier.fillMaxWidth(),
                    )
                }
                Text("選一個名字", color = p.muted, fontSize = 14.sp, modifier = Modifier.padding(top = 12.dp, bottom = 6.dp))
                FlowRow(
                    Modifier.heightIn(max = 300.dp).verticalScroll(rememberScrollState()),
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    verticalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    options.forEach { o -> Chip(o, name == o, { name = o }) }
                }
                PillButton(
                    if (ids.isEmpty()) "建立清單" else "建立清單並加入 ${ids.size} 首",
                    enabled = name.isNotBlank(),
                    primary = true,
                    modifier = Modifier.padding(top = 14.dp).fillMaxWidth(),
                ) { create() }
            }
        }
    }
}
