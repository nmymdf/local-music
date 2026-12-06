package com.archiekuo.localmusic

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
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
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp

/** 多條件規則：每個條件是「欄位 條件 值」，整個分類選「全部符合」或「任一符合」 */
data class Cond(val field: String, val op: String, val value: String)

object SmartFields {
    val text = listOf("類型", "歌手", "專輯", "歌名", "資料夾")
    val num = listOf("年份", "節拍", "音量", "播放次數")
    const val FAV = "喜歡"
    val all: List<String> = text + num + FAV

    fun kind(f: String): Int = when (f) {
        in text -> 0
        in num -> 1
        else -> 2
    }

    fun ops(f: String): List<String> = when (kind(f)) {
        0 -> listOf("包含", "不含", "等於")
        1 -> listOf("大於", "小於", "等於")
        else -> listOf("是", "不是")
    }

    fun hint(f: String): String = when (f) {
        "節拍" -> "每分鐘幾拍，例如 100"
        "音量" -> "平均音量 dB，例如 -24"
        "年份" -> "例如 2010"
        "播放次數" -> "例如 10"
        "資料夾" -> "資料夾路徑的一部分"
        else -> "文字"
    }
}

fun smartParse(param: String): Pair<Boolean, List<Cond>> {
    val lines = param.split('\n')
    val all = lines.firstOrNull() != "O"
    val conds = lines.drop(1).mapNotNull { ln ->
        val p = ln.split('|')
        if (p.size >= 3 && p[0] in SmartFields.all) Cond(p[0], p[1], p.drop(2).joinToString("|")) else null
    }
    return all to conds
}

fun smartEncode(all: Boolean, conds: List<Cond>): String =
    (if (all) "A" else "O") + conds.joinToString("") { "\n" + it.field + "|" + it.op + "|" + it.value.replace('|', ' ').replace('\n', ' ') }

fun smartText(param: String): String {
    val (all, conds) = smartParse(param)
    if (conds.isEmpty()) return "還沒設條件"
    return "${conds.size} 個條件，" + (if (all) "全部符合" else "任一符合")
}

fun condValid(field: String, value: String): Boolean = when (SmartFields.kind(field)) {
    0 -> value.isNotBlank()
    1 -> value.trim().toDoubleOrNull() != null
    else -> true
}

object SmartMatcher {
    fun matches(param: String, s: Song, plays: Int, bpm: Int, loud: Int, fav: Boolean): Boolean {
        val (all, conds) = smartParse(param)
        if (conds.isEmpty()) return false
        return if (all) conds.all { one(it, s, plays, bpm, loud, fav) } else conds.any { one(it, s, plays, bpm, loud, fav) }
    }

    private fun one(c: Cond, s: Song, plays: Int, bpm: Int, loud: Int, fav: Boolean): Boolean {
        val v = c.value.trim()
        return when (SmartFields.kind(c.field)) {
            0 -> {
                val src = when (c.field) {
                    "類型" -> s.genre
                    "歌手" -> s.artist
                    "專輯" -> s.album
                    "歌名" -> s.title
                    else -> s.folder
                }.lowercase()
                val q = v.lowercase()
                when (c.op) {
                    "包含" -> q.isNotEmpty() && src.contains(q)
                    "不含" -> q.isNotEmpty() && !src.contains(q)
                    else -> src == q
                }
            }

            1 -> {
                val n = v.toDoubleOrNull() ?: return false
                val x: Double = when (c.field) {
                    "年份" -> if (s.year > 0) s.year.toDouble() else return false
                    "節拍" -> if (bpm > 0) bpm.toDouble() else return false
                    "音量" -> if (loud != LOUD_NONE) loud / 10.0 else return false
                    else -> plays.toDouble()
                }
                when (c.op) {
                    "大於" -> x > n
                    "小於" -> x < n
                    else -> x == n
                }
            }

            else -> if (c.op == "是") fav else !fav
        }
    }
}

@Composable
private fun Cell(
    text: String,
    modifier: Modifier,
    active: Boolean = false,
    err: Boolean = false,
    arrow: Boolean = false,
    placeholder: Boolean = false,
    onClick: () -> Unit,
) {
    val p = LocalPal.current
    val bd = when {
        err -> p.red
        active -> p.accent
        else -> Color.Transparent
    }
    Row(
        modifier
            .height(40.dp)
            .clip(RoundedCornerShape(8.dp))
            .background(if (err) p.red.copy(alpha = 0.1f) else if (active) p.selected else Color.Transparent)
            .border(1.5.dp, bd, RoundedCornerShape(8.dp))
            .clickable(onClick = onClick)
            .padding(horizontal = 8.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text(
            text,
            color = if (err) p.red else if (placeholder) p.muted else p.text,
            fontSize = 14.sp,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
            modifier = Modifier.weight(1f),
        )
        if (active && arrow) Ico(IcChevDown, p.accent, 14.dp)
    }
}

@Composable
private fun ValueCell(
    value: String,
    field: String,
    modifier: Modifier,
    active: Boolean,
    err: Boolean,
    onActivate: () -> Unit,
    onDone: (String) -> Unit,
    onChanged: (String) -> Unit = {},
) {
    val p = LocalPal.current
    if (!active) {
        Cell(value.ifBlank { SmartFields.hint(field) }, modifier, placeholder = value.isBlank(), err = err, onClick = onActivate)
        return
    }
    var t by remember(field, value) { mutableStateOf(value) }
    val fr = remember { FocusRequester() }
    LaunchedEffect(Unit) { fr.requestFocus() }
    val num = SmartFields.kind(field) == 1
    BasicTextField(
        value = t,
        onValueChange = {
            t = it
            onChanged(it)
        },
        singleLine = true,
        textStyle = TextStyle(color = if (err) p.red else p.text, fontSize = 14.sp),
        cursorBrush = SolidColor(p.accent),
        keyboardOptions = KeyboardOptions(
            imeAction = ImeAction.Done,
            keyboardType = if (num) KeyboardType.Number else KeyboardType.Text,
        ),
        keyboardActions = KeyboardActions(onDone = { onDone(t) }),
        modifier = modifier
            .height(40.dp)
            .clip(RoundedCornerShape(8.dp))
            .background(if (err) p.red.copy(alpha = 0.1f) else p.surface)
            .border(1.5.dp, if (err) p.red else p.accent, RoundedCornerShape(8.dp))
            .padding(horizontal = 8.dp)
            .focusRequester(fr),
        decorationBox = { inner -> Box(Modifier.fillMaxHeight(), contentAlignment = Alignment.CenterStart) { inner() } },
    )
}

/** 一個分類的多條件編輯器；平常純文字，點到那一格才出現箭頭／輸入，第二次點才打開選單 */
@Composable
fun SmartEditor(vm: LibraryViewModel, c: Category) {
    val p = LocalPal.current
    val (all, conds) = smartParse(c.param)
    var act by remember(c.id) { mutableStateOf<Pair<Int, Int>?>(null) }
    var menuOpen by remember(c.id) { mutableStateOf(false) }
    var checked by remember(c.id) { mutableStateOf(setOf<Int>()) }
    var confirm by remember(c.id) { mutableStateOf(false) }
    var modeMenu by remember { mutableStateOf(false) }

    // 空白列（最下面）
    var nf by remember(c.id) { mutableStateOf("") }
    var no by remember(c.id) { mutableStateOf("") }
    var nv by remember(c.id) { mutableStateOf("") }
    val newErr = nf.isNotEmpty() && SmartFields.kind(nf) != 2 && nv.isNotBlank() && !condValid(nf, nv)

    fun save(newAll: Boolean, list: List<Cond>) {
        vm.setRule(c.id, RuleType.SMART, smartEncode(newAll, list))
    }

    fun tryAddNew(f: String = nf, o: String = no, v: String = nv) {
        if (f.isEmpty()) return
        val op = o.ifEmpty { SmartFields.ops(f).first() }
        if (!condValid(f, v)) return
        save(all, conds + Cond(f, op, if (SmartFields.kind(f) == 2) "" else v.trim()))
        nf = ""
        no = ""
        nv = ""
        act = null
    }

    Column(Modifier.padding(start = 12.dp, end = 12.dp, bottom = 10.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.padding(start = 4.dp, bottom = 6.dp)) {
            Text("符合", color = p.sub, fontSize = 13.sp)
            Box {
                Row(
                    Modifier
                        .padding(horizontal = 8.dp)
                        .height(34.dp)
                        .clip(RoundedCornerShape(17.dp))
                        .border(1.dp, p.border, RoundedCornerShape(17.dp))
                        .clickable { modeMenu = true }
                        .padding(horizontal = 12.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(4.dp),
                ) {
                    Text(if (all) "全部條件" else "任一條件", color = p.text, fontSize = 13.sp)
                    Ico(IcChevDown, p.muted, 14.dp)
                }
                DropdownMenu(expanded = modeMenu, onDismissRequest = { modeMenu = false }) {
                    DropdownMenuItem(text = { Text("全部條件") }, onClick = { save(true, conds); modeMenu = false })
                    DropdownMenuItem(text = { Text("任一條件") }, onClick = { save(false, conds); modeMenu = false })
                }
            }
            Text("目前 ${fmtCount(vm.byCat[c.id]?.size ?: 0)} 首", color = p.accent, fontSize = 13.sp, style = NumStyle, modifier = Modifier.weight(1f), textAlign = androidx.compose.ui.text.style.TextAlign.End)
        }

        conds.forEachIndexed { i, cd ->
            Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.fillMaxWidth()) {
                CheckBox(checked = i in checked, onToggle = { checked = if (i in checked) checked - i else checked + i })
                // 欄位
                Box(Modifier.width(78.dp)) {
                    val on = act == (i to 0)
                    Cell(cd.field, Modifier.fillMaxWidth(), active = on, arrow = true, onClick = {
                        if (on) menuOpen = !menuOpen else { act = i to 0; menuOpen = false }
                    })
                    DropdownMenu(expanded = on && menuOpen, onDismissRequest = { menuOpen = false }) {
                        SmartFields.all.forEach { f ->
                            DropdownMenuItem(text = { Text(f) }, onClick = {
                                val ops = SmartFields.ops(f)
                                val newOp = if (cd.op in ops) cd.op else ops.first()
                                val newVal = if (SmartFields.kind(f) == 2) "" else cd.value
                                save(all, conds.toMutableList().also { it[i] = Cond(f, newOp, newVal) })
                                menuOpen = false
                            })
                        }
                    }
                }
                Box(Modifier.width(66.dp).padding(start = 4.dp)) {
                    val on = act == (i to 1)
                    Cell(cd.op, Modifier.fillMaxWidth(), active = on, arrow = true, onClick = {
                        if (on) menuOpen = !menuOpen else { act = i to 1; menuOpen = false }
                    })
                    DropdownMenu(expanded = on && menuOpen, onDismissRequest = { menuOpen = false }) {
                        SmartFields.ops(cd.field).forEach { o ->
                            DropdownMenuItem(text = { Text(o) }, onClick = {
                                save(all, conds.toMutableList().also { it[i] = cd.copy(op = o) })
                                menuOpen = false
                            })
                        }
                    }
                }
                if (SmartFields.kind(cd.field) == 2) {
                    Box(Modifier.weight(1f))
                } else {
                    val on = act == (i to 2)
                    val bad = !condValid(cd.field, cd.value)
                    ValueCell(
                        value = cd.value,
                        field = cd.field,
                        modifier = Modifier.weight(1f).padding(start = 4.dp),
                        active = on,
                        err = bad,
                        onActivate = { act = i to 2 },
                        onDone = { v ->
                            if (condValid(cd.field, v)) {
                                save(all, conds.toMutableList().also { it[i] = cd.copy(value = v.trim()) })
                                act = null
                            }
                        },
                    )
                }
            }
        }

        // 空白輸入列
        Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.fillMaxWidth()) {
            Box(Modifier.width(44.dp).height(44.dp), contentAlignment = Alignment.Center) { Ico(IcPlus, p.muted, 18.dp) }
            Box(Modifier.width(78.dp)) {
                val on = act == (-1 to 0)
                Cell(if (nf.isEmpty()) "欄位" else nf, Modifier.fillMaxWidth(), active = on, arrow = true, placeholder = nf.isEmpty(), onClick = {
                    if (on) menuOpen = !menuOpen else { act = -1 to 0; menuOpen = false }
                })
                DropdownMenu(expanded = on && menuOpen, onDismissRequest = { menuOpen = false }) {
                    SmartFields.all.forEach { f ->
                        DropdownMenuItem(text = { Text(f) }, onClick = {
                            nf = f
                            no = SmartFields.ops(f).first()
                            menuOpen = false
                            if (SmartFields.kind(f) == 2) tryAddNew(f, no, "") else act = -1 to 2
                        })
                    }
                }
            }
            Box(Modifier.width(66.dp).padding(start = 4.dp)) {
                val on = act == (-1 to 1)
                Cell(no.ifEmpty { "條件" }, Modifier.fillMaxWidth(), active = on, arrow = true, placeholder = no.isEmpty(), onClick = {
                    if (nf.isNotEmpty()) {
                        if (on) menuOpen = !menuOpen else { act = -1 to 1; menuOpen = false }
                    }
                })
                DropdownMenu(expanded = on && menuOpen && nf.isNotEmpty(), onDismissRequest = { menuOpen = false }) {
                    (if (nf.isEmpty()) emptyList() else SmartFields.ops(nf)).forEach { o ->
                        DropdownMenuItem(text = { Text(o) }, onClick = {
                            no = o
                            menuOpen = false
                            tryAddNew(nf, o, nv)
                        })
                    }
                }
            }
            if (nf.isNotEmpty() && SmartFields.kind(nf) != 2) {
                val on = act == (-1 to 2)
                ValueCell(
                    value = nv,
                    field = nf,
                    modifier = Modifier.weight(1f).padding(start = 4.dp),
                    active = on,
                    err = newErr,
                    onActivate = { act = -1 to 2 },
                    onDone = { v ->
                        nv = v
                        tryAddNew(nf, no, v)
                    },
                    onChanged = { nv = it },
                )
            } else {
                Box(Modifier.weight(1f))
            }
        }
        if (newErr) {
            Text("這一列的值要是數字，不會存", color = p.red, fontSize = 12.sp, modifier = Modifier.padding(start = 48.dp, top = 2.dp))
        }
        Text(
            "可用欄位：類型、歌手、專輯、歌名、資料夾、年份、節拍、音量、播放次數、喜歡。最下面空白列填完會自動存。",
            color = p.muted,
            fontSize = 12.sp,
            lineHeight = 17.sp,
            modifier = Modifier.padding(start = 4.dp, top = 8.dp),
        )
        if (confirm) {
            ConfirmBar(
                message = "刪除勾選的 ${checked.size} 個條件？",
                okText = "確定刪除",
                onCancel = { confirm = false },
                onOk = {
                    save(all, conds.filterIndexed { i, _ -> i !in checked })
                    checked = emptySet()
                    confirm = false
                    act = null
                },
            )
        }
        if (checked.isNotEmpty() && !confirm) {
            Box(Modifier.fillMaxWidth().padding(top = 6.dp)) {
                PillButton("刪除勾選的條件", enabled = true, primary = false, modifier = Modifier.fillMaxWidth()) { confirm = true }
            }
        }
    }
}
