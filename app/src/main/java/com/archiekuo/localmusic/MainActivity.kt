package com.archiekuo.localmusic

import android.Manifest
import android.app.Activity
import android.content.ContentValues
import android.content.pm.PackageManager
import android.os.Build
import android.os.Bundle
import android.provider.MediaStore
import android.widget.Toast
import androidx.activity.ComponentActivity
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.result.IntentSenderRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.activity.viewModels
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.systemBarsPadding
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.material3.Text
import androidx.compose.foundation.layout.padding
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.core.content.ContextCompat
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LifecycleEventEffect
import kotlinx.coroutines.delay

class MainActivity : ComponentActivity() {

    private val vm: LibraryViewModel by viewModels()
    private lateinit var conn: PlayerConnection
    private var pendingDelete: Set<Long> = emptySet()

    private val deleteLauncher =
        registerForActivityResult(ActivityResultContracts.StartIntentSenderForResult()) { r ->
            if (r.resultCode == Activity.RESULT_OK) {
                val cur = conn.currentId
                if (cur != null && cur in pendingDelete) conn.stopAndClear()
                vm.removeSongs(pendingDelete)
                Toast.makeText(this, "已刪除 ${pendingDelete.size} 首", Toast.LENGTH_SHORT).show()
            }
            pendingDelete = emptySet()
        }

    private class EditReq(val song: Song, val title: String, val artist: String, val album: String)

    private var pendingEdit: EditReq? = null

    private val editLauncher =
        registerForActivityResult(ActivityResultContracts.StartIntentSenderForResult()) { r ->
            val e = pendingEdit
            pendingEdit = null
            if (r.resultCode == Activity.RESULT_OK && e != null) {
                try {
                    val v = ContentValues().apply {
                        put(MediaStore.Audio.Media.TITLE, e.title)
                        put(MediaStore.Audio.Media.ARTIST, e.artist)
                        put(MediaStore.Audio.Media.ALBUM, e.album)
                    }
                    contentResolver.update(e.song.uri, v, null, null)
                    Toast.makeText(this, "已修改", Toast.LENGTH_SHORT).show()
                    vm.refresh(this)
                } catch (ex: Exception) {
                    Toast.makeText(this, "改不了：${ex.message}", Toast.LENGTH_LONG).show()
                }
            }
        }

    /** 修改歌名／歌手／專輯：Android 會先跳一次系統允許視窗，這是系統規定 */
    private fun requestEdit(song: Song, title: String, artist: String, album: String) {
        pendingEdit = EditReq(song, title, artist, album)
        try {
            val sender = MediaStore.createWriteRequest(contentResolver, listOf(song.uri)).intentSender
            editLauncher.launch(IntentSenderRequest.Builder(sender).build())
        } catch (e: Exception) {
            pendingEdit = null
            Toast.makeText(this, "改不了：${e.message}", Toast.LENGTH_LONG).show()
        }
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        conn = PlayerConnection(applicationContext)
        conn.connect()
        val version = try {
            packageManager.getPackageInfo(packageName, 0).versionName ?: ""
        } catch (e: Exception) {
            ""
        }
        setContent {
            AppTheme {
                val base = androidx.compose.ui.platform.LocalDensity.current
                CompositionLocalProvider(
                    androidx.compose.ui.platform.LocalDensity provides androidx.compose.ui.unit.Density(
                        base.density,
                        base.fontScale * (if (vm.bigFont) 1.25f else 1f),
                    ),
                ) {
                    App(vm, conn, ::requestDelete, ::requestEdit, version)
                }
            }
        }
    }

    /** 真的刪檔：Android 會再跳一次系統確認，這是系統規定 */
    private fun requestDelete(songs: List<Song>) {
        if (songs.isEmpty()) return
        pendingDelete = songs.map { it.id }.toSet()
        try {
            val sender = MediaStore.createDeleteRequest(contentResolver, songs.map { it.uri }).intentSender
            deleteLauncher.launch(IntentSenderRequest.Builder(sender).build())
        } catch (e: Exception) {
            pendingDelete = emptySet()
            Toast.makeText(this, "沒辦法刪除：${e.message}", Toast.LENGTH_LONG).show()
        }
    }

    override fun onDestroy() {
        conn.release()
        super.onDestroy()
    }
}

@Composable
fun App(
    vm: LibraryViewModel,
    conn: PlayerConnection,
    onDelete: (List<Song>) -> Unit,
    onEdit: (Song, String, String, String) -> Unit,
    version: String,
) {
    val p = LocalPal.current
    val ctx = LocalContext.current
    val audioPerm = if (Build.VERSION.SDK_INT >= 33) Manifest.permission.READ_MEDIA_AUDIO else Manifest.permission.READ_EXTERNAL_STORAGE
    fun hasPerm() = ContextCompat.checkSelfPermission(ctx, audioPerm) == PackageManager.PERMISSION_GRANTED

    var granted by remember { mutableStateOf(hasPerm()) }
    val permLauncher = rememberLauncherForActivityResult(ActivityResultContracts.RequestMultiplePermissions()) {
        granted = hasPerm()
    }

    var tab by rememberSaveable { mutableStateOf(0) }
    var sub by rememberSaveable { mutableStateOf(0) }
    var selecting by remember { mutableStateOf(false) }
    var showPlayer by remember { mutableStateOf(false) }
    var showHidden by remember { mutableStateOf(false) }
    var showCovers by remember { mutableStateOf(false) }
    var menuSong by remember { mutableStateOf<Song?>(null) }
    var clipSong by remember { mutableStateOf<Song?>(null) }
    var editSong by remember { mutableStateOf<Song?>(null) }
    val songActions = remember { SongActions { menuSong = it } }

    // 接著上次的播放位置（不會自己開始播）
    LaunchedEffect(conn.controller, vm.scanned) {
        if (vm.scanned && conn.controller != null) conn.restoreIfNeeded(vm.songs)
    }

    LaunchedEffect(granted) {
        if (granted) vm.refresh(ctx)
    }
    LifecycleEventEffect(Lifecycle.Event.ON_RESUME) {
        granted = hasPerm()
        if (granted && vm.scanned) vm.refresh(ctx)
    }

    // 播放時每半秒更新一次進度
    LaunchedEffect(conn.isPlaying) {
        while (conn.isPlaying) {
            conn.refreshPosition()
            delay(500)
        }
    }

    // 換歌：記進「最近播放」，套用這首歌記住的速度（沒有就用最後手動調的速度）
    LaunchedEffect(conn.currentId) {
        val id = conn.currentId ?: return@LaunchedEffect
        vm.recordRecent(id)
        val x = vm.speeds[id]
        conn.applySpeed(if (x != null) x / 100f else conn.sessionSpeed)
        // 「播完這首就暫停」：換到下一首時暫停
        if (conn.sleepAfterTrack && conn.sleepTrackId != null && conn.sleepTrackId != id) {
            conn.pauseNow()
            conn.clearSleep()
        }
    }

    // 睡眠計時
    LaunchedEffect(conn.sleepEndMs) {
        val end = conn.sleepEndMs
        if (end > 0) {
            while (System.currentTimeMillis() < end && conn.sleepEndMs == end) delay(1000)
            if (conn.sleepEndMs == end) {
                conn.pauseNow()
                conn.clearSleep()
            }
        }
    }

    // 播滿一段時間才算聽過一次
    LaunchedEffect(conn.currentId) {
        val id = conn.currentId ?: return@LaunchedEffect
        var played = 0L
        while (true) {
            delay(1000)
            if (conn.isPlaying) {
                played += 1000
                val need = minOf(30_000L, (conn.durationMs * 8 / 10).coerceAtLeast(5_000L))
                if (played >= need) {
                    vm.addPlay(id)
                    break
                }
            }
        }
    }

    BackHandler(enabled = showPlayer && clipSong == null) { showPlayer = false }
    BackHandler(enabled = selecting && !showPlayer) { selecting = false }

    val ready = granted && vm.scanned && !vm.scanning && vm.onboarded
    val current = vm.songs.firstOrNull { it.id == conn.currentId }

    CompositionLocalProvider(LocalSongActions provides songActions) {
    Box(Modifier.fillMaxSize().background(p.bg)) {
        Box(
            Modifier
                .fillMaxSize()
                .systemBarsPadding()
                .imePadding(),
        ) {
            Column(Modifier.fillMaxSize()) {
                CreditBar(version)
                Box(Modifier.weight(1f).fillMaxWidth()) {
                    when {
                        !granted -> PermissionScreen(version) {
                            val perms = if (Build.VERSION.SDK_INT >= 33) {
                                arrayOf(audioPerm, Manifest.permission.POST_NOTIFICATIONS)
                            } else {
                                arrayOf(audioPerm)
                            }
                            permLauncher.launch(perms)
                        }

                        vm.scanning || !vm.scanned -> ScanningScreen(version)

                        !vm.onboarded -> ScanDoneScreen(vm = vm, version = version, onEnter = { vm.markOnboarded() })

                        else -> Column(Modifier.fillMaxSize()) {
                            Box(Modifier.weight(1f)) {
                                when (tab) {
                                    0 -> HomeScreen(
                                        vm = vm,
                                        conn = conn,
                                        sub = sub,
                                        onSub = { sub = it },
                                        selecting = selecting,
                                        onSelecting = { selecting = it },
                                        onDelete = onDelete,
                                    )

                                    1 -> ListsTab(vm, conn)

                                    else -> SettingsScreen(vm, { showCovers = true }, { showHidden = true })
                                }
                            }
                            if (!selecting) {
                                if (current != null) MiniPlayer(conn, current) { showPlayer = true }
                                BottomNav(tab) {
                                    tab = it
                                    selecting = false
                                }
                            }
                        }
                    }
                    if (showHidden && ready) HiddenScreen(vm) { showHidden = false }
                    if (showCovers && ready) CoversScreen(vm) { showCovers = false }
                    clipSong?.let { cs -> if (ready) ClipScreen(vm, conn, cs) { clipSong = null } }
                }
            }
        }
        if (showPlayer && ready) {
            PlayerScreen(vm, conn, version, onClose = { showPlayer = false }, onClip = { showPlayer = false; clipSong = it })
        }
        menuSong?.let { ms ->
            SongMenuSheet(ms, vm, conn, onClip = { clipSong = it }, onEdit = { editSong = it }) { menuSong = null }
        }
        editSong?.let { es ->
            EditSongDialog(es, onSave = { t, a, al -> onEdit(es, t, a, al); editSong = null }) { editSong = null }
        }
    }
    }
}

/** 清單：自動清單＋自己的清單 */
@Composable
private fun ListsTab(vm: LibraryViewModel, conn: PlayerConnection) {
    val p = LocalPal.current
    var detail by remember { mutableStateOf<Detail?>(null) }
    BackHandler(enabled = detail != null) { detail = null }
    val d = detail
    if (d != null) {
        DetailScreen(vm, conn, d) { detail = null }
    } else {
        Column(Modifier.fillMaxSize()) {
            Text("清單", style = SerifBold, color = p.text, fontSize = 26.sp, modifier = Modifier.padding(start = 20.dp, top = 12.dp))
            PlaylistsPane(vm) { detail = it }
        }
    }
}
