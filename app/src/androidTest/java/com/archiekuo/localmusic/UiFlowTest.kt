package com.archiekuo.localmusic

import android.Manifest
import android.content.ContentValues
import android.graphics.Bitmap
import android.provider.MediaStore
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.junit4.AndroidComposeTestRule
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.hasSetTextAction
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.onAllNodesWithContentDescription
import androidx.compose.ui.test.performTextReplacement
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onFirst
import androidx.compose.ui.test.onLast
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onRoot
import androidx.compose.ui.test.printToLog
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performTouchInput
import androidx.compose.ui.test.center
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.test.performTextInput
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import androidx.test.rule.GrantPermissionRule
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.RuleChain
import org.junit.runner.RunWith
import java.io.File
import java.io.FileOutputStream

/**
 * 在模擬器上把 app 真的跑起來：掃描歌曲、播放、播放畫面、重複、清單、剪輯、歌詞、音效、A-B…
 * 每個重要畫面都截圖（存在 app 的 files/shots，CI 會收走）。
 */
@OptIn(ExperimentalTestApi::class)
@RunWith(AndroidJUnit4::class)
class UiFlowTest {

    private val grant = GrantPermissionRule.grant(
        Manifest.permission.READ_MEDIA_AUDIO,
        Manifest.permission.POST_NOTIFICATIONS,
    )
    private val compose = createAndroidComposeRule<MainActivity>()

    /** 在 app 開起來「之前」就把測試歌放進手機、清掉 app 資料 */
    private val seed = object : org.junit.rules.ExternalResource() {
        override fun before() {
            setup()
        }
    }

    /** 任何測試失敗時，馬上截圖並印出畫面上的字（這時候 app 還開著） */
    private val onFail = object : org.junit.rules.TestWatcher() {
        override fun failed(e: Throwable?, description: org.junit.runner.Description?) {
            try {
                shot("FAIL-" + (description?.methodName ?: "x"))
                compose.onRoot().printToLog("UITREE")
            } catch (_: Throwable) {
            }
        }
    }

    @get:Rule
    val chain: RuleChain = RuleChain.outerRule(grant).around(seed).around(compose).around(onFail)

    private val inst = InstrumentationRegistry.getInstrumentation()
    private val ctx = inst.targetContext

    companion object {
        private val inserted = ArrayList<android.net.Uri>()
        private var shotN = 0
    }

    private fun insertSong(file: File, title: String, mime: String, name: String) {
        val v = ContentValues().apply {
            put(MediaStore.Audio.Media.DISPLAY_NAME, name)
            put(MediaStore.Audio.Media.MIME_TYPE, mime)
            put(MediaStore.Audio.Media.RELATIVE_PATH, "Music/測試音樂")
            put(MediaStore.Audio.Media.TITLE, title)
            put(MediaStore.Audio.Media.ARTIST, "測試歌手")
            put(MediaStore.Audio.Media.ALBUM, "測試專輯")
            put(MediaStore.Audio.Media.IS_MUSIC, 1)
            put(MediaStore.Audio.Media.IS_PENDING, 1)
        }
        val r = ctx.contentResolver
        val uri = r.insert(MediaStore.Audio.Media.getContentUri(MediaStore.VOLUME_EXTERNAL_PRIMARY), v)!!
        r.openOutputStream(uri)!!.use { o -> file.inputStream().use { it.copyTo(o) } }
        r.update(uri, ContentValues().apply { put(MediaStore.Audio.Media.IS_PENDING, 0) }, null, null)
        inserted.add(uri)
    }

    fun setup() {
        // 重新開始：清掉 app 資料
        File(ctx.filesDir, "data.json").delete()
        Prefs.saveModes(ctx, false, 0)
        LayoutOrder.reset(ctx)
        if (inserted.isEmpty()) {
            val dir = ctx.cacheDir
            insertSong(TestAudio.makeMp3(File(dir, "a.mp3"), 0, 40_000), "ui_a", "audio/mpeg", "ui_a.mp3")
            insertSong(TestAudio.makeM4a(File(dir, "b.m4a"), 0, 40_000), "ui_b", "audio/mp4", "ui_b.m4a")
            insertSong(TestAudio.makeMp3(File(dir, "c.mp3"), 0, 40_000), "ui_c", "audio/mpeg", "ui_c.mp3")
        }
    }

    @After
    fun cleanup() {
        // 留著歌給下一個測試用，最後一個測試之後由 CI 丟棄模擬器
    }

    private fun shot(name: String) {
        compose.waitForIdle()
        Thread.sleep(400)
        val bmp = inst.uiAutomation.takeScreenshot() ?: return
        // 測試平台會把這個資料夾的檔案收回來（app 在測試結束後會被移除，所以不能存在 app 自己的資料夾）
        val outDir = InstrumentationRegistry.getArguments().getString("additionalTestOutputDir")
        val dir = (if (outDir != null) File(outDir) else File(ctx.filesDir, "shots")).also { it.mkdirs() }
        shotN++
        FileOutputStream(File(dir, "%02d-%s.png".format(shotN, name))).use { bmp.compress(Bitmap.CompressFormat.PNG, 90, it) }
    }

    private fun AndroidComposeTestRule<*, *>.has(text: String) = onAllNodesWithText(text).fetchSemanticsNodes().isNotEmpty()

    private fun waitText(text: String, ms: Long = 20_000) {
        compose.waitUntil(ms) { compose.has(text) }
    }

    /** 字句裡有這段就算（例如「起點 A：0:01.2 …」） */
    private fun waitContains(text: String, ms: Long = 20_000) {
        compose.waitUntil(ms) { compose.onAllNodesWithText(text, substring = true).fetchSemanticsNodes().isNotEmpty() }
    }

    private fun clickText(text: String) {
        waitText(text)
        compose.onAllNodesWithText(text).onFirst().performClick()
    }

    private fun clickDesc(desc: String) {
        compose.waitUntil(15_000) { compose.onAllNodesWithContentDescription(desc).fetchSemanticsNodes().isNotEmpty() }
        // 播放畫面蓋在迷你播放條上面：同名的按鈕要點最上層（最後一個）
        compose.onAllNodesWithContentDescription(desc).onLast().performClick()
    }

    /** 過掃描、按「開始聽歌」，等歌曲出現 */
    private fun enterApp() {
        try {
            compose.waitUntil(40_000) { compose.has("開始聽歌") || compose.has("ui_a") }
        } catch (e: Throwable) {
            shot("fail-enter")
            compose.onRoot().printToLog("UITREE")
            throw e
        }
        if (compose.has("開始聽歌")) {
            shot("scan-done")
            compose.onNodeWithText("開始聽歌").performClick()
        }
        waitText("ui_a")
    }

    private fun openPlayer() {
        clickText("ui_a")
        compose.waitUntil(15_000) { compose.onAllNodesWithContentDescription("暫停").fetchSemanticsNodes().isNotEmpty() }
        compose.onNodeWithTag("mini").performClick()
        waitText("歌詞")
    }

    @Test
    fun a_songsListAndPlay() {
        enterApp()
        assertTrue(compose.has("ui_b") && compose.has("ui_c"))
        shot("songs")
        clickText("ui_a")
        compose.waitUntil(15_000) { compose.onAllNodesWithContentDescription("暫停").fetchSemanticsNodes().isNotEmpty() }
        // 播放服務會把佇列存起來（接著播用）
        compose.waitUntil(15_000) { Prefs.loadResume(ctx) != null }
        val r = Prefs.loadResume(ctx)!!
        assertTrue("佇列至少有 3 首，實際 ${r.ids.size}", r.ids.size >= 3)
        shot("playing-mini")
    }

    @Test
    fun b_playerScreenAndRepeatModes() {
        enterApp()
        openPlayer()
        shot("player")
        waitText("不重複")
        clickDesc("重複播放")
        waitText("全部重複")
        clickDesc("重複播放")
        waitText("單曲重複")
        shot("player-repeat-one")
        clickDesc("重複播放")
        waitText("不重複")
        clickDesc("隨機播放")
        waitText("亂數播放")
        clickDesc("隨機播放")
    }

    @Test
    fun c_abRepeatSheet() {
        enterApp()
        openPlayer()
        clickText("A-B 重複")
        waitText("還沒設定")
        compose.onNodeWithText("設 A（從現在這裡）").performClick()
        waitContains("起點 A")
        Thread.sleep(1500)
        compose.onNodeWithText("設 B（到現在這裡）").performClick()
        waitContains("正在重複")
        shot("ab")
        compose.onNodeWithText("取消重複").performClick()
        waitText("還沒設定")
    }

    @Test
    fun d_fxSheetSavesSettings() {
        enterApp()
        openPlayer()
        clickText("音效")
        waitText("音色")
        clickText("低音加強")
        compose.waitUntil(5_000) { Prefs.eqPreset(ctx) == 2 }
        clickText("更大")
        compose.waitUntil(5_000) { Prefs.gainDb(ctx) == 6 }
        shot("fx")
        clickText("標準")
        clickText("關")
        compose.waitUntil(5_000) { Prefs.eqPreset(ctx) == 0 && Prefs.gainDb(ctx) == 0 }
    }

    @Test
    fun e_lyricsSheetOpens() {
        enterApp()
        openPlayer()
        clickText("歌詞")
        // 有網路就會去找（可能找不到），沒網路會說明；三種結果都算正常
        compose.waitUntil(30_000) {
            compose.has("未知") ||
                compose.has("重新搜尋")
        }
        shot("lyrics")
    }

    @Test
    fun f_newListFromPlus_emptyNameAndChips() {
        enterApp()
        // 「＋」沒有文字，用歌曲頁上方清單列的圖示：點最後一個 chip 區的加號
        compose.onNodeWithTag("addList").performClick()
        waitText("新增清單")
        waitText("點下面的名字，或在這裡打字")
        shot("new-list")
        // 沒填名字時，建立鈕不能按（沒有預設名）
        clickText("早晨")
        compose.onAllNodesWithText("建立清單").onFirst().performClick()
        compose.waitUntil(10_000) { !compose.has("點下面的名字，或在這裡打字") && compose.has("早晨") }
        shot("list-created")
    }

    @Test
    fun g_songMenuQueueAndNext() {
        enterApp()
        clickText("ui_a")
        compose.waitUntil(15_000) { compose.onAllNodesWithContentDescription("暫停").fetchSemanticsNodes().isNotEmpty() }
        // 打開「ui_c」那列的 ⋯（第三列）
        compose.onAllNodesWithContentDescription("更多")[2].performClick()
        waitText("下一首播放")
        shot("song-menu")
        compose.onNodeWithText("下一首播放").performClick()
        compose.onNodeWithTag("mini").performClick()
        clickText("接下來")
        waitText("ui_c")
        shot("queue")
    }

    @Test
    fun h_clipFromMenu_savesMp3() {
        enterApp()
        compose.onAllNodesWithContentDescription("更多")[1].performClick() // ui_b（m4a）
        clickText("剪成 mp3")
        waitText("剪成 mp3")
        // 等音波分析完（提示字消失）
        compose.waitUntil(40_000) { !compose.has("分析聲音中…") }
        shot("clip-screen")
        compose.onAllNodesWithText("＋1秒").onFirst().performClick() // 開頭 +1 秒（開頭、結尾各一組，點第一組）
        compose.onAllNodesWithText("存成 mp3").onFirst().performClick()
        compose.waitUntil(60_000) { compose.has("已存好") || compose.has("剪輯失敗") }
        assertTrue("剪輯應該成功", compose.has("已存好"))
        shot("clip-done")
        // 檔案真的在媒體庫裡，而且是 mp3
        val c = ctx.contentResolver.query(
            MediaStore.Audio.Media.EXTERNAL_CONTENT_URI,
            arrayOf(MediaStore.Audio.Media.DISPLAY_NAME, MediaStore.Audio.Media.MIME_TYPE, MediaStore.Audio.Media.DURATION),
            "${MediaStore.Audio.Media.DISPLAY_NAME} LIKE ?", arrayOf("ui_b 剪輯%.mp3"), null,
        )
        c!!.use {
            assertTrue("媒體庫找不到剪好的檔", it.moveToFirst())
            assertEquals("audio/mpeg", it.getString(1))
            val d = it.getLong(2)
            assertTrue("長度 $d 應該約 39 秒", d in 38_000..40_500)
        }
    }

    @Test
    fun i_editDialogOpens() {
        enterApp()
        compose.onAllNodesWithContentDescription("更多")[0].performClick()
        clickText("修改歌名／歌手／專輯")
        waitText("修改歌曲資料")
        shot("edit")
        compose.onNode(hasSetTextAction() and hasText("ui_a")).performTextReplacement("改過的歌名")
        compose.onNodeWithText("儲存").performClick()
        compose.waitUntil(10_000) { !compose.has("修改歌曲資料") && compose.has("改過的歌名") }
        shot("edit-done")
    }

    @Test
    fun j_dragTabsToReorder() {
        enterApp()
        shot("tabs-before")
        val c1 = compose.onAllNodesWithText("專輯").onFirst().fetchSemanticsNode().boundsInRoot.center
        val c2 = compose.onAllNodesWithText("演出者").onFirst().fetchSemanticsNode().boundsInRoot.center
        val dx = c1.x - c2.x - 12f
        compose.onAllNodesWithText("演出者").onFirst().performTouchInput {
            down(center)
            // 真人的手指按著會小幅抖動
            advanceEventTime(120); moveBy(Offset(5f, 3f))
            advanceEventTime(120); moveBy(Offset(-6f, 4f))
            advanceEventTime(120); moveBy(Offset(4f, -5f))
            advanceEventTime(700)
            moveBy(Offset(dx / 3, 0f))
            advanceEventTime(100)
            moveBy(Offset(dx / 3, 0f))
            advanceEventTime(100)
            moveBy(Offset(dx / 3, 0f))
            advanceEventTime(100)
            up()
        }
        compose.waitUntil(5_000) { LayoutOrder.tabs?.firstOrNull() != null }
        val t = LayoutOrder.tabs!!
        assertTrue("演出者(2) 應排在 專輯(1) 前面，實際 $t", t.indexOf("2") < t.indexOf("1"))
        shot("tabs-after")
        // 點「演出者」仍然能切過去
        compose.onAllNodesWithText("演出者").onFirst().performClick()
        shot("tabs-artist")
    }

    @Test
    fun k_creditNextToTitle() {
        enterApp()
        val title = compose.onAllNodesWithText("手機音樂").onFirst().fetchSemanticsNode().boundsInRoot
        val credit = compose.onAllNodesWithText("作者：ArchieKUO", substring = true).onFirst().fetchSemanticsNode().boundsInRoot
        assertTrue("作者字要在『手機音樂』後面", credit.left >= title.right - 2f)
        assertTrue("作者字要和標題同一排", Math.abs(credit.center.y - title.center.y) < title.height)
        assertTrue("版本是 3.2", compose.onAllNodesWithText("v3.2", substring = true).fetchSemanticsNodes().isNotEmpty())
        shot("credit")
    }

    @Test
    fun l_settingsArrowsReorder() {
        enterApp()
        clickText("設定")
        waitText("上面兩排的順序")
        compose.onNodeWithText("調整").performClick()
        waitText("分頁那一排")
        shot("order-panel")
        compose.onNodeWithContentDescription("分頁 上移 演出者").performClick()
        compose.waitUntil(5_000) { LayoutOrder.tabs?.isNotEmpty() == true }
        val t = LayoutOrder.tabs!!
        assertTrue("演出者(2) 應排在 專輯(1) 前面，實際 $t", t.indexOf("2") < t.indexOf("1"))
        shot("order-panel-after")
        compose.onNodeWithText("恢復原位").performClick()
        compose.waitUntil(5_000) { LayoutOrder.tabs?.isEmpty() == true }
    }

    @Test
    fun m_folderListSelectAndDeleteConfirm() {
        enterApp()
        clickText("資料夾")
        waitText("選取")
        compose.onAllNodesWithText("選取").onFirst().performClick()
        waitText("全選")
        compose.onAllNodesWithText("全選").onFirst().performClick()
        waitContains("已選")
        shot("folders-selected")
        clickText("加入清單")
        waitContains("加入")
        clickText("加入清單")
        clickText("刪除")
        waitContains("會從手機刪掉檔案")
        shot("folders-delete-confirm")
        compose.onAllNodesWithText("取消").onLast().performClick()
        assertTrue("取消後歌還在", vm_hasSongs())
    }

    @Test
    fun n_folderInsideSelectAllAndDeleteConfirm() {
        enterApp()
        clickText("資料夾")
        clickText("測試音樂")
        waitText("全選")
        compose.onAllNodesWithText("全選").onFirst().performClick()
        waitContains("已選 3 首")
        shot("folder-open-selected")
        clickText("刪除")
        waitContains("會從手機刪掉檔案")
        shot("folder-open-delete-confirm")
        compose.onAllNodesWithText("取消").onLast().performClick()
        assertTrue("取消後歌還在", vm_hasSongs())
    }

    private fun vm_hasSongs(): Boolean {
        val c = ctx.contentResolver.query(
            MediaStore.Audio.Media.EXTERNAL_CONTENT_URI, arrayOf(MediaStore.Audio.Media._ID),
            "${MediaStore.Audio.Media.DISPLAY_NAME} LIKE ?", arrayOf("ui_%"), null,
        )
        return c!!.use { it.count >= 3 }
    }
}
