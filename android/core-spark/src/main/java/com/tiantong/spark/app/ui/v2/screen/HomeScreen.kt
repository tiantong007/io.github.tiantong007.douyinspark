package com.tiantong.spark.app.ui.v2.screen

import com.tiantong.spark.core.TimeFmt
import android.graphics.Canvas
import android.graphics.LinearGradient
import android.graphics.Paint
import android.graphics.Path
import android.graphics.Rect
import android.graphics.RectF
import android.graphics.Shader
import android.graphics.drawable.GradientDrawable
import android.view.Gravity
import android.view.View
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.TextView
import com.tiantong.spark.app.config.model.ConversationSnapshot
import com.tiantong.spark.app.config.model.SparkKind
import com.tiantong.spark.app.ui.common.AvatarLoader
import com.tiantong.spark.R
import com.tiantong.spark.app.ui.v2.sheet.BatchSheet
import com.tiantong.spark.app.ui.v2.sheet.PreviewSheet
import com.tiantong.spark.app.ui.v2.comp.*
import com.tiantong.spark.app.ui.v2.nav.Page
import com.tiantong.spark.app.ui.v2.state.RosterFilter
import com.tiantong.spark.app.ui.v2.state.SparkGroup
import com.tiantong.spark.host.bridge.scriptFor
import com.tiantong.spark.app.ui.v2.nav.PageView
import com.tiantong.spark.app.ui.v2.nav.Shell
import com.tiantong.spark.app.ui.v2.state.AppState.BoardStats
import com.tiantong.spark.app.ui.v2.state.Membership
import com.tiantong.spark.app.ui.v2.theme.Tokens
import java.util.Date

private class TodayBackground(private val radius: Float) : GradientDrawable() {
    private val paint = Paint(Paint.ANTI_ALIAS_FLAG)
    private val mask = Path()
    private val area = RectF()
    private val backWave = Path()
    private val frontWave = Path()
    private lateinit var gradient: LinearGradient

    override fun onBoundsChange(bounds: Rect) {
        super.onBoundsChange(bounds)
        area.set(bounds)
        mask.reset()
        mask.addRoundRect(area, radius, radius, Path.Direction.CW)
        if (bounds.isEmpty) return
        val w = area.width()
        val h = area.height()
        fun wave(path: Path, left: Float, top: Float, right: Float, bottom: Float) {
            val width = right - left
            val height = bottom - top
            path.reset()
            path.addRoundRect(left, top, right, bottom, floatArrayOf(
                width * .55f, height * .55f, width * .36f, height * .36f,
                width * .55f, height * .55f, width * .36f, height * .36f,
            ), Path.Direction.CW)
        }
        wave(backWave, w * .24f, h * .7f, w * 1.10f, h * 1.5f)
        wave(frontWave, -w * .2f, h * .8f, w, h * 1.6f)
        val half = (area.width() * 0.9063f + area.height() * 0.4226f) / 2
        val dx = half * 0.9063f
        val dy = half * 0.4226f
        gradient = LinearGradient(area.centerX() - dx, area.centerY() - dy, area.centerX() + dx, area.centerY() + dy,
            intArrayOf(0xFFFFE7D1.toInt(), 0xFFFFD9B1.toInt(), 0xFFFFC484.toInt()),
            floatArrayOf(0f, 0.57f, 1f), Shader.TileMode.CLAMP)
    }

    override fun draw(canvas: Canvas) {
        if (area.isEmpty) return
        paint.shader = gradient
        canvas.drawRoundRect(area, radius, radius, paint)
        paint.shader = null
        val save = canvas.save()
        canvas.clipPath(mask)
        canvas.translate(area.left, area.top)
        val w = area.width()
        val h = area.height()
        canvas.save()
        canvas.rotate(-16f, w * 0.67f, h * 1.1f)
        paint.color = 0x65FFF3CC
        canvas.drawPath(backWave, paint)
        canvas.restore()
        canvas.rotate(10f, w * 0.4f, h * 1.2f)
        paint.color = 0x7AFFF6E0
        canvas.drawPath(frontWave, paint)
        canvas.restoreToCount(save)
    }
}

class HomeScreen(private val shell: Shell, private val isRoster: Boolean = false) : PageView {

    private val ctx = shell.context
    private var rootView: LinearLayout? = null
    private var syncLabel: TextView? = null

    fun showSyncStatus() {
        val state = shell.state
        val status = state.config.roster
        val pending = state.config.reviewIds.size
        val display = state.rosterMessage ?: when {
            status.syncedAt == 0L -> "本地名单"
            pending > 0 -> "$pending 个重点会话待复核"
            else -> "火花已同步"
        }
        syncLabel?.text = buildString {
            append(display)
            if (status.syncedAt > 0L) {
                append(" · ").append(TimeFmt.fmt("MM-dd HH:mm", Date(status.syncedAt)))
            }
            append("\n同步详情 ›")
        }
    }

    private fun syncDetails() {
        val state = shell.state
        val sheet = Sheet.open(shell.activity, "同步详情", "只统计抖音当前加载的会话") { body ->
            body.addView(ctx.text(state.rosterDiagnostics(), 13f, Tokens.INK).apply {
                setLineSpacing(ctx.dpF(5f), 1f)
            })
            body.addView(ctx.formHint("曾有火花或固定发的会话，本轮未读到或状态未知时列入待复核，暂不自动发送。普通未知会话可在「全部」查看。"))
            if (!state.config.roster.complete || state.config.reviewIds.isNotEmpty() ||
                state.visible().any { !it.confirmed }) {
                body.addView(ctx.formHint("若名单仍不全，请在抖音消息页向下滑动加载，再回来完整刷新。"))
            }
        }
        if (state.config.reviewIds.isNotEmpty()) sheet.footerButton("查看待复核", false) {
            it.dismiss()
            open(filter = RosterFilter.UNCONFIRMED)
        }
        sheet.footerButton("完整刷新") { it.dismiss(); shell.refreshFromHost() }
    }

    override fun root(): View = rootView ?: ctx.column().also { rootView = it }

    override fun refresh() {
        rootView?.let { fill(it) }
    }

    private fun fill(root: LinearLayout) {
        root.removeAllViews()
        if (isRoster) roster(root) else today(root)
    }

    private fun open(group: SparkGroup = SparkGroup.ALL, filter: RosterFilter = RosterFilter.ALL) {
        shell.state.openRoster(group, filter)
        shell.go(Page.ROSTER)
    }

    private fun today(root: LinearLayout) {
        val state = shell.state
        val stats = state.boardStats()
        val pending = state.pending()
        val (ready, missing) = pending.partition { state.hasScript(it.conversationId) }
        val compact = ctx.resources.configuration.screenWidthDp < 360
        val inset = ctx.dp(if (compact) 16 else 20)
        val brown = 0xFF57250F.toInt()
        val summary = when {
            stats.total == 0 -> "还没有会话数据"
            pending.isEmpty() && stats.unconfirmed > 0 -> "${stats.unconfirmed} 个重点会话待复核"
            pending.isEmpty() -> "今天的待发已处理完"
            else -> "${ready.size} 个可发送 · ${missing.size} 个缺文案"
        }
        val action = when {
            stats.total == 0 -> "刷新会话"
            ready.isNotEmpty() -> "预览发送"
            missing.isNotEmpty() -> "补齐文案"
            stats.unconfirmed > 0 -> "查看待复核"
            else -> "查看已发"
        }
        root.addView(ctx.column().apply {
            background = TodayBackground(ctx.dpF(22f))
            setPadding(0, ctx.dp(6), 0, ctx.dp(if (compact) 16 else 19))
            addView(ctx.row().apply {
                addView(ctx.column().apply {
                    setPadding(inset, ctx.dp(if (compact) 10 else 13), 0, 0)
                    addView(ctx.text("今日待发", 13f, brown, bold = true).apply { minimumHeight = ctx.dp(20) })
                    addView(ctx.row().apply {
                        gravity = Gravity.BOTTOM
                        addView(ctx.text(stats.pending.toString(), 48f, brown, bold = true).apply {
                            includeFontPadding = false
                            letterSpacing = -0.05f
                            gravity = Gravity.CENTER_VERTICAL
                        }, ctx.lp(WRAP, if (resources.configuration.fontScale > 1.1f) WRAP else 54))
                        addView(ctx.text("个会话", 13f, brown, true), ctx.lp(WRAP, WRAP, left = 8, bottom = 8))
                    }, ctx.lp(MATCH, WRAP, top = 2))
                    addView(ctx.text(summary, if (compact) 11f else 12f, 0xFF854425.toInt()).apply {
                        maxLines = 2
                        ellipsize = android.text.TextUtils.TruncateAt.END
                    }, ctx.lp(MATCH, WRAP, top = 3))
                }, ctx.lp(0, WRAP, 1f).apply { gravity = Gravity.TOP })
                addView(ImageView(ctx).apply {
                    setImageResource(R.drawable.spark_mascot)
                    importantForAccessibility = View.IMPORTANT_FOR_ACCESSIBILITY_NO
                }, ctx.lp(0, if (compact) 110 else 116, 1f))
            })
            addView(ctx.row().apply {
                addView(ctx.row().apply {
                    setPadding(inset, 0, 0, 0)
                    addView(ctx.row().apply {
                        gravity = Gravity.CENTER
                        minimumWidth = ctx.dp(120)
                        background = ctx.shape(0xFFE84D1C.toInt(), Tokens.R_PILL)
                        elevation = ctx.dpF(3f)
                        outlineAmbientShadowColor = 0x30E44C17
                        outlineSpotShadowColor = 0x30E44C17
                        addView(ctx.text(action, 13f, Tokens.ON_ACCENT, bold = true))
                        addView(ctx.lineIcon(R.drawable.line_arrow, Tokens.ON_ACCENT), ctx.lp(17, 17, left = 9))
                        setOnClickListener {
                            when {
                                stats.total == 0 -> shell.refreshFromHost()
                                ready.isNotEmpty() -> preview(ready)
                                missing.isNotEmpty() -> BatchSheet.assign(shell, missing.map { it.conversationId }, missingOnly = true)
                                stats.unconfirmed > 0 -> open(filter = RosterFilter.UNCONFIRMED)
                                else -> open(filter = RosterFilter.SENT)
                            }
                        }
                    }, ctx.lp(WRAP, 38))
                }, ctx.lp(0, WRAP, 1f))
                addView(ctx.row().apply {
                    gravity = Gravity.CENTER
                    addView(ctx.row().apply {
                        val ink = 0xFF903A17.toInt()
                        gravity = Gravity.CENTER
                        minimumWidth = ctx.dp(120)
                        background = ctx.shape(0xEEFFF9ED.toInt(), Tokens.R_PILL)
                        setPadding(ctx.dp(6), 0, ctx.dp(6), 0)
                        addView(ctx.lineIcon(R.drawable.spark_flame, 0xFFFF6725.toInt()), ctx.lp(16, 16))
                        addView(ctx.text(stats.sparks.toString(), 17f, ink, bold = true), ctx.lp(WRAP, WRAP, left = 4))
                        addView(ctx.text("个火花", 12f, ink), ctx.lp(WRAP, WRAP, left = 4))
                        addView(ctx.lineIcon(R.drawable.line_chev, ink), ctx.lp(13, 13, left = 3))
                        setOnClickListener { open(SparkGroup.FIRE) }
                    }, ctx.lp(WRAP, 38))
                }, ctx.lp(0, WRAP, 1f))
            }, ctx.lp(MATCH, WRAP, top = 7))
        })
        root.addView(ctx.row().apply {
            for ((filter, count) in listOf(RosterFilter.LIT to stats.lit, RosterFilter.WAITING to stats.waiting, RosterFilter.SENT to stats.sent)) {
                if (childCount > 0) addView(View(ctx).apply { setBackgroundColor(Tokens.LINE) }, ctx.lp(1, 16))
                addView(ctx.row().apply {
                    gravity = Gravity.CENTER
                    addView(ctx.text(count.toString(), 21f, Tokens.INK, bold = true))
                    addView(ctx.text(filter.label, 12f, Tokens.INK_DIM), ctx.lp(WRAP, WRAP, left = 7))
                    setOnClickListener { open(filter = filter) }
                }, ctx.lp(0, 48, 1f))
            }
        }, ctx.lp(MATCH, WRAP, top = 8, bottom = 9))
        root.addView(ctx.row().apply {
            addView(ctx.text("优先处理", 16f, Tokens.INK, bold = true), ctx.lp(0, WRAP, 1f))
            addView(ctx.nextAction("会话名单", Tokens.INK_DIM) { open(SparkGroup.FIRE) }.apply {
                minimumHeight = ctx.dp(28)
            }, ctx.lp(WRAP, WRAP))
        }, ctx.lp(MATCH, WRAP, left = 3, right = 3, bottom = 9))
        root.addView(ctx.column().apply {
            paper()
            if (missing.isNotEmpty()) {
                addView(ctx.row().apply {
                    setPadding(ctx.dp(14), ctx.dp(12), ctx.dp(14), ctx.dp(12))
                    addView(ctx.iconChip(R.drawable.line_compose, Tokens.ACCENT), ctx.lp(34, 34, right = 10))
                    addView(ctx.column().apply {
                        addView(ctx.text("补齐 ${missing.size} 个会话的文案", 14f, Tokens.INK, true))
                        addView(ctx.text(missing.joinToString("、") { it.displayName }, 11.5f, Tokens.INK_DIM).apply {
                            maxLines = 1
                            ellipsize = android.text.TextUtils.TruncateAt.END
                        }, ctx.lp(MATCH, WRAP, top = 3))
                    }, ctx.lp(0, WRAP, 1f))
                    addView(ctx.text("去填写", 12f, Tokens.ACCENT_INK, true), ctx.lp(WRAP, WRAP, left = 6))
                    setOnClickListener { BatchSheet.assign(shell, missing.map { it.conversationId }, missingOnly = true) }
                })
            }
            for (item in ready.take(4)) {
                if (childCount > 0) addView(ctx.divider())
                addView(rowOf(item, compact = true))
            }
            if (ready.size > 4) {
                addView(ctx.divider())
                addView(ctx.nextAction("查看全部 ${pending.size} 个待发会话") {
                    open(filter = RosterFilter.PENDING)
                }.apply { gravity = Gravity.CENTER }, ctx.lp(MATCH, 44))
            }
            if (stats.unconfirmed > 0) {
                if (childCount > 0) addView(ctx.divider())
                addView(ctx.nextAction("${stats.unconfirmed} 个重点会话待复核 · 暂不自动发送", Tokens.WARN) {
                    open(filter = RosterFilter.UNCONFIRMED)
                }.apply { gravity = Gravity.CENTER }, ctx.lp(MATCH, 48))
            } else if (pending.isEmpty()) addView(emptyStateFor())
        })
    }

    private fun preview(rows: List<ConversationSnapshot>) =
        BatchSheet.review(shell, rows.map { it.conversationId }, pendingOnly = true)

    internal fun statistics(stats: BoardStats) {
        lateinit var sheet: Sheet
        sheet = Sheet.open(shell.activity, "今日统计", "记录时间 ${recordTime()} · 共 ${stats.total} 个会话") { body ->
            val entries = listOf(
                "有火花" to stats.sparks, "无火花" to stats.noSpark,
                "缺文案" to shell.state.pending().count(shell.state::noTextNeeded),
                "已燃" to stats.lit, "待燃" to stats.sparks - stats.lit, "待互动" to stats.waiting,
                "待发" to stats.pending, "已发" to stats.sent,
                "自动发送" to stats.auto, "不发送" to stats.skipped, "固定发" to stats.fixedIn, "固定不发" to stats.fixedOut,
                "已配文案" to stats.auto - stats.missing, "未配文案" to stats.missing, "规则未纳入" to stats.excluded,
            )
            entries.chunked(3).forEach { line ->
                body.addView(ctx.row().apply {
                    line.forEachIndexed { index, (label, count) ->
                        val filter = RosterFilter.entries.firstOrNull { it.label == label }
                        val group = SparkGroup.entries.firstOrNull { it.label == label }
                        val actionable = filter != null || group != null
                        val active = shell.state.rosterFilter == filter || shell.state.sparkGroup == group
                        addView(ctx.column().apply {
                            gravity = Gravity.CENTER
                            background = ctx.shape(if (active) Tokens.ACCENT_SOFT else Tokens.WELL, 14)
                            addView(ctx.text(count.toString(), 20f, Tokens.INK, true))
                            addView(ctx.text(label, 12f, Tokens.INK_DIM))
                            isSelected = active
                            if (actionable) setOnClickListener {
                                sheet.dismiss()
                                open(group ?: SparkGroup.ALL, filter ?: RosterFilter.ALL)
                            }
                        }, ctx.lp(0, 74, 1f, left = if (index == 0) 0 else 7))
                    }
                }, ctx.lp(MATCH, WRAP, top = 7))
            }
            if (stats.unconfirmed > 0) {
                body.addView(ctx.nextAction("查看 ${stats.unconfirmed} 个重点会话待复核") {
                    sheet.dismiss()
                    open(filter = RosterFilter.UNCONFIRMED)
                }, ctx.lp(MATCH, WRAP, top = 10))
            }
            body.addView(ctx.text("已配和未配文案仅统计自动发送名单。已发只表示今天发过，已燃需要双方互动。", 12f, Tokens.INK_DIM), ctx.lp(MATCH, WRAP, top = 12))
        }
        sheet.footerButton("查看全部会话") { it.dismiss(); open() }
    }

    private fun recordTime(): String =
        if (shell.state.recordedAt() <= 0) "还没抓到" else
            TimeFmt.fmt("yyyy-MM-dd HH:mm", Date(shell.state.recordedAt()))

    private fun roster(root: LinearLayout) {
        val state = shell.state
        val controls = ctx.column().apply {
            setBackgroundColor(Tokens.BG)
            setPadding(0, ctx.dp(2), 0, 0)
            translationZ = ctx.dpF(3f)
        }
        val results = ctx.column()
        fun renderResults() {
            val matches = state.searchRows().filter { state.matches(it, state.rosterFilter) }
            results.removeAllViews()
            while (controls.childCount > 1) controls.removeViewAt(1)
            controls.addView(ctx.row().apply {
                for (group in SparkGroup.entries) {
                    val active = state.sparkGroup == group
                    val count = matches.count(group::accepts) + if (group == SparkGroup.ALL) state.rosterGhosts().size else 0
                    val sep = if (ctx.resources.configuration.screenWidthDp < 370 || matches.size > 99) "\n" else " "
                    addView(ctx.column().apply {
                        gravity = Gravity.CENTER_HORIZONTAL
                        addView(ctx.text("${group.label}$sep$count", 13f, if (active) Tokens.ACCENT_INK else Tokens.INK_DIM, bold = active).apply {
                            gravity = Gravity.CENTER
                        }, ctx.lp(MATCH, 0, 1f))
                        addView(View(ctx).apply {
                            if (active) background = ctx.shape(Tokens.ACCENT, 3)
                        }, ctx.lp(56, 3))
                        isSelected = active
                        setOnClickListener { state.sparkGroup = group; shell.rebuild() }
                    }, ctx.lp(0, 51, 1f))
                }
                addView(ctx.row().apply {
                    gravity = Gravity.CENTER
                    val tint = if (state.rosterFilter == RosterFilter.ALL) Tokens.CONTROL_INK else Tokens.ACCENT_INK
                    addView(ctx.divider(), ctx.lp(1, 15, right = 8))
                    addView(ctx.lineIcon(R.drawable.line_funnel, tint), ctx.lp(15, 15, right = 4))
                    addView(ctx.text("筛选", 12f, tint, true))
                    setOnClickListener { filters() }
                }, ctx.lp(60, 51))
            })
            controls.addView(ctx.divider())
            if (state.rosterFilter != RosterFilter.ALL) {
                controls.addView(ctx.row().apply {
                    addView(ctx.row().apply {
                        setPadding(ctx.dp(10), ctx.dp(7), ctx.dp(10), ctx.dp(7))
                        background = ctx.shape(Tokens.ACCENT_SOFT, 10)
                        contentDescription = "清除筛选 ${state.rosterFilter.label}"
                        addView(ctx.text(state.rosterFilter.label, 12f, Tokens.ACCENT_INK, true))
                        addView(ctx.lineIcon(R.drawable.line_close, Tokens.ACCENT_INK), ctx.lp(14, 14, left = 5))
                        setOnClickListener {
                            state.rosterFilter = RosterFilter.ALL
                            renderResults()
                            shell.onSelectionChanged()
                        }
                    }, ctx.lp(WRAP, WRAP))
                    val count = matches.count(state.sparkGroup::accepts) + state.currentGhosts().size
                    addView(ctx.text("$count 个会话", 12f, Tokens.INK_DIM), ctx.lp(WRAP, WRAP, left = 10))
                }, ctx.lp(MATCH, WRAP, top = 8, bottom = 8))
            }
            results.addView(listOfConversations(state.sortedRows(matches.filter(state.sparkGroup::accepts))))
        }
        root.addView(ctx.row().apply {
            val label = ctx.text("", 12f, Tokens.INK_DIM)
            label.setOnClickListener { syncDetails() }
            syncLabel = label
            addView(label, ctx.lp(0, WRAP, 1f))
            addView(ctx.textAction("完整刷新") { shell.refreshFromHost() }, ctx.lp(WRAP, 44, left = 8))
        }, ctx.lp(MATCH, WRAP, bottom = 8))
        showSyncStatus()
        controls.addView(ctx.searchField("搜索昵称、模板或群聊", state.query) {
            state.query = it
            state.expandedId = null
            renderResults()
            shell.onSelectionChanged()
        })
        root.addView(controls)
        root.addView(results)
        rosterControls = controls
        renderResults()
        controls.post { pinRosterControls((root.parent as? android.widget.ScrollView)?.scrollY ?: 0) }
    }

    private var rosterControls: View? = null

    internal fun pinRosterControls(scrollY: Int) {
        rosterControls?.let { it.translationY = (scrollY - it.top).coerceAtLeast(0).toFloat() }
    }

    private fun filters() {
        val state = shell.state
        val rows = state.searchRows().filter(state.sparkGroup::accepts)
        val sections = listOf(
            "今日发送" to listOf(RosterFilter.PENDING, RosterFilter.READY, RosterFilter.MISSING, RosterFilter.SENT),
            "火花状态" to listOf(RosterFilter.LIT, RosterFilter.WAITING, RosterFilter.RECOVER, RosterFilter.UNCONFIRMED),
            "发送名单" to listOf(RosterFilter.AUTO, RosterFilter.EXCLUDED, RosterFilter.PINNED, RosterFilter.NEVER),
        )
        lateinit var sheet: Sheet
        fun select(filter: RosterFilter) {
            state.rosterFilter = if (state.rosterFilter == filter) RosterFilter.ALL else filter
            if (state.rosterFilter == RosterFilter.UNCONFIRMED) state.sparkGroup = SparkGroup.ALL
            sheet.dismiss()
            shell.rebuild()
        }
        sheet = Sheet.open(shell.activity, "筛选会话", "${state.sparkGroup.label} · ${rows.size} 个会话") { body ->
            sections.forEach { (title, options) ->
                body.addView(ctx.text(title, 14f, Tokens.INK, bold = true), ctx.lp(MATCH, WRAP, top = 14, bottom = 7))
                body.addView(ctx.row().apply {
                    options.forEach { filter ->
                        val active = state.rosterFilter == filter
                        val global = filter == RosterFilter.UNCONFIRMED
                        val source = if (global) state.searchRows() else rows
                        val count = source.count { state.matches(it, filter) } +
                            if (global || state.sparkGroup == SparkGroup.ALL) state.rosterGhosts(filter).size else 0
                        addView(ctx.text("${filter.label}\n$count", 12f, if (active) Tokens.ACCENT else Tokens.INK, bold = active).apply {
                            gravity = Gravity.CENTER
                            background = ctx.shape(if (active) Tokens.ACCENT_SOFT else Tokens.SURFACE_SUNK, Tokens.R_MD)
                            isSelected = active
                            setOnClickListener { select(filter) }
                        }, ctx.lp(0, 60, 1f, right = 4))
                    }
                })
            }
        }
        sheet.footerButton("今日统计", false) { it.dismiss(); statistics(state.boardStats()) }
        sheet.footerButton("不限条件") { select(RosterFilter.ALL) }
    }

    private fun listOfConversations(items: List<ConversationSnapshot>): View {
        val state = shell.state
        val box = ctx.column().apply { paper(Tokens.R_LG) }

        val ghosts = state.currentGhosts()
        if (items.isEmpty() && ghosts.isEmpty()) {
            box.addView(emptyStateFor())
            return box
        }

        val persons = items.filter { !it.isGroup }
        val groups = items.filter { it.isGroup }
        var sectionStarted = false

        fun addSection(title: String, arr: List<ConversationSnapshot>, collapsed: Boolean, onToggle: () -> Unit) {
            if (arr.isEmpty()) return
            if (sectionStarted) box.addView(ctx.divider())
            sectionStarted = true
            box.addView(sectionHeader(title, arr.size, collapsed, onToggle))
            if (collapsed) return
            arr.forEach { snapshot ->
                box.addView(ctx.divider())
                box.addView(rowOf(snapshot))
            }
        }

        addSection("好友", persons, state.gsecPerson) {
            state.gsecPerson = !state.gsecPerson
            shell.rebuild()
        }
        addSection("群聊", groups, state.gsecGroup) {
            state.gsecGroup = !state.gsecGroup
            shell.rebuild()
        }

        if (ghosts.isNotEmpty()) {
            if (items.isNotEmpty()) box.addView(ctx.divider())
            ghosts.forEachIndexed { index, (id, mode) ->
                box.addView(ghostRow(id, mode))
                if (index != ghosts.lastIndex) box.addView(ctx.divider())
            }
        }
        return box
    }

    private fun sectionHeader(title: String, count: Int, collapsed: Boolean, onToggle: () -> Unit): View =
        ctx.row().apply {
            gravity = Gravity.CENTER_VERTICAL
            setPadding(ctx.dp(15), ctx.dp(12), ctx.dp(15), ctx.dp(8))
            isClickable = true
            setOnClickListener { onToggle() }
            addView(
                ctx.lineIcon(if (collapsed) R.drawable.line_chev else R.drawable.line_down, Tokens.INK_DIM),
                ctx.lp(15, 15, right = 7),
            )
            addView(ctx.text(title, 14.5f, Tokens.INK, bold = true), ctx.lp(0, WRAP, 1f))
            addView(ctx.text("$count", 12.5f, Tokens.INK_FAINT, bold = true), ctx.lp(WRAP, WRAP))
        }

    private fun ghostRow(id: String, mode: Membership): View {
        val state = shell.state
        return ctx.row().apply {
            gravity = Gravity.CENTER_VERTICAL
            setPadding(ctx.dp(15), ctx.dp(12), ctx.dp(15), ctx.dp(12))
            minimumHeight = ctx.dp(66)
            addView(
                TextView(ctx).apply {
                    text = "?"
                    gravity = Gravity.CENTER
                    setTextColor(Tokens.INK_FAINT)
                    textSize = 15f
                    background = ctx.shape(0xFFF1F2F5.toInt(), 21)
                },
                ctx.lp(42, 42, right = 12),
            )
            val who = ctx.column()
            who.addView(
                ctx.text("会话暂不可用", 14.5f, Tokens.INK_DIM, bold = true).apply { maxLines = 1 },
                ctx.lp(MATCH, WRAP),
            )
            val sub = ctx.row().apply { gravity = Gravity.CENTER_VERTICAL }
            sub.addView(
                tag(
                    mode.label,
                    if (mode == Membership.RENEW) Tokens.OK else 0xFF33363B.toInt(),
                    if (mode == Membership.RENEW) 0x1712B886 else 0x0B000000,
                ),
                ctx.lp(WRAP, WRAP, right = 5),
            )
            sub.addView(tag("保留设置", Tokens.MUTED, Tokens.MUTED_SOFT), ctx.lp(WRAP, WRAP, right = 5))
            sub.addView(
                ctx.text("· 尾号 " + id.takeLast(6), 12f, Tokens.INK_DIM).apply { maxLines = 1 },
                ctx.lp(0, WRAP, 1f, left = 0),
            )
            who.addView(sub, ctx.lp(MATCH, WRAP, top = 4))
            addView(who, ctx.lp(0, WRAP, 1f))
            addView(
                ruleButton("恢复规则", Tokens.OK, 0x0F12B886) {
                    if (!state.setMembership(id, Membership.AUTO)) shell.say("恢复规则失败")
                    shell.rebuild()
                },
                ctx.lp(WRAP, WRAP),
            )
        }
    }

    private fun emptyStateFor(): View {
        val state = shell.state
        return when {
            state.visible().isEmpty() ->
                ctx.emptyState(Tokens.Icon.INFO, "还没有会话数据", "进一次抖音，回来点右上角刷新")

            !isRoster -> ctx.row().apply {
                gravity = Gravity.CENTER
                minimumHeight = ctx.dp(66)
                addView(ctx.lineIcon(Tokens.Icon.CHECK, Tokens.INK_DIM), ctx.lp(18, 18, right = 6))
                addView(ctx.text("今天没有待发会话", 14f, Tokens.INK_DIM))
            }

            else -> ctx.emptyState(Tokens.Icon.SEARCH, "没有匹配的会话").apply {
                addView(ctx.textAction("查看全部会话") { open() })
            }
        }
    }

    private fun rowOf(snapshot: ConversationSnapshot, compact: Boolean = false): View {
        val state = shell.state
        val id = snapshot.conversationId
        val batch = !compact && state.batch
        val picked = batch && state.isPicked(id)
        val expanded = !compact && !batch && state.expandedId == id
        val narrow = ctx.resources.configuration.screenWidthDp < 370 || ctx.resources.configuration.fontScale > 1.15f
        val avatarSize = if (narrow) 36 else 42
        val box = ctx.column()
        box.addView(ctx.row().apply {
            val inset = ctx.dp(if (narrow) 10 else 14)
            setPadding(inset, ctx.dp(12), inset, ctx.dp(12))
            minimumHeight = ctx.dp(if (compact) 66 else 71)
            isSelected = picked || expanded
            if (isSelected) background = ctx.shape(Tokens.ACCENT_SOFT, Tokens.R_MD)
            if (batch) addView(ctx.selectionDot(picked), ctx.lp(20, 20, right = 8))
            addView(ImageView(ctx).apply {
                AvatarLoader.load(ctx, this, snapshot.peerUid.ifBlank { id }, snapshot.displayName, avatarSize)
            }, ctx.lp(avatarSize, avatarSize, right = if (narrow) 7 else 11))
            val status = statusTag(snapshot)
            val stacked = !compact && (narrow || (batch && ctx.resources.configuration.screenWidthDp < 390))
            addView(ctx.column().apply {
                addView(ConversationHeading(ctx, snapshot), ctx.lp(MATCH, WRAP))
                if (!compact) {
                    val inherited = state.config.inheritKey(id)
                    val description = when {
                        !state.hasScript(id) -> "未配文案"
                        inherited == null -> "独立文案"
                        else -> state.config.inheritLabel(inherited)
                    }
                    addView(ctx.row().apply {
                        val mode = state.membershipOf(id)
                        if (mode != Membership.AUTO) addView(memberTag(snapshot), ctx.lp(WRAP, WRAP, right = 5))
                        addView(ctx.text(description, 11.5f, if (state.noTextNeeded(snapshot)) Tokens.DANGER else Tokens.INK_DIM).apply {
                            maxLines = 1
                            ellipsize = android.text.TextUtils.TruncateAt.END
                        }, ctx.lp(0, WRAP, 1f))
                    }, ctx.lp(MATCH, WRAP, top = 3))
                }
                if (compact || stacked) addView(status, ctx.lp(WRAP, WRAP, top = 3))
            }, ctx.lp(0, WRAP, 1f))
            if (compact) {
                addView(ctx.textAction("预览", Tokens.ACCENT_INK) { preview(listOf(snapshot)) }.apply {
                    background = ctx.shape(Tokens.ACCENT_SOFT, 11)
                    gravity = Gravity.CENTER
                    contentDescription = "预览发送给${snapshot.displayName}"
                }, ctx.lp(52, 36, left = 8))
            } else {
                if (!stacked) addView(status, ctx.lp(WRAP, WRAP, left = 6))
                if (!batch) addView(ctx.lineIcon(if (expanded) R.drawable.line_down else R.drawable.line_chev, Tokens.INK_DIM),
                    ctx.lp(15, 15, left = 6))
            }
            setOnClickListener {
                when {
                    batch -> state.togglePick(id)
                    compact -> {
                        showContact(snapshot)
                        return@setOnClickListener
                    }
                    else -> {
                        state.expandedId = if (expanded) null else id
                        revealId = state.expandedId
                    }
                }
                shell.rebuild()
            }
        })
        if (expanded) {
            box.addView(detail(snapshot))
            if (revealId == id) {
                revealId = null
                box.post {
                    val height = minOf(box.height, (ctx.resources.displayMetrics.heightPixels * 0.6f).toInt())
                    box.requestRectangleOnScreen(android.graphics.Rect(0, 0, box.width, height), true)
                }
            }
        }
        return box
    }

    private var revealId: String? = null

    private fun showContact(snapshot: ConversationSnapshot) {
        lateinit var sheet: Sheet
        sheet = Sheet.open(shell.activity, snapshot.displayName) { body ->
            body.addView(detail(snapshot) { sheet.dismiss() })
        }
    }

    private fun detail(snapshot: ConversationSnapshot, close: (() -> Unit)? = null): View {
        val state = shell.state
        val id = snapshot.conversationId
        val program = scriptFor(state.config, id)
        val modes = Membership.entries
        return ctx.column().apply {
            setPadding(ctx.dp(12), ctx.dp(8), ctx.dp(12), ctx.dp(14))
            val days = when {
                !snapshot.confirmed && snapshot.hasSpark -> "上次火花 ${snapshot.days} 天，本轮待复核"
                !snapshot.confirmed -> "待确认，暂不自动发送"
                snapshot.hasSpark -> "${snapshot.days} 天"
                else -> "无火花"
            }
            val auto = if (state.inAutoList(snapshot)) "已纳入" else "未纳入"
            addView(ctx.text("$days · 自动发送$auto", 12f, Tokens.INK_DIM))
            addView(ctx.chips(modes.map { it.label }, modes.indexOf(state.membershipOf(id))) { index ->
                if (!state.setMembership(id, modes[index])) {
                    shell.say("发送规则保存失败")
                } else {
                    close?.invoke()
                    shell.rebuild()
                    if (close != null) state.config.snapshot(id)?.let { showContact(it) }
                }
            }, ctx.lp(MATCH, WRAP, top = 8))
            if (program.isNotBlank()) {
                PreviewSheet.inline(ctx, this, program, id, state.config)
            } else {
                addView(ctx.formHint("还没有文案。可以套用模板或单独填写。"))
            }
            addView(ctx.row().apply {
                addView(ctx.ghostButton("编辑文案") {
                    close?.invoke()
                    shell.openEditor(conversationId = id)
                }, ctx.lp(0, WRAP, 1f, right = 8))
                addView(ctx.primaryButton(if (program.isBlank()) "套用模板" else "预览发送") {
                    close?.invoke()
                    if (program.isBlank()) BatchSheet.assign(shell, listOf(id))
                    else BatchSheet.review(shell, listOf(id), pendingOnly = false)
                }, ctx.lp(0, WRAP, 1f))
            }, ctx.lp(MATCH, WRAP, top = 12))
        }
    }

    private fun ruleButton(label: String, color: Int, tint: Int, onClick: () -> Unit): TextView =
        ctx.text(label, 11f, color, bold = true).apply {
            gravity = Gravity.CENTER
            setPadding(ctx.dp(9), ctx.dp(4), ctx.dp(9), ctx.dp(4))
            background = ctx.shape(tint, 8).apply {
                setStroke(ctx.dp(1), (color and 0x00FFFFFF) or 0x42000000)
            }
            isClickable = true
            setOnClickListener { onClick() }
        }

    private fun memberTag(snapshot: ConversationSnapshot): TextView =
        when (shell.state.membershipOf(snapshot.conversationId)) {
            Membership.RENEW -> tag("固定发", Tokens.OK, 0x1712B886)
            Membership.SKIP -> tag("固定不发", 0xFF33363B.toInt(), 0x12000000)
            Membership.AUTO -> tag("跟随规则", Tokens.INK_DIM, Tokens.WELL)
        }

    private fun statusTag(snapshot: ConversationSnapshot): TextView {
        val state = shell.state
        val sent = state.sentToday(snapshot.conversationId)
        return when {
            snapshot.missing -> tag("暂未读取", Tokens.WARN, Tokens.MUTED_SOFT)
            !snapshot.sparkKnown -> tag("火花待确认", Tokens.WARN, Tokens.MUTED_SOFT)
            snapshot.kind() == SparkKind.NONE -> tag(SparkKind.NONE.label, Tokens.MUTED, Tokens.MUTED_SOFT)
            snapshot.state == 1 -> tag("已燃", Tokens.OK, Tokens.OK_SOFT)
            snapshot.state == 3 && snapshot.expireText.isNotBlank() ->
                tag(willVanishLabel(snapshot), Tokens.DANGER, Tokens.DANGER_SOFT)
            snapshot.state == 3 -> {
                val m = Regex("(\\d+)\\s*/\\s*(\\d+)").find(snapshot.flameText)
                val label = if (m != null) "重燃中 ${m.groupValues[1]}/${m.groupValues[2]}" else "重燃中"
                tag(label, Tokens.DANGER, Tokens.DANGER_SOFT)
            }
            sent -> tag("待互动", Tokens.INFO, Tokens.INFO_SOFT)
            else -> tag("待发", Tokens.INK_DIM, Tokens.SURFACE_SUNK)
        }
    }

    private fun willVanishLabel(snapshot: ConversationSnapshot): String {
        val days = Regex("(\\d+)\\s*天").find(snapshot.expireText)?.groupValues?.get(1)
        return if (days != null) "$days 天后消失" else "即将消失"
    }

    private fun tag(label: String, color: Int, tint: Int): TextView =
        ctx.badge(label, color, tint)
}
