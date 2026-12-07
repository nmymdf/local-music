package com.archiekuo.localmusic

import android.content.Context
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.ui.input.pointer.PointerEventPass
import kotlinx.coroutines.withTimeoutOrNull
import androidx.compose.foundation.gestures.scrollBy
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.boundsInRoot
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.layout.positionInRoot
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.delay

/** 上面兩排（分頁、清單小標籤）的自訂順序：存在手機裡，重開 app 還在 */
object LayoutOrder {
    var tabs by mutableStateOf<List<String>?>(null)
    var chips by mutableStateOf<List<String>?>(null)

    private fun sp(ctx: Context) = ctx.applicationContext.getSharedPreferences("v31", Context.MODE_PRIVATE)

    private fun read(ctx: Context, k: String): List<String> =
        (sp(ctx).getString(k, "") ?: "").split("\n").filter { it.isNotEmpty() }

    fun load(ctx: Context) {
        if (tabs == null) tabs = read(ctx, "tabOrder")
        if (chips == null) chips = read(ctx, "chipOrder")
    }

    fun saveTabs(ctx: Context, v: List<String>) {
        tabs = v
        sp(ctx).edit().putString("tabOrder", v.joinToString("\n")).apply()
    }

    fun saveChips(ctx: Context, v: List<String>) {
        chips = v
        sp(ctx).edit().putString("chipOrder", v.joinToString("\n")).apply()
    }

    fun reset(ctx: Context) {
        saveTabs(ctx, emptyList())
        saveChips(ctx, emptyList())
    }

    /** 已存的順序優先；已經不存在的拿掉；新加的放最後 */
    fun apply(saved: List<String>?, all: List<String>): List<String> {
        val s = (saved ?: emptyList()).filter { it in all }.distinct()
        return s + all.filter { it !in s }
    }
}

/**
 * 一排可以「按住不放、左右拖動」調整順序的項目。
 * 點一下照常使用；拖到邊邊會自動捲動。trailing 固定在最後面，不能拖。
 */
@Composable
fun ReorderRow(
    order: List<String>,
    onOrder: (List<String>) -> Unit,
    modifier: Modifier = Modifier,
    padding: PaddingValues = PaddingValues(0.dp),
    spacing: androidx.compose.ui.unit.Dp = 0.dp,
    trailing: @Composable () -> Unit = {},
    item: @Composable (key: String, dragging: Boolean, m: Modifier) -> Unit,
) {
    val scroll = rememberScrollState()
    val rects = remember { mutableStateMapOf<String, Rect>() }
    var dragKey by remember { mutableStateOf<String?>(null) }
    var left by remember { mutableFloatStateOf(0f) }
    var width by remember { mutableFloatStateOf(0f) }
    var lastX by remember { mutableFloatStateOf(0f) }
    val curOrder by rememberUpdatedState(order)
    val curOnOrder by rememberUpdatedState(onOrder)
    val haptic = androidx.compose.ui.platform.LocalHapticFeedback.current
    val curHaptic by rememberUpdatedState(haptic)

    LaunchedEffect(dragKey) {
        while (dragKey != null) {
            if (lastX < left + 56f) scroll.scrollBy(-16f) else if (lastX > left + width - 56f) scroll.scrollBy(16f)
            delay(16)
        }
    }

    Box(
        modifier
            .onGloballyPositioned {
                left = it.positionInRoot().x
                width = it.size.width.toFloat()
            }
            .pointerInput(Unit) {
                // 用「最先看到」的順序偵測：長按之後把移動都吃掉，裡面的捲動和點擊就不會搶走
                awaitEachGesture {
                    val down = awaitFirstDown(requireUnconsumed = false, pass = PointerEventPass.Initial)
                    val cancelled = withTimeoutOrNull(400L) {
                        while (true) {
                            val ev = awaitPointerEvent(PointerEventPass.Initial)
                            val c = ev.changes.firstOrNull { it.id == down.id } ?: return@withTimeoutOrNull true
                            if (!c.pressed) return@withTimeoutOrNull true
                            if ((c.position - down.position).getDistance() > viewConfiguration.touchSlop * 3f) return@withTimeoutOrNull true
                        }
                        @Suppress("UNREACHABLE_CODE")
                        false
                    }
                    if (cancelled != null) return@awaitEachGesture
                    lastX = left + down.position.x
                    dragKey = rects.entries.firstOrNull { lastX >= it.value.left && lastX <= it.value.right }?.key
                    if (dragKey == null) return@awaitEachGesture
                    curHaptic.performHapticFeedback(androidx.compose.ui.hapticfeedback.HapticFeedbackType.LongPress)
                    try {
                        while (true) {
                            val ev = awaitPointerEvent(PointerEventPass.Initial)
                            val c = ev.changes.firstOrNull { it.id == down.id } ?: break
                            c.consume()
                            if (!c.pressed) break
                            lastX = left + c.position.x
                            val k = dragKey ?: break
                            val ord = curOrder.toMutableList()
                            val i = ord.indexOf(k)
                            if (i < 0) continue
                            val next = if (i < ord.size - 1) rects[ord[i + 1]] else null
                            val prev = if (i > 0) rects[ord[i - 1]] else null
                            if (next != null && lastX > next.center.x) {
                                ord.add(i + 1, ord.removeAt(i)); curOnOrder(ord)
                            } else if (prev != null && lastX < prev.center.x) {
                                ord.add(i - 1, ord.removeAt(i)); curOnOrder(ord)
                            }
                        }
                    } finally {
                        dragKey = null
                    }
                }
            },
    ) {
        Row(
            Modifier.horizontalScroll(scroll).padding(padding),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(spacing),
        ) {
            order.forEach { k ->
                key(k) {
                    item(k, k == dragKey, Modifier.onGloballyPositioned { rects[k] = it.boundsInRoot() })
                }
            }
            trailing()
        }
    }
}
