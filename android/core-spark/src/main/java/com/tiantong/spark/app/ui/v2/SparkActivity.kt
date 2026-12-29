package com.tiantong.spark.app.ui.v2

import com.tiantong.spark.core.TimeFmt

import android.app.Activity
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.os.Build
import android.os.Bundle
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.widget.FrameLayout
import android.widget.LinearLayout
import com.tiantong.spark.app.ui.v2.comp.tip
import com.tiantong.spark.app.alarm.DailyAlarm
import com.tiantong.spark.host.bridge.ModuleIdentity
import com.tiantong.spark.app.provider.ConfigContract
import com.tiantong.spark.R
import com.tiantong.spark.app.ui.v2.comp.AppBar
import com.tiantong.spark.app.ui.v2.comp.badge
import com.tiantong.spark.app.ui.v2.comp.divider
import com.tiantong.spark.app.ui.v2.comp.gradient
import com.tiantong.spark.app.ui.v2.comp.pad
import com.tiantong.spark.app.ui.v2.comp.paper
import com.tiantong.spark.app.ui.v2.comp.tileIcon
import com.tiantong.spark.app.ui.v2.comp.lineIcon
import com.tiantong.spark.app.ui.v2.comp.MATCH
import com.tiantong.spark.app.ui.v2.comp.WRAP
import com.tiantong.spark.app.ui.v2.comp.column
import com.tiantong.spark.app.ui.v2.comp.dp
import com.tiantong.spark.app.ui.v2.comp.lp
import com.tiantong.spark.app.ui.v2.comp.row
import com.tiantong.spark.app.ui.v2.comp.shape
import com.tiantong.spark.app.ui.v2.comp.text
import com.tiantong.spark.app.ui.v2.comp.textAction
import com.tiantong.spark.app.ui.v2.screen.showHostLog
import com.tiantong.spark.app.ui.v2.nav.Page
import com.tiantong.spark.app.ui.v2.nav.PageFactoryRegistry
import com.tiantong.spark.app.ui.v2.nav.PageView
import com.tiantong.spark.app.ui.v2.nav.PetPage
import com.tiantong.spark.app.ui.v2.nav.Shell
import com.tiantong.spark.app.ui.v2.screen.DocsScreen
import com.tiantong.spark.app.ui.v2.screen.HomeScreen
import com.tiantong.spark.app.ui.v2.screen.SettingsScreen
import com.tiantong.spark.app.ui.v2.screen.TemplatesScreen
import com.tiantong.spark.app.ui.v2.screen.ToolsScreen
import com.tiantong.spark.app.ui.v2.screen.DebugScreen
import com.tiantong.spark.app.ui.v2.screen.RelationScreen
import com.tiantong.spark.app.ui.v2.screen.MediaScreen
import com.tiantong.spark.app.media.MediaRecordStore
import com.tiantong.spark.app.relation.RelationDiffEngine
import com.tiantong.spark.app.relation.RelationSnapshotStore
import com.tiantong.spark.app.ui.v2.sheet.SupportSheet
import com.tiantong.spark.app.ui.v2.sheet.BatchSheet
import com.tiantong.spark.app.ui.v2.sheet.EditorSheet
import com.tiantong.spark.app.ui.v2.state.AppState
import com.tiantong.spark.app.ui.v2.theme.Tokens
import com.tiantong.spark.core.SelfCheck

class SparkActivity : Activity(), Shell {

    override val activity: Activity get() = this
    override val context: Context get() = this
    override val state: AppState by lazy { AppState(this) }

    private lateinit var appBar: AppBar
    private lateinit var content: FrameLayout
    private lateinit var appBarDivider: View
    private lateinit var drawerPane: android.widget.ScrollView
    private lateinit var drawer: LinearLayout
    private lateinit var shellColumn: LinearLayout
    private lateinit var scrim: View
    private lateinit var bottom: LinearLayout

    private var current: Page = Page.HOME
    private val pages = mutableMapOf<Page, PageView>()
    private var drawerOpen = false

    private val sendDoneReceiver = object : BroadcastReceiver() {
        override fun onReceive(context: Context?, intent: Intent?) {
            val summary = intent?.getStringExtra(ConfigContract.EXTRA_SUMMARY).orEmpty()
            if (summary.isNotBlank()) {
                this@SparkActivity.tip(summary, long = true)
                rebuild()
            }
        }
    }

    private var lastRosterRequest = 0L
    private val rosterTimeout = Runnable {
        updateRosterMessage("未收到同步结果，显示本地名单")
    }

    private fun updateRosterMessage(message: String?, pending: Boolean = false) {
        content.removeCallbacks(rosterTimeout)
        state.rosterMessage = message
        (pages[Page.ROSTER] as? HomeScreen)?.showSyncStatus()
        if (pending) content.postDelayed(rosterTimeout, 40_000L)
    }

    private val snapshotReceiver = object : BroadcastReceiver() {
        override fun onReceive(context: Context?, intent: Intent?) {
            val status = intent?.getStringExtra(ConfigContract.EXTRA_SYNC_STATUS)
            val failed = intent?.getBooleanExtra(ConfigContract.EXTRA_SYNC_FAILED, false) == true
            updateRosterMessage(status, pending = status != null && !failed)
            if (status == null) rebuild()
            if (failed && current == Page.HOME) this@SparkActivity.tip(status.orEmpty())
        }
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        ConfigContract.install(packageName)
        Page.toolsVisible = runCatching {
            packageManager.getApplicationInfo(packageName, android.content.pm.PackageManager.GET_META_DATA)
                .metaData?.getBoolean("spark.bridge", false) == true
        }.getOrDefault(false)
        enterEdgeToEdge()
        SelfCheck.runOnce(this)
        setContentView(buildRoot())
        state.reload()

        if (com.tiantong.spark.app.alarm.WakeSession.current == null) {
            runCatching { com.tiantong.spark.app.alarm.VolumeGuard.restore(this) }
        }
        DailyAlarm.sync(this, state.config)
    }

    override fun onActivityResult(requestCode: Int, resultCode: Int, data: Intent?) {
        super.onActivityResult(requestCode, resultCode, data)
        if (requestCode == SupportSheet.SAVE_DOCUMENT && resultCode == RESULT_OK) {
            data?.data?.let { SupportSheet.save(this, it) }
        }
    }

    override fun onResume() {
        super.onResume()
        register(sendDoneReceiver, ConfigContract.ACTION_SEND_DONE)
        register(snapshotReceiver, ConfigContract.ACTION_SNAPSHOT_UPDATED)
        state.rosterMessage = null
        if (pages.isEmpty()) go(Page.HOME) else rebuild()
        refreshRosterIfStale()
    }

    override fun onPause() {
        content.removeCallbacks(rosterTimeout)
        runCatching {
            unregisterReceiver(sendDoneReceiver)
            unregisterReceiver(snapshotReceiver)
        }
        super.onPause()
    }

    @Suppress("DEPRECATION")
    private fun register(receiver: BroadcastReceiver, action: String) {
        val filter = IntentFilter(action)
        if (Build.VERSION.SDK_INT >= 33) {

            registerReceiver(receiver, filter, Context.RECEIVER_EXPORTED)
        } else {
            registerReceiver(receiver, filter)
        }
    }

    private fun buildRoot(): View {
        val root = FrameLayout(this)
        root.setBackgroundColor(Tokens.BG)

        val shellColumn = column()
        shellColumn.setBackgroundColor(Tokens.BG)

        shellColumn.setPadding(0, 0, 0, 0)
        appBar = AppBar(this)
        shellColumn.addView(appBar, LinearLayout.LayoutParams(MATCH, WRAP))
        appBarDivider = View(this).apply {
            setBackgroundColor(Tokens.LINE)
            alpha = 0f
        }
        shellColumn.addView(appBarDivider, lp(MATCH, 1, left = 16, right = 16))

        content = FrameLayout(this)
        val inset = dp(if (resources.configuration.screenWidthDp < 360) 12 else 16)
        content.setPadding(inset, 0, inset, 0)
        content.clipToPadding = false
        shellColumn.addView(content, LinearLayout.LayoutParams(MATCH, 0, 1f))
        bottom = row().apply { setBackgroundColor(Tokens.SURFACE) }
        shellColumn.addView(View(this).apply { setBackgroundColor(Tokens.LINE) }, lp(MATCH, 1))
        shellColumn.addView(bottom, lp(MATCH, 64))
        root.addView(shellColumn, FrameLayout.LayoutParams(MATCH, MATCH))
        this.shellColumn = shellColumn
        applyInsets(root)

        scrim = View(this).apply {
            setBackgroundColor(0x6B0C0E14)
            alpha = 0f
            visibility = View.GONE
            setOnClickListener { closeDrawer() }
        }
        root.addView(scrim, FrameLayout.LayoutParams(MATCH, MATCH))

        drawer = column().apply {
            setPadding(dp(14), dp(18), dp(14), dp(12))
        }
        val drawerWidth = minOf(dp(318), (resources.displayMetrics.widthPixels * 0.88f).toInt())
        drawerPane = android.widget.ScrollView(this).apply {
            isFillViewport = true
            isVerticalScrollBarEnabled = false
            background = shape(Tokens.BG, 0).apply {
                val radius = dp(28).toFloat()
                cornerRadii = floatArrayOf(0f, 0f, radius, radius, radius, radius, 0f, 0f)
            }
            outlineProvider = object : android.view.ViewOutlineProvider() {
                override fun getOutline(view: View, outline: android.graphics.Outline) {
                    val radius = dp(28)
                    outline.setRoundRect(-radius, 0, view.width, view.height, radius.toFloat())
                }
            }
            clipToOutline = true
            addView(drawer)
            visibility = View.GONE
        }
        root.addView(drawerPane, FrameLayout.LayoutParams(drawerWidth, MATCH).apply { gravity = Gravity.START })
        root.requestApplyInsets()
        return root
    }

    private fun enterEdgeToEdge() {
        runCatching {
            if (Build.VERSION.SDK_INT >= 30) {
                window.setDecorFitsSystemWindows(false)
            } else {
                @Suppress("DEPRECATION")
                window.decorView.systemUiVisibility =
                    window.decorView.systemUiVisibility or
                        View.SYSTEM_UI_FLAG_LAYOUT_STABLE or
                        View.SYSTEM_UI_FLAG_LAYOUT_FULLSCREEN or
                        View.SYSTEM_UI_FLAG_LAYOUT_HIDE_NAVIGATION
            }
            @Suppress("DEPRECATION")
            window.statusBarColor = Tokens.BG
            @Suppress("DEPRECATION")
            window.navigationBarColor = Tokens.BG

            @Suppress("DEPRECATION")
            window.decorView.systemUiVisibility =
                View.SYSTEM_UI_FLAG_LIGHT_STATUS_BAR or View.SYSTEM_UI_FLAG_LIGHT_NAVIGATION_BAR
            if (android.os.Build.VERSION.SDK_INT >= 30) {
                window.insetsController?.setSystemBarsAppearance(
                    android.view.WindowInsetsController.APPEARANCE_LIGHT_STATUS_BARS or
                        android.view.WindowInsetsController.APPEARANCE_LIGHT_NAVIGATION_BARS,
                    android.view.WindowInsetsController.APPEARANCE_LIGHT_STATUS_BARS or
                        android.view.WindowInsetsController.APPEARANCE_LIGHT_NAVIGATION_BARS,
                )
            } else {
                @Suppress("DEPRECATION")
                window.decorView.systemUiVisibility = View.SYSTEM_UI_FLAG_LIGHT_STATUS_BAR
            }
        }
    }

    private fun applyInsets(root: View) {
        root.setOnApplyWindowInsetsListener { v, insets ->
            runCatching {
                if (Build.VERSION.SDK_INT >= 30) {
                    val bars =
                        insets.getInsets(
                            android.view.WindowInsets.Type.systemBars() or
                                android.view.WindowInsets.Type.displayCutout(),
                        )
                    v.setPadding(bars.left, bars.top, bars.right, bars.bottom)
                } else {
                    v.setPadding(
                        insets.getSystemWindowInsetLeft(),
                        insets.getSystemWindowInsetTop(),
                        insets.getSystemWindowInsetRight(),
                        insets.getSystemWindowInsetBottom(),
                    )
                }
            }
            insets
        }
    }

    private fun renderHeader() {
        val primary = current == Page.HOME || current == Page.TEMPLATES || current == Page.SETTINGS
        appBar.title(current.label, if (primary) null else ({ go(Page.HOME) }),
            if (current == Page.HOME) state.hostOnline() else null)
        when (current) {
            Page.HOME -> {
                appBar.action(R.drawable.line_refresh, "刷新") { refreshFromHost() }
                appBar.action(R.drawable.line_history, "运行日志") { SettingsScreen(this).showHostLog() }
                appBar.action(R.drawable.line_graph, "今日统计") { (pages[Page.HOME] as HomeScreen).statistics(state.boardStats()) }
            }
            Page.ROSTER -> appBar.addView(textAction(if (state.batch) "完成" else "多选", Tokens.ACCENT_INK) {
                if (state.batch) state.endBatch() else state.batch = true
                rebuild()
            }.apply {
                background = shape(Tokens.ACCENT_SOFT, 11)
                gravity = Gravity.CENTER
                setPadding(dp(11), 0, dp(11), 0)
            }, lp(WRAP, 34, right = 5))
            Page.TEMPLATES -> appBar.addView(row().apply {
                background = shape(Tokens.ACCENT, 11)
                gravity = Gravity.CENTER
                addView(lineIcon(R.drawable.line_plus, Tokens.ON_ACCENT), lp(16, 16, right = 3))
                addView(text("新建", 13f, Tokens.ON_ACCENT, bold = true))
                setOnClickListener { openEditor(templateId = "") }
            }, lp(68, 34, right = 5))
            Page.PET -> {
                val data = runCatching { org.json.JSONObject(state.config.petStateJson) }.getOrNull()
                val count = data?.optJSONArray("pets")?.length() ?: 0
                val updated = data?.optLong("updatedAt") ?: 0
                val time = if (updated > 0) TimeFmt.fmt("MM-dd HH:mm", java.util.Date(updated)) else "待同步"
                appBar.addView(text("$count 只 · $time", 11.5f, Tokens.INK_DIM))
                appBar.action(R.drawable.line_refresh, "刷新精灵和赚火星") { (pages[Page.PET] as PetPage).refreshPets() }
            }
            Page.SETTINGS -> appBar.action(R.drawable.line_search, "搜索设置") { (pages[Page.SETTINGS] as SettingsScreen).search() }
            else -> Unit
        }
        appBar.action(R.drawable.line_menu, "全部功能") { toggleDrawer() }
    }

    private fun renderBottom() {
        bottom.removeAllViews()
        val batch = current == Page.ROSTER && state.batch
        bottom.setPadding(dp(12), dp(if (batch) 10 else 7), dp(12), dp(if (batch) 10 else 9))
        if (batch) {
            val selection = state.rosterSelection()
            val ids = selection.picked
            fun action(label: String, weight: Float, enabled: Boolean, primary: Boolean = false, onTap: () -> Unit) {
                bottom.addView(text(label, 12.5f, if (primary) Tokens.ON_ACCENT else Tokens.INK, bold = primary).apply {
                    gravity = Gravity.CENTER
                    background = shape(if (primary) Tokens.ACCENT else Tokens.SURFACE_SUNK, 11)
                    if (enabled) setOnClickListener { onTap() } else alpha = 0.4f
                    isEnabled = enabled
                }, lp(0, MATCH, weight, left = if (bottom.childCount == 0) 0 else 8))
            }
            action(if (selection.allPicked) "取消全选" else "全选结果", 1f, selection.hasRows) {
                state.togglePickGroup()
                rebuild()
            }
            action("套模板", 1f, ids.isNotEmpty()) { BatchSheet.assign(this, ids) }
            action("预览发送 (${ids.size})", 1.5f, ids.isNotEmpty(), primary = true) {
                BatchSheet.review(this, ids, pendingOnly = false)
            }
            return
        }
        val last = if (PageFactoryRegistry.isRegistered(Page.PET)) Page.PET to "精灵" else Page.DOCS to "手册"
        for ((page, label) in listOf(Page.HOME to "今天", Page.TEMPLATES to "模板", Page.SETTINGS to "设置", last)) {
            val active = page == current || (current == Page.ROSTER && page == Page.HOME)
            val color = if (active) Tokens.ACCENT else Tokens.INK_DIM
            val symbol = page.glyph
            bottom.addView(column().apply {
                gravity = Gravity.CENTER
                contentDescription = label
                addView(lineIcon(symbol, color), lp(21, 21))
                addView(text(label, 11f, color, bold = active).apply {
                    importantForAccessibility = View.IMPORTANT_FOR_ACCESSIBILITY_NO
                }, lp(WRAP, WRAP, top = 3))
                isSelected = active
                setOnClickListener { go(page) }
            }, lp(0, MATCH, 1f, left = if (bottom.childCount == 0) 0 else 8))
        }
    }

    private fun renderDrawer() {
        if (!::drawer.isInitialized) return
        drawer.removeAllViews()
        val online = state.hostOnline()
        drawer.addView(row().apply {
            addView(text(ModuleIdentity.displayName(this@SparkActivity), 18f, Tokens.INK, true), lp(0, WRAP, 1f))
            addView(badge(if (Page.toolsVisible) "Full" else "Lite", Tokens.ACCENT_INK, Tokens.ACCENT_SOFT))
        }, lp(MATCH, WRAP, left = 7, top = 3, right = 7))
        drawer.addView(row().apply {
            val color = if (online) Tokens.MINT else Tokens.INK_DIM
            addView(View(context).apply { background = shape(color, Tokens.R_PILL) }, lp(6, 6, right = 6))
            addView(text(if (online) "抖音在线" else "抖音离线", 11.5f, color, true))
            addView(text(versionLine(), 11.5f, Tokens.INK_DIM).apply {
                gravity = Gravity.END
            }, lp(0, WRAP, 1f, left = 6))
        }, lp(MATCH, WRAP, left = 7, top = 6, right = 7))
        drawer.addView(row().apply {
            background = gradient(0xFFFFECD6.toInt(), 0xFFFFCA90.toInt(), 17)
            addView(column().apply {
                addView(text("今日待发", 12f, Tokens.BANNER_SUB))
                addView(row().apply {
                    gravity = Gravity.BOTTOM
                    addView(text(state.todoCount().toString(), 28f, Tokens.BANNER_INK, true))
                    addView(text("个会话", 12f, Tokens.BANNER_SUB), lp(WRAP, WRAP, left = 4, bottom = 5))
                })
            }, lp(0, WRAP, 0.56f, left = 17, top = 13, bottom = 13))
            addView(android.widget.ImageView(context).apply {
                setImageResource(R.drawable.spark_mascot)
                importantForAccessibility = View.IMPORTANT_FOR_ACCESSIBILITY_NO
            }, lp(0, 81, 0.44f))
        }, lp(MATCH, WRAP, top = 18))
        drawer.addView(column().apply {
            paper(18)
            pad(6)
            Page.main.forEach { page -> addView(drawerRow(page)) }
        }, lp(MATCH, WRAP, top = 10))
        drawer.addView(divider(), lp(MATCH, 1, top = 10))
        drawer.addView(drawerRow(Page.DOCS), lp(MATCH, WRAP, left = 6, top = 9, right = 6))
        drawer.addView(View(this), lp(MATCH, 0, 1f))
        drawer.addView(text("Apache-2.0 · 见 LICENSE", 11f, Tokens.INK_DIM).apply {
            gravity = Gravity.CENTER
        }, lp(MATCH, WRAP, top = 16, bottom = 6))
    }

    private fun drawerRow(page: Page): LinearLayout =
        row().apply {
            val active = page == current
            isSelected = active
            setPadding(dp(11), dp(8), dp(11), dp(8))
            if (active) background = shape(Tokens.ACCENT_SOFT, Tokens.R_MD)
            val tone = when (page) {
                Page.TEMPLATES, Page.TOOLS -> 1
                Page.ROSTER, Page.RELATION -> 2
                Page.SETTINGS, Page.DEBUG -> 3
                Page.PET, Page.DOCS -> 4
                else -> 0
            }
            val glyph = when (page) {
                Page.MEDIA -> R.drawable.line_video
                Page.DEBUG -> R.drawable.line_terminal
                else -> page.glyph
            }
            addView(tileIcon(glyph, tone, inset = 6), lp(30, 30, right = 11))
            addView(text(page.drawerLabel, 14f, if (active) Tokens.ACCENT_INK else Tokens.INK, true), lp(0, WRAP, 1f))
            val count = countOf(page)
            if (count > 0) addView(text("$count", 11.5f, if (active) Tokens.ACCENT_INK else Tokens.INK_DIM),
                lp(WRAP, WRAP, left = 6))
            setOnClickListener {
                if (page == Page.ROSTER) state.openRoster()
                go(page)
            }
        }

    private fun countOf(page: Page): Int = when (page) {
        Page.HOME -> state.todoCount()
        Page.TOOLS -> ToolsScreen.toolCount(this)
        Page.ROSTER -> state.visible().count { it.currentSpark }
        Page.TEMPLATES -> state.config.groups.size
        Page.PET -> runCatching {
            org.json.JSONObject(state.config.petStateJson).optJSONArray("pets")?.length() ?: 0
        }.getOrDefault(0)
        Page.RELATION -> relationChangeCount()
        Page.MEDIA -> MediaRecordStore.load(this).size
        else -> 0
    }

    private fun relationChangeCount(): Int =
        runCatching {
            val list = RelationSnapshotStore.load(this).filter { it.complete }.sortedBy { it.date }
            if (list.size < 2) {
                0
            } else {
                val diff = RelationDiffEngine.diff(list[list.size - 1], list[list.size - 2])
                diff.newFollowing.size + diff.lostFollowing.size +
                    diff.newFollowers.size + diff.lostFollowers.size
            }
        }.getOrDefault(0)

    private fun tintSystemBars(color: Int) {
        runCatching {
            @Suppress("DEPRECATION")
            window.statusBarColor = color
            @Suppress("DEPRECATION")
            window.navigationBarColor = color
        }
    }

    private fun toggleDrawer() {
        if (drawerOpen) closeDrawer() else openDrawer()
    }

    private fun openDrawer() {
        drawerOpen = true

        tintSystemBars(Tokens.SURFACE)
        renderDrawer()
        drawerPane.visibility = View.VISIBLE
        drawerPane.animate().cancel()
        scrim.animate().cancel()
        drawerPane.translationX = -drawerPane.layoutParams.width.toFloat()
        scrim.visibility = View.VISIBLE
        drawerPane.animate().translationX(0f).setDuration(190).start()
        scrim.animate().alpha(1f).setDuration(190).start()
    }

    private fun closeDrawer() {
        if (!drawerOpen) return
        drawerOpen = false
        drawerPane.animate().translationX(-drawerPane.width.toFloat()).setDuration(160).start()
        scrim.animate().alpha(0f).setDuration(160).withEndAction {
            drawerPane.visibility = View.GONE
            scrim.visibility = View.GONE
            tintSystemBars(Tokens.BG)
        }.start()
    }

    override fun onBackPressed() {
        if (drawerOpen) {
            closeDrawer()
        } else if (current == Page.ROSTER && state.batch) {
            state.endBatch()
            rebuild()
        } else if (current != Page.HOME) {
            go(Page.HOME)
        } else {
            @Suppress("DEPRECATION")
            super.onBackPressed()
        }
    }

    override fun go(page: Page) {
        if (page != Page.ROSTER) state.endBatch()
        current = page
        content.removeAllViews()
        val view = pages.getOrPut(page) { create(page) }
        val body = view.root()

        (body.parent as? android.view.ViewGroup)?.removeView(body)
        val scroller = android.widget.ScrollView(this).apply {
            isFillViewport = true
            clipToPadding = false
            overScrollMode = View.OVER_SCROLL_IF_CONTENT_SCROLLS
            setPadding(0, 0, 0, dp(26))
            isVerticalScrollBarEnabled = false
            addView(body, FrameLayout.LayoutParams(MATCH, WRAP))
        }

        scroller.setOnScrollChangeListener { _, _, scrollY, _, _ ->
            appBarDivider.alpha = if (scrollY > dp(2)) 1f else 0f
            if (page == Page.ROSTER) (view as? HomeScreen)?.pinRosterControls(scrollY)
        }
        content.addView(scroller, FrameLayout.LayoutParams(MATCH, MATCH))
        view.refresh()
        if (page == Page.ROSTER) refreshRosterIfStale()
        closeDrawer()
        renderHeader()
        renderBottom()
    }

    private fun create(page: Page): PageView = when (page) {
        Page.HOME -> HomeScreen(this)
        Page.ROSTER -> HomeScreen(this, isRoster = true)
        Page.TEMPLATES -> TemplatesScreen(this)
        Page.SETTINGS -> SettingsScreen(this)
        Page.PET -> PageFactoryRegistry.create(Page.PET, this) ?: error("页面未注册：${page.name}")
        Page.TOOLS -> ToolsScreen(this)
        Page.DEBUG -> DebugScreen(this)
        Page.RELATION -> RelationScreen(this)
        Page.MEDIA -> MediaScreen(this)
        Page.DOCS -> DocsScreen(this)
    }

    override fun rebuild() {

        val keepY = (content.getChildAt(0) as? android.widget.ScrollView)?.scrollY ?: 0
        state.reload()
        pages[current]?.refresh()
        if (drawerOpen) renderDrawer()
        renderHeader()
        renderBottom()
        if (keepY > 0) {
            val sv = content.getChildAt(0) as? android.widget.ScrollView
            sv?.post { sv.scrollTo(0, keepY) }
        }
    }

    override fun openEditor(conversationId: String?, templateId: String?) {
        EditorSheet.open(this, conversationId = conversationId, templateId = templateId)
    }

    override fun sendNow(ids: List<String>) {
        if (ids.isEmpty()) {
            tip("先勾选要发的会话")
            return
        }
        sendBroadcast(
            Intent(ConfigContract.ACTION_SEND_NOW).setPackage("com.ss.android.ugc.aweme")
                .putExtra(ConfigContract.EXTRA_ROSTER_OWNER, state.config.roster.owner)
                .putStringArrayListExtra(ConfigContract.EXTRA_TARGETS, ArrayList(ids)),
        )
        tip("已请求发送 ${ids.size} 个，等抖音回结果…", long = true)
    }

    private fun refreshRosterIfStale() {
        if (current != Page.HOME && current != Page.ROSTER) return
        val now = System.currentTimeMillis()
        val last = state.config.roster.syncedAt
        if (now - lastRosterRequest in 0L until 60_000L) return
        if (last > 0 && now - last in 0L until 60_000L) return
        requestRoster()
    }

    private fun requestRoster() {
        lastRosterRequest = System.currentTimeMillis()
        updateRosterMessage("正在请求同步…", pending = true)
        sendBroadcast(Intent(ConfigContract.ACTION_REFRESH_SNAPSHOT).setPackage("com.ss.android.ugc.aweme"))
    }

    override fun refreshFromHost() {
        requestRoster()
        tip("已请求刷新会话列表")
    }

    override fun say(message: CharSequence) {
        tip(message)
    }

    override fun onSelectionChanged() = renderBottom()

    private fun versionLine(): String =
        runCatching {
            val info = packageManager.getPackageInfo(packageName, 0)

            "${info.versionName?.removeSuffix("-full")}（${info.longVersionCode}）"
        }.getOrDefault("")
}
