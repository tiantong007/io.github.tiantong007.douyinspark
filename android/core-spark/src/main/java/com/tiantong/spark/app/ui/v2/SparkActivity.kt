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
import android.widget.Toast
import com.tiantong.spark.app.alarm.DailyAlarm
import com.tiantong.spark.host.bridge.ModuleIdentity
import com.tiantong.spark.app.provider.ConfigContract
import com.tiantong.spark.app.ui.v2.comp.AppBar
import com.tiantong.spark.app.ui.v2.comp.MATCH
import com.tiantong.spark.app.ui.v2.comp.WRAP
import com.tiantong.spark.app.ui.v2.comp.column
import com.tiantong.spark.app.ui.v2.comp.confirm
import com.tiantong.spark.app.ui.v2.comp.dp
import com.tiantong.spark.app.ui.v2.comp.icon
import com.tiantong.spark.app.ui.v2.comp.lp
import com.tiantong.spark.app.ui.v2.comp.row
import com.tiantong.spark.app.ui.v2.comp.shape
import com.tiantong.spark.app.ui.v2.comp.text
import com.tiantong.spark.app.ui.v2.comp.tip
import com.tiantong.spark.app.ui.v2.nav.Page
import com.tiantong.spark.app.ui.v2.nav.PageFactoryRegistry
import com.tiantong.spark.app.ui.v2.nav.PageView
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
    private lateinit var drawer: LinearLayout
    private lateinit var shellColumn: LinearLayout
    private lateinit var scrim: View
    private lateinit var fab: View
    private lateinit var selAll: View

    private var current: Page = Page.HOME
    private val pages = mutableMapOf<Page, PageView>()
    private var drawerOpen = false

    private val sendDoneReceiver = object : BroadcastReceiver() {
        override fun onReceive(context: Context?, intent: Intent?) {
            val summary = intent?.getStringExtra(ConfigContract.EXTRA_SUMMARY).orEmpty()
            if (summary.isNotBlank()) {
                Toast.makeText(this@SparkActivity, summary, Toast.LENGTH_LONG).show()
                rebuild()
            }
        }
    }

    private val snapshotReceiver = object : BroadcastReceiver() {
        override fun onReceive(context: Context?, intent: Intent?) {
            rebuild()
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

        runCatching { com.tiantong.spark.app.alarm.VolumeGuard.restore(this) }
        DailyAlarm.schedule(this, state.config.alarmHour, state.config.alarmMinute)
        renderDrawer()
        go(Page.HOME)
    }

    override fun onResume() {
        super.onResume()
        register(sendDoneReceiver, ConfigContract.ACTION_SEND_DONE)
        register(snapshotReceiver, ConfigContract.ACTION_SNAPSHOT_UPDATED)
        rebuild()
    }

    override fun onPause() {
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
        appBar = AppBar(this, Page.HOME.label, Tokens.Icon.MENU) { toggleDrawer() }
        appBar.action(Tokens.Icon.GEAR, "设置") { go(Page.SETTINGS) }
        shellColumn.addView(appBar, LinearLayout.LayoutParams(MATCH, WRAP))
        appBarDivider = View(this).apply {
            setBackgroundColor(Tokens.LINE)
            alpha = 0f
        }
        shellColumn.addView(appBarDivider, LinearLayout.LayoutParams(MATCH, dp(1)))

        content = FrameLayout(this)
        content.setPadding(dp(16), 0, dp(16), 0)
        shellColumn.addView(content, LinearLayout.LayoutParams(MATCH, 0, 1f))
        root.addView(shellColumn, FrameLayout.LayoutParams(MATCH, MATCH))
        this.shellColumn = shellColumn
        applyInsets(root)

        selAll = selectAllPill()
        fab = primaryFab()

        val fabRow = row().apply {
            gravity = Gravity.CENTER_VERTICAL
            addView(selAll)
            addView(fab, lp(WRAP, WRAP, left = 10))
        }
        val fabParams = FrameLayout.LayoutParams(WRAP, WRAP).apply {
            gravity = Gravity.BOTTOM or Gravity.END
            rightMargin = dp(18)
            bottomMargin = dp(24)
        }
        root.addView(fabRow, fabParams)

        scrim = View(this).apply {
            setBackgroundColor(0x6B0C0E14)
            alpha = 0f
            visibility = View.GONE
            setOnClickListener { closeDrawer() }
        }
        root.addView(scrim, FrameLayout.LayoutParams(MATCH, MATCH))

        drawer = column().apply {
            setBackgroundColor(Tokens.SURFACE)
            setPadding(dp(12), dp(22), dp(12), dp(16))
            visibility = View.GONE
        }
        val drawerWidth = dp(266)
        root.addView(drawer, FrameLayout.LayoutParams(drawerWidth, MATCH).apply { gravity = Gravity.START })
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

    private fun primaryFab(): View =
        row().apply {
            background = roundedPill(Tokens.ACCENT)
            setPadding(dp(18), dp(12), dp(20), dp(12))
            gravity = Gravity.CENTER_VERTICAL
            addView(icon(Tokens.Icon.FIRE, 17f, -1), lp(24, WRAP))
            addView(text("立即发送", Tokens.T_BODY, -1, bold = true), lp(WRAP, WRAP, left = 4))
            visibility = View.GONE
            setOnClickListener { askSend() }
        }

    private fun selectAllPill(): View =
        text("全选", Tokens.T_BODY, Tokens.ACCENT, bold = true).apply {
            setPadding(dp(14), dp(12), dp(14), dp(12))
            background = whitePill()
            visibility = View.GONE
            setOnClickListener {
                val groupIds = state.listRows().map { it.conversationId }
                val wasAll = state.groupAllPicked()
                state.togglePickGroup()
                val skip = state.noBodyCount(groupIds)
                when {
                    wasAll -> Unit
                    skip > 0 -> tip("已全选 ${groupIds.size} 个，其中 $skip 个没有文案不会发送", long = true)
                    else -> tip("已全选 ${groupIds.size} 个")
                }
                rebuild()
            }
        }

    private fun whitePill(): android.graphics.drawable.GradientDrawable =
        android.graphics.drawable.GradientDrawable().apply {
            setColor(0xFFFFFFFF.toInt())
            cornerRadius = dp(26).toFloat()
        }

    private fun roundedPill(color: Int): android.graphics.drawable.GradientDrawable =
        android.graphics.drawable.GradientDrawable().apply {
            setColor(color)
            cornerRadius = dp(28).toFloat()
        }

    private fun renderDrawer() {
        if (!::drawer.isInitialized) return
        drawer.removeAllViews()

        drawer.addView(
            column().apply {
                setPadding(dp(12), dp(10), dp(12), dp(20))
                addView(text(ModuleIdentity.displayName(this@SparkActivity), 17f, Tokens.INK, bold = true))
                addView(text(versionLine(), 11.5f, Tokens.INK_DIM), lp(WRAP, WRAP, top = 3))
            },
            LinearLayout.LayoutParams(MATCH, WRAP),
        )
        drawer.addView(View(this).apply { setBackgroundColor(Tokens.LINE) }, LinearLayout.LayoutParams(MATCH, dp(1)))

        Page.main.forEach { page ->
            drawer.addView(drawerRow(page), LinearLayout.LayoutParams(MATCH, WRAP))
        }

        drawer.addView(View(this).apply { setBackgroundColor(Tokens.LINE) }, LinearLayout.LayoutParams(MATCH, dp(1)).apply { topMargin = dp(8) })
        drawer.addView(
            drawerRow(null).apply {
                setOnClickListener {
                    closeDrawer()
                    go(Page.DOCS)
                }
            },
            LinearLayout.LayoutParams(MATCH, WRAP),
        )

        drawer.addView(View(this), LinearLayout.LayoutParams(MATCH, 0, 1f))
        drawer.addView(View(this).apply { setBackgroundColor(Tokens.LINE) }, LinearLayout.LayoutParams(MATCH, dp(1)))
        drawer.addView(
            text("Apache-2.0 · 见 LICENSE", 11.5f, Tokens.INK_DIM).apply {
                setPadding(dp(12), dp(12), dp(12), dp(4))
            },
            LinearLayout.LayoutParams(MATCH, WRAP),
        )
    }

    private fun drawerRow(page: Page?): LinearLayout =
        row().apply {
            val active = page != null && page == current
            setPadding(dp(12), dp(10), dp(12), dp(10))
            gravity = Gravity.CENTER_VERTICAL
            background = shape(if (active) Tokens.ACCENT_SOFT else 0x00000000, 11)
            addView(
                icon(page?.glyph ?: Tokens.Icon.BOOK, 15f, if (active) Tokens.ACCENT else Tokens.INK_DIM),
                lp(20, WRAP).also { it.rightMargin = dp(11) },
            )
            addView(
                text(page?.drawerLabel ?: "使用文档", 14f, if (active) Tokens.ACCENT else Tokens.INK, bold = active),
                lp(0, WRAP, 1f),
            )
            val count = page?.let { countOf(it) } ?: 0
            if (count > 0) {
                addView(text("$count", 11.5f, Tokens.INK_DIM), lp(WRAP, WRAP, left = 6))
            }
            if (page != null) {
                setOnClickListener {
                    go(page)
                }
            }
        }

    private fun countOf(page: Page): Int = when (page) {
        Page.HOME -> state.pending().size
        Page.TEMPLATES -> state.config.groups.size
        Page.PET -> state.config.snapshots.count { it.petElf }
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
            @Suppress("DEPRECATION") window.statusBarColor = color
            @Suppress("DEPRECATION") window.navigationBarColor = color
        }
    }

    private fun toggleDrawer() {
        if (drawerOpen) closeDrawer() else openDrawer()
    }

    private fun openDrawer() {
        drawerOpen = true

        tintSystemBars(Tokens.SURFACE)
        renderDrawer()
        drawer.visibility = View.VISIBLE
        drawer.translationX = -drawer.width.toFloat()
        scrim.visibility = View.VISIBLE
        drawer.animate().translationX(0f).setDuration(190).start()
        scrim.animate().alpha(1f).setDuration(190).start()
    }

    private fun closeDrawer() {
        if (!drawerOpen) return
        drawerOpen = false
        drawer.animate().translationX(-drawer.width.toFloat()).setDuration(160).start()
        scrim.animate().alpha(0f).setDuration(160).withEndAction {
            drawer.visibility = View.GONE
            scrim.visibility = View.GONE
            tintSystemBars(Tokens.BG)
        }.start()
    }

    override fun onBackPressed() {
        if (drawerOpen) {
            closeDrawer()
        } else if (current != Page.HOME) {
            go(Page.HOME)
        } else {
            @Suppress("DEPRECATION")
            super.onBackPressed()
        }
    }

    override fun go(page: Page) {
        current = page
        appBar.title(page.label)
        content.removeAllViews()
        val view = pages.getOrPut(page) { create(page) }
        val body = view.root()

        (body.parent as? android.view.ViewGroup)?.removeView(body)
        val scroller = android.widget.ScrollView(this).apply {
            isFillViewport = true
            clipToPadding = false
            overScrollMode = View.OVER_SCROLL_IF_CONTENT_SCROLLS
            setPadding(0, 0, 0, dp(96))
            addView(body, FrameLayout.LayoutParams(MATCH, WRAP))
        }

        scroller.setOnScrollChangeListener { _, _, scrollY, _, _ ->
            appBarDivider.alpha = if (scrollY > dp(2)) 1f else 0f
        }
        content.addView(scroller, FrameLayout.LayoutParams(MATCH, MATCH))
        view.refresh()
        closeDrawer()
        renderDrawer()
        updateFab()
    }

    private fun create(page: Page): PageView = when (page) {
        Page.HOME -> HomeScreen(this)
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
        renderDrawer()
        updateFab()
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
            Intent(ConfigContract.ACTION_SEND_NOW)
                .putStringArrayListExtra(ConfigContract.EXTRA_TARGETS, ArrayList(ids)),
        )
        tip("已请求发送 ${ids.size} 个，等抖音回结果…", long = true)
    }

    override fun refreshFromHost() {
        sendBroadcast(Intent(ConfigContract.ACTION_REFRESH_SNAPSHOT))
        tip("已请求刷新会话列表")
    }

    override fun say(message: CharSequence) {
        Toast.makeText(this, message, Toast.LENGTH_SHORT).show()
    }

    private fun askSend() {

        val ids = state.pickedInView()
        if (ids.isEmpty()) return
        val names = ids.mapNotNull { id -> state.config.snapshot(id)?.displayName }
        val preview = if (names.isEmpty()) "" else "\n\n" + names.take(8).joinToString("、") +
            if (names.size > 8) " 等 ${names.size} 个" else ""
        val skip = state.noBodyCount()
        val skipHint = if (skip > 0) "\n\n其中 $skip 个没有文案，发送时会被跳过。" else ""
        confirm(
            "立即发送给 ${ids.size} 个会话？",
            "手动发送不受总开关与「今日已发」限制。$skipHint$preview",
            positive = "发送",
        ) {
            sendNow(ids)
            state.clearPick()
            rebuild()
        }
    }

    private fun updateFab() {
        if (!::fab.isInitialized || !::selAll.isInitialized) return
        val count = state.picked.size
        fab.visibility = if (count > 0) View.VISIBLE else View.GONE
        (fab as? ViewGroup)?.let { group ->
            (group.getChildAt(1) as? android.widget.TextView)?.text = "立即发送 $count 个"
        }

        val showSelAll = count > 0 && current == Page.HOME && state.listRows().isNotEmpty()
        selAll.visibility = if (showSelAll) View.VISIBLE else View.GONE
        if (showSelAll) {
            (selAll as? android.widget.TextView)?.text =
                if (state.groupAllPicked()) "取消全选" else "全选"
        }
    }

    private fun versionLine(): String =
        runCatching {
            val info = packageManager.getPackageInfo(packageName, 0)

            val at = TimeFmt.fmt("MM-dd HH:mm", java.util.Date(info.lastUpdateTime), java.util.Locale.US)
            "${info.versionName}（${info.versionCode}）· 装于 $at"
        }.getOrDefault("")
}
