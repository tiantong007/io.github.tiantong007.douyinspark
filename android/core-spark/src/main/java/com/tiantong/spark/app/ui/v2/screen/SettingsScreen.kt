package com.tiantong.spark.app.ui.v2.screen

import android.view.Gravity
import android.view.View
import android.widget.LinearLayout
import android.widget.TextView
import android.view.ViewGroup
import android.graphics.Rect
import android.graphics.drawable.GradientDrawable
import com.tiantong.spark.R
import com.tiantong.spark.app.ui.v2.comp.lineIcon
import com.tiantong.spark.app.ui.v2.comp.iconChip
import com.tiantong.spark.app.ui.v2.comp.searchField
import com.tiantong.spark.app.ui.v2.comp.emptyState
import com.tiantong.spark.app.ui.v2.comp.SettingTitle
import com.tiantong.spark.app.ui.v2.comp.Sheet
import com.tiantong.spark.app.ui.v2.comp.textAction
import com.tiantong.spark.app.ui.v2.state.RosterFilter
import com.tiantong.spark.app.ui.v2.comp.shape
import com.tiantong.spark.app.ui.v2.comp.MATCH
import com.tiantong.spark.app.ui.v2.comp.WRAP
import com.tiantong.spark.app.ui.v2.comp.card
import com.tiantong.spark.app.ui.v2.comp.column
import com.tiantong.spark.app.ui.v2.comp.dp
import com.tiantong.spark.app.ui.v2.comp.lp
import com.tiantong.spark.app.ui.v2.comp.row
import com.tiantong.spark.app.ui.v2.comp.settingRow
import com.tiantong.spark.app.ui.v2.comp.toggleRow
import com.tiantong.spark.app.ui.v2.comp.text
import com.tiantong.spark.app.ui.v2.comp.tip
import com.tiantong.spark.app.ui.v2.nav.Page
import com.tiantong.spark.app.ui.v2.nav.PageView
import com.tiantong.spark.app.ui.v2.nav.Shell
import com.tiantong.spark.app.ui.v2.theme.Tokens
import com.tiantong.spark.BuildConfig
import com.tiantong.spark.app.ui.v2.comp.mono
import com.tiantong.spark.app.ui.v2.comp.divider
import com.tiantong.spark.app.ui.v2.comp.dpF

class SettingsScreen(internal val shell: Shell) : PageView {

    internal companion object {
        const val REPO_URL = "https://github.com/tiantong007/io.github.tiantong007.douyinspark"
        const val ISSUE_URL = REPO_URL + "/issues"
        const val DOUYIN_PACKAGE = "com.ss.android.ugc.aweme"
    }

    internal val ctx = shell.context
    private var rootView: LinearLayout? = null

    private enum class Section(val title: String, val number: String = "", val icon: Int = 0) {
        WAKE("定时与唤醒", "01"),
        RULES("续火花规则", "02"),
        RETRY("补发重试", "03"),
        FINISH("任务收尾", "04"),
        RELATION("关系与媒体", icon = Tokens.Icon.PEOPLE),
        LOG("日志与诊断", icon = Tokens.Icon.GRAPH),
        SERVICE("MCP 服务", icon = Tokens.Icon.GEAR),
        ABOUT("关于", icon = Tokens.Icon.INFO),
    }

    private object AdvancedMarker
    private var opened: Section? = Section.WAKE
    private var advanced = false
    private val sections = Section.entries.filter {
        isFullFlavor() || (it != Section.RELATION && it != Section.SERVICE)
    }

    override fun root(): View = rootView ?: ctx.column().also { rootView = it }

    override fun refresh() {
        rootView?.let(::fill)
    }

    private fun fill(root: LinearLayout) {
        root.removeAllViews()
        val stats = shell.state.boardStats()
        val inset = if (ctx.resources.configuration.screenWidthDp < 357) 11 else 15
        root.addView(ctx.card(0).apply {
            layoutParams = ctx.lp(MATCH, WRAP)
            setPadding(ctx.dp(inset), ctx.dp(4), ctx.dp(inset), 0)
            background = GradientDrawable(
                GradientDrawable.Orientation.TL_BR, intArrayOf(0xFFFFECD8.toInt(), 0xFFFFF7F0.toInt()),
            ).apply { cornerRadius = ctx.dpF(20f) }
            addView(master())
            addView(ctx.divider())
            addView(ctx.row().apply {
                minimumHeight = ctx.dp(44)
                addView(ctx.lineIcon(Tokens.Icon.PEOPLE, Tokens.ACCENT_INK), ctx.lp(16, 16, right = 8))
                addView(ctx.text("自动名单 "+stats.auto+" 个 · 待发 "+stats.pending+" 个", 13f, Tokens.ACCENT_INK, true),
                    ctx.lp(0, WRAP, 1f))
                addView(ctx.lineIcon(Tokens.Icon.CHEVRON, Tokens.ACCENT_INK), ctx.lp(14, 14))
                setOnClickListener {
                    shell.state.openRoster(com.tiantong.spark.app.ui.v2.state.SparkGroup.ALL, RosterFilter.AUTO)
                    shell.go(Page.ROSTER)
                }
            })
        })
        for (flow in listOf(true, false)) {
            root.addView(ctx.text(if (flow) "执行流程" else "工具与服务", 15f, Tokens.INK, true),
                ctx.lp(MATCH, WRAP, top = 18, left = 3, bottom = 11))
            root.addView(ctx.card(0).apply {
                layoutParams = ctx.lp(MATCH, WRAP)
                setPadding(ctx.dp(inset), 0, ctx.dp(inset), 0)
                for (section in sections.filter { it.number.isNotEmpty() == flow }) {
                    if (childCount > 0) addView(ctx.divider())
                    addView(header(section))
                    if (opened == section) {
                        addView(ctx.divider())
                        addView(rows(section, advanced))
                    }
                }
            })
        }
    }

    private fun LinearLayout.expandSwitchTarget() {
        if (tag !is SettingTitle) return
        val control = getChildAt(childCount - 1) as? android.widget.FrameLayout ?: return
        if (control.isEnabled) setOnClickListener { control.performClick() }
    }

    private fun master() = ctx.toggleRow(
        "自动续火花", "关闭后仅支持手动发送", shell.state.config.enabled, glyph = Tokens.Icon.FIRE,
    ) { on ->
        if (shell.state.update { it.copy(enabled = on, retryPending = false) }) {
            com.tiantong.spark.app.alarm.DailyAlarm.sync(ctx, shell.state.config)
        } else ctx.tip("保存失败")
        shell.rebuild()
    }.apply { minimumHeight = ctx.dp(71); expandSwitchTarget() }

    private fun summary(section: Section): String {
        val cfg = shell.state.config
        val rules = cfg.renewRules
        return when (section) {
            Section.WAKE -> when {
                !cfg.enabled -> "已暂停"
                cfg.alarmHour < 0 -> "手动唤醒"
                else -> "每天 " + formatClock(cfg.alarmHour, cfg.alarmMinute)
            }
            Section.RULES -> if (!cfg.enabled) "已暂停" else
                (if (rules.isDefault) "默认" else "自定义") + " · " + formatWindow(rules.windowStart, rules.windowEnd)
            Section.RETRY -> if (cfg.retryEnabled) "最多 "+cfg.retryMaxRounds+" 轮" else "未开启"
            Section.FINISH -> afterRunLabel(cfg.afterRunAction)
            Section.RELATION -> if (cfg.relationSnapshotEnabled) "每日采集" else "手动采集"
            Section.LOG -> "运行日志、系统诊断"
            Section.SERVICE -> if (cfg.mcpEnabled) "已开启" else "已关闭"
            Section.ABOUT -> versionText().substringBefore("（").substringBefore(" (").removeSuffix("-full").removeSuffix("-lite")
        }
    }

    private fun header(section: Section) = ctx.row().apply {
        val on = section == opened
        val small = resources.configuration.screenWidthDp < 357
        val gap = if (small) 6 else 10
        tag = section
        isSelected = on
        minimumHeight = ctx.dp(if (section.number.isEmpty()) 58 else 54)
        setPadding(0, ctx.dp(8), 0, ctx.dp(8))
        val lead = if (section.number.isNotEmpty()) {
            ctx.text(section.number, 12f, if (on) Tokens.ON_ACCENT else Tokens.INK_DIM, true).apply {
                gravity = Gravity.CENTER
                background = ctx.shape(if (on) Tokens.ACCENT else Tokens.SURFACE_SUNK, 15)
            }
        } else {
            val color = when (section) {
                Section.RELATION -> 0xFF8562B9.toInt()
                Section.LOG -> Tokens.STATUS_OK
                Section.SERVICE -> Tokens.INFO
                else -> Tokens.INK_DIM
            }
            ctx.iconChip(section.icon, color)
        }
        addView(lead, ctx.lp(30, 30, right = gap))
        addView(ctx.text(section.title, if (small) 13.5f else 14f, if (on) Tokens.ACCENT_INK else Tokens.INK, true))
        addView(ctx.text(summary(section), if (small) 11f else 12f, Tokens.INK_DIM).apply {
            gravity = Gravity.END
        }, ctx.lp(0, WRAP, 1f, left = gap, right = gap))
        addView(ctx.lineIcon(if (on) R.drawable.line_down else Tokens.Icon.CHEVRON,
            if (on) Tokens.ACCENT_INK else Tokens.INK_DIM), ctx.lp(16, 16))
        setOnClickListener {
            opened = if (on) null else section
            advanced = false
            refresh()
            rootView?.findViewWithTag<View>(section)?.let { reveal(it, false) }
        }
    }

    private fun moreTitle(section: Section): String? = when (section) {
        Section.WAKE -> "唤醒权限与诊断"
        Section.RULES -> "发送间隔与失败限制"
        else -> null
    }

    private fun rows(section: Section, expanded: Boolean): LinearLayout = ctx.column().apply {
        val config = shell.state.config
        val inset = if (resources.configuration.screenWidthDp < 357) 15 else 40
        setPadding(ctx.dp(inset), 0, 0, 0)
        when (section) {
            Section.WAKE -> addWakeRows(this)
            Section.RULES -> addRuleRows(this)
            Section.RETRY -> addRetryRows(this)
            Section.FINISH -> addFinishRows(this)
            Section.RELATION -> addRelationRows(this)
            Section.LOG -> {
                addView(
                    ctx.settingRow(0, "运行日志", "抖音进程最近写下的话", "查看",
                        onClick = { showHostLog() },
                    ),
                )
                addView(ctx.divider())
                addView(
                    ctx.settingRow(0, "系统诊断", "安装包自校验", "查看",
                        onClick = { showSelfCheck() },
                    ),
                )
            }
            Section.SERVICE -> {
                addView(
                    ctx.toggleRow(
                        "启用 MCP 服务",
                        "关闭并重启抖音后生效；lite 版无此开关",
                        config.mcpEnabled,
                        glyph = 0,
                    ) { on ->
                        shell.state.update { it.copy(mcpEnabled = on) }
                        shell.rebuild()
                    },
                )
            }
            Section.ABOUT -> {
                addView(ctx.settingRow(0, "版本", "", versionText()))
                addView(ctx.divider())
                addView(
                    ctx.settingRow(0, "许可与来源", "Apache-2.0", "查看",
                        onClick = { showLicense() },
                    ),
                )
                addView(ctx.divider())
                addView(
                    ctx.settingRow(0, "源码", "github.com/tiantong007", "去 Star",
                        onClick = { openUrl(REPO_URL) },
                    ),
                )
                addView(ctx.divider())
                addView(
                    ctx.settingRow(0, "使用文档", "", "查看", onClick = { shell.go(Page.DOCS) }),
                )
                addView(ctx.divider())
                addView(
                    ctx.settingRow(0, "问题反馈", "GitHub Issues", "打开",
                        onClick = { openUrl(ISSUE_URL) },
                    ),
                )
            }
        }
        if (section == Section.WAKE) {
            for (i in 0 until childCount) {
                val row = getChildAt(i)
                if (row is LinearLayout) row.minimumHeight = ctx.dp(65)
            }
        }
        val more = moreTitle(section)
        if (more != null) {
            addView(ctx.divider())
            addView(ctx.row().apply {
                gravity = Gravity.CENTER
                tag = AdvancedMarker
                minimumHeight = ctx.dp(43)
                addView(ctx.text(if (expanded) "收起" else more, 12f, Tokens.ACCENT_INK))
                addView(ctx.lineIcon(R.drawable.line_down, Tokens.ACCENT_INK).apply {
                    rotation = if (expanded) 180f else 0f
                }, ctx.lp(14, 14, left = 8))
                setOnClickListener {
                    advanced = !expanded
                    refresh()
                }
            })
            if (!expanded) return@apply
            addView(ctx.divider())
            if (section == Section.WAKE) addWakeAdvancedRows(this) else addRuleAdvancedRows(this)
        }
        val tip = when (section) {
            Section.WAKE -> "关闭自动续火花后仍可手动发送。"
            Section.RULES -> "只决定哪些会话会被自动续，不改变抖音给出的真实状态。关闭自动续火花后此组不生效。"
            Section.RETRY -> "只对没点亮的会话再发同一条，仍受允许发送时段限制。"
            else -> null
        }
        if (tip != null) {
            addView(ctx.divider())
            addView(ctx.textAction(section.title + "说明", Tokens.ACCENT_INK) {
                showTip(section.title, tip)
            }.apply { gravity = Gravity.CENTER }, ctx.lp(MATCH, 43))
        }
    }.also { group ->
        for (i in 0 until group.childCount) (group.getChildAt(i) as? LinearLayout)?.expandSwitchTarget()
    }

    private fun reveal(target: View, highlight: Boolean) {
        target.post {
            target.requestRectangleOnScreen(Rect(0, -ctx.dp(48), target.width, target.height + ctx.dp(65)), true)
            if (highlight) {
                val original = target.background
                target.background = ctx.shape(Tokens.ACCENT_SOFT, 10)
                target.postDelayed({ target.background = original }, 1600)
            }
        }
    }

    internal fun search() {
        val root = rootView ?: return
        data class Entry(val section: Section?, val label: String, val detail: String, val advanced: Boolean)
        fun searchable(view: View): String = when (view) {
            is TextView -> view.text.toString()
            is ViewGroup -> (0 until view.childCount).joinToString(" ") { searchable(view.getChildAt(it)) }
            else -> ""
        }
        val entries = mutableListOf(Entry(null, "自动续火花", searchable(master()), false))
        for (section in sections) {
            val group = rows(section, true)
            var extra = false
            for (index in 0 until group.childCount) {
                val row = group.getChildAt(index)
                val key = row.tag as? SettingTitle
                if (key != null) entries.add(Entry(section, key.value, searchable(row), extra))
                else if (row.tag === AdvancedMarker) extra = true
            }
        }
        val results = ctx.column()
        lateinit var sheet: Sheet
        fun filter(term: String) {
            results.removeAllViews()
            for (entry in entries) {
                val label = listOfNotNull(entry.section?.title, entry.label).joinToString("  /  ")
                if (!label.contains(term, true) && !entry.detail.contains(term, true)) continue
                results.addView(ctx.row().apply {
                    minimumHeight = ctx.dp(48)
                    setPadding(ctx.dp(3), ctx.dp(10), ctx.dp(3), ctx.dp(10))
                    addView(ctx.text(entry.label, 14f, Tokens.INK), ctx.lp(0, WRAP, 1f))
                    addView(ctx.lineIcon(Tokens.Icon.CHEVRON, Tokens.INK_DIM), ctx.lp(15, 15, left = 8))
                    contentDescription = label
                    setOnClickListener {
                        sheet.dismiss()
                        opened = entry.section
                        advanced = entry.advanced
                        fill(root)
                        root.findViewWithTag<View>(SettingTitle(entry.label))?.let { reveal(it, true) }
                    }
                })
                results.addView(ctx.divider())
            }
            if (results.childCount == 0) results.addView(ctx.emptyState(Tokens.Icon.SEARCH, "没有匹配的设置"))
        }
        sheet = Sheet.open(shell.activity, "查找设置") { body ->
            body.addView(ctx.searchField("例如 唤醒时间、补发、静音", fill = Tokens.WELL) {
                filter(it.trim())
            }, ctx.lp(MATCH, WRAP, top = 6, bottom = 6))
            body.addView(results)
        }
        filter("")
    }

    @Volatile
    internal var autoStartMap: Map<String, Boolean> = emptyMap()

    @Volatile
    internal var autoStartAt: Map<String, Long> = emptyMap()
    internal val autoStartInflight = java.util.concurrent.ConcurrentHashMap<String, Boolean>()

    private fun showSelfCheck() {
        val info = buildString {
            append("版本：").append(versionText()).append('\n')
            append("包名：").append(ctx.packageName).append('\n')
            append("资源指纹：").append(BuildConfig.CONTENT_SHA256.take(16)).append("…\n")
            append("ABI：").append(android.os.Build.SUPPORTED_ABIS.firstOrNull().orEmpty()).append('\n')
            append('\n')
            append("打开界面时会在后台核一遍签名证书与资源指纹，结果写进模块日志：")
            append("「自校验：签名 OK / 资源指纹 OK」。")
        }
        shell.activity.let { activity ->
            com.tiantong.spark.app.ui.v2.comp.Sheet.open(activity, "安装包自校验") { body ->
                body.addView(
                    ctx.mono(info, 12f, Tokens.INK).apply { setLineSpacing(ctx.dpF(4f), 1f) },
                    ctx.lp(MATCH, WRAP, top = 8),
                )
            }
        }
    }

    private fun openUrl(url: String) {
        runCatching {
            ctx.startActivity(
                android.content.Intent(android.content.Intent.ACTION_VIEW, android.net.Uri.parse(url))
                    .addFlags(android.content.Intent.FLAG_ACTIVITY_NEW_TASK),
            )
        }.onFailure { ctx.tip("无法打开浏览器") }
    }

    private fun showLicense() {
        shell.activity.let { activity ->
            com.tiantong.spark.app.ui.v2.comp.Sheet.open(activity, "许可与来源", "Apache-2.0") { body ->
                body.addView(
                    ctx.text(
                        "本模块以 Apache-2.0 发布，包含第三方代码（已修改）。部分抖音 IM 协议与工具命名参考 doumcp 项目（Apache-2.0）。许可全文见仓库根目录的 LICENSE。",
                        13f,
                        Tokens.INK,
                    ).apply { setLineSpacing(ctx.dpF(4f), 1f) },
                    ctx.lp(MATCH, WRAP, top = 8),
                )
            }
        }
    }

    private fun isFullFlavor(): Boolean = ctx.packageName == "io.github.tiantong007.douyinpro"

    private fun versionText(): String =
        runCatching {
            val info = ctx.packageManager.getPackageInfo(ctx.packageName, 0)
            "${info.versionName}（${info.versionCode}）"
        }.getOrDefault("未知")
}
