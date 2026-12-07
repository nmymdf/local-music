package com.archiekuo.localmusic

import android.widget.Toast
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp

@Composable
private fun SettingRow(title: String, sub: String, right: @Composable () -> Unit = {}, onClick: (() -> Unit)? = null) {
    val p = LocalPal.current
    Row(
        Modifier
            .padding(horizontal = 16.dp, vertical = 4.dp)
            .fillMaxWidth()
            .heightIn(min = 64.dp)
            .clip(RoundedCornerShape(14.dp))
            .background(p.surface)
            .border(1.dp, p.border, RoundedCornerShape(14.dp))
            .then(if (onClick != null) Modifier.clickable(onClick = onClick) else Modifier)
            .padding(horizontal = 16.dp, vertical = 8.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        Column(Modifier.weight(1f)) {
            Text(title, color = p.text, fontSize = 16.sp)
            Text(sub, color = p.muted, fontSize = 13.sp, modifier = Modifier.padding(top = 2.dp))
        }
        right()
        if (onClick != null) Ico(IcChevRight, p.muted, 20.dp)
    }
}

@Composable
fun SettingsScreen(vm: LibraryViewModel, onCovers: () -> Unit, onHidden: () -> Unit) {
    val p = LocalPal.current
    val ctx = LocalContext.current
    val hiddenN = vm.hiddenFolders.size
    Column(Modifier.fillMaxSize()) {
        Text("設定", style = SerifBold, color = p.text, fontSize = 26.sp, modifier = Modifier.padding(start = 20.dp, top = 12.dp, bottom = 8.dp))
        Column(Modifier.weight(1f).verticalScroll(rememberScrollState())) {
            SettingRow(
                "封面", "自動上網找、可手動換",
                right = { Text("${fmtCount(vm.covers.size)} 張", color = p.accent, fontSize = 14.sp, style = NumStyle) },
                onClick = onCovers,
            )
            SettingRow(
                "字體大小", "全部畫面一起變",
                right = {
                    Row(Modifier.clip(RoundedCornerShape(18.dp)).border(1.dp, p.border, RoundedCornerShape(18.dp))) {
                        listOf("標準" to false, "大字" to true).forEach { (label, big) ->
                            Box(
                                Modifier
                                    .height(38.dp)
                                    .background(if (vm.bigFont == big) p.accent else androidx.compose.ui.graphics.Color.Transparent)
                                    .clickable { vm.applyBigFont(big) }
                                    .padding(horizontal = 14.dp),
                                contentAlignment = Alignment.Center,
                            ) {
                                Text(
                                    label,
                                    color = if (vm.bigFont == big) p.onAccent else p.muted,
                                    fontSize = 14.sp,
                                    fontWeight = if (vm.bigFont == big) FontWeight.Bold else FontWeight.Normal,
                                )
                            }
                        }
                    }
                },
            )
            SettingRow(
                "上面兩排的順序", "在「歌曲 專輯 演出者…」或「我的最愛」那一排按住不放，左右拖動就能調整",
                right = { Text("恢復原位", color = p.accent, fontSize = 14.sp) },
                onClick = {
                    LayoutOrder.reset(ctx)
                    Toast.makeText(ctx, "已恢復原本的順序", Toast.LENGTH_SHORT).show()
                },
            )
            SettingRow(
                "已隱藏", "不是歌的資料夾和檔案",
                right = { Text("$hiddenN 個資料夾", color = p.muted, fontSize = 13.sp) },
                onClick = onHidden,
            )
            SettingRow(
                "重新掃描歌曲", "手機裡新放的歌會自動加入，也可以手動掃",
                onClick = {
                    vm.refresh(ctx)
                    Toast.makeText(ctx, "重新掃描中…", Toast.LENGTH_SHORT).show()
                },
            )
            Text(
                "睡眠計時、播放速度在播放畫面裡。",
                color = p.muted, fontSize = 13.sp, modifier = Modifier.padding(horizontal = 24.dp, vertical = 12.dp),
            )
        }
    }
}
