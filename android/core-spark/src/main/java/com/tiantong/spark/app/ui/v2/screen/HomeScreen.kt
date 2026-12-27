package com.tiantong.spark.app.ui.v2.screen

import com.tiantong.spark.core.TimeFmt
import android.view.Gravity
import android.view.View
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.TextView
import com.tiantong.spark.app.config.model.ConversationSnapshot
import com.tiantong.spark.app.config.model.SparkKind
import com.tiantong.spark.app.ui.common.AvatarLoader
import com.tiantong.spark.app.ui.v2.comp.Hero
import com.tiantong.spark.app.ui.v2.comp.HeroMetric
import com.tiantong.spark.app.ui.v2.comp.badge
import com.tiantong.spark.app.ui.v2.comp.rounded
import com.tiantong.spark.app.ui.v2.comp.MATCH
import com.tiantong.spark.app.ui.v2.comp.WRAP
import com.tiantong.spark.app.ui.v2.comp.card
import com.tiantong.spark.app.ui.v2.comp.column
import com.tiantong.spark.app.ui.v2.comp.divider
import com.tiantong.spark.app.ui.v2.comp.dp
import com.tiantong.spark.app.ui.v2.comp.dpF
import com.tiantong.spark.app.ui.v2.comp.emptyState
import com.tiantong.spark.app.ui.v2.comp.icon
import com.tiantong.spark.app.ui.v2.comp.lp
import com.tiantong.spark.app.ui.v2.comp.row
import com.tiantong.spark.app.ui.v2.comp.shape
import com.tiantong.spark.app.ui.v2.comp.switchChip
import com.tiantong.spark.app.ui.v2.comp.text
import com.tiantong.spark.app.ui.v2.nav.PageView
import com.tiantong.spark.app.ui.v2.nav.Shell
import com.tiantong.spark.app.ui.v2.state.AppState.BoardStats
import com.tiantong.spark.app.ui.v2.state.Membership
import com.tiantong.spark.app.ui.v2.theme.Tokens
import java.util.Date
import java.util.Locale

class HomeScreen(private val shell: Shell) : PageView {

    private val ctx = shell.context
    private var rootView: LinearLayout? = null

    override fun root(): View {
        val view = rootView ?: ctx.column().also { rootView = it }
        fill(view)
        return view
    }

    override fun refresh() {
        rootView?.let { fill(it) }
    }

    private fun fill(root: LinearLayout) {
        root.removeAllViews()
        val stats = shell.state.boardStats()
        root.addView(hero(stats))
        root.addView(segmentRow1(stats))
        root.addView(segmentRow2(stats))
        root.addView(listOfConversations())
        root.addView(explainCard())
    }

    private fun hero(stats: BoardStats): View {
        val state = shell.state
        val online = state.hostOnline()
        val enabled = state.config.enabled
        return Hero(
            ctx, "记录时间 ${recordTime()}",
            if (online) "抖音在线" else "抖音离线",
            if (online) Tokens.STATUS_OK else Tokens.STATUS_OFF,
        ).apply {
            metrics(
                HeroMetric("火花", stats.sparks),
                HeroMetric("已燃", stats.lit, Tokens.STATUS_OK),
                HeroMetric("待燃", stats.sparks - stats.lit, Tokens.STATUS_WAIT),
            )
            metrics(
                HeroMetric("自动发送", stats.auto), HeroMetric("固定发送", stats.fixedIn),
                HeroMetric("已发", stats.sent, Tokens.STATUS_OK), HeroMetric("已配文案", stats.auto - stats.missing),
                HeroMetric("不发送", stats.skipped, Tokens.STATUS_ALERT), HeroMetric("固定不发", stats.fixedOut),
                HeroMetric("待发", stats.pending, Tokens.STATUS_WAIT), HeroMetric("未配文案", stats.missing, Tokens.STATUS_ALERT),
                columns = 4,
            )
            if (stats.excluded > 0) note("规则未纳入 ${stats.excluded}")
            footer("自动续火花" to (if (enabled) "已开启" else "已关闭"), "下一轮" to (if (enabled) nextRound() else "—"))
        }
    }

    private fun recordTime(): String =
        if (shell.state.recordedAt() <= 0) "还没抓到" else
            TimeFmt.fmt("yyyy-MM-dd HH:mm", Date(shell.state.recordedAt()))

    private fun nextRound(): String {
        val hour = shell.state.config.alarmHour
        return if (hour < 0) "未设" else String.format(Locale.US, "%02d:%02d", hour, shell.state.config.alarmMinute)
    }

    private fun segmentRow1(stats: BoardStats): View {
        val state = shell.state
        val labels = listOf(
            "全部 ${stats.total}",
            "已燃 ${stats.lit}",
            "待互动 ${stats.waiting}",
            "待发 ${stats.pending}",
            "无火花 ${stats.total - stats.sparks}",
        )
        val selected = if (state.mstat >= 0) -1 else state.filter
        return seg(labels, selected, top = 10, bottom = 5) { index ->
            state.filter = index
            state.mstat = -1
            shell.rebuild()
        }
    }

    private fun segmentRow2(stats: BoardStats): View {
        val state = shell.state
        val labels = listOf("自动发送 ${stats.auto}", "不发送 ${stats.skipped}")
        return seg(labels, state.mstat, top = 0, bottom = 10) { index ->
            state.mstat = if (state.mstat == index) -1 else index
            shell.rebuild()
        }
    }

    private fun seg(
        labels: List<String>,
        selected: Int,
        top: Int,
        bottom: Int,
        onPick: (Int) -> Unit,
    ): LinearLayout =
        ctx.row().apply {
            layoutParams = ctx.lp(MATCH, WRAP, top = top, bottom = bottom)
            setPadding(ctx.dp(3), ctx.dp(3), ctx.dp(3), ctx.dp(3))
            background = ctx.shape(Tokens.SEG_BG, Tokens.R_MD)
            val compact = ctx.resources.configuration.screenWidthDp < 380 || labels.any { it.substringAfterLast(' ').length >= 3 }
            labels.forEachIndexed { index, label ->
                val on = index == selected
                addView(
                    ctx.text(if (compact) label.replace(' ', '\n') else label, 12f, if (on) Tokens.INK else Tokens.STATUS_LABEL, bold = on).apply {
                        gravity = Gravity.CENTER
                        setPadding(0, ctx.dp(7), 0, ctx.dp(7))
                        if (on) {
                            background = ctx.shape(Tokens.SURFACE, 9)
                            elevation = ctx.dpF(1.5f)
                        }
                        isClickable = true
                        setOnClickListener { onPick(index) }
                    },
                    ctx.lp(0, WRAP, 1f),
                )
            }
        }

    private fun listOfConversations(): View {
        val state = shell.state
        val member = state.mstat >= 0
        val items = state.listRows()
        val box = ctx.column().apply { rounded(Tokens.SURFACE, Tokens.R_LG, 1, Tokens.CARD_BORDER) }

        val ghosts = state.ghostsFor(state.mstat)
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
                box.addView(rowOf(snapshot, member))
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
                ctx.text(if (collapsed) "▸" else "▾", 13.5f, Tokens.INK_DIM, bold = true),
                ctx.lp(WRAP, WRAP, right = 7),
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
                ctx.text("已失联的会话", 14.5f, Tokens.INK_DIM, bold = true).apply { maxLines = 1 },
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
            sub.addView(tag("已失联", Tokens.MUTED, Tokens.MUTED_SOFT), ctx.lp(WRAP, WRAP, right = 5))
            sub.addView(
                ctx.text("· 尾号 " + id.takeLast(6), 12f, Tokens.INK_DIM).apply { maxLines = 1 },
                ctx.lp(0, WRAP, 1f, left = 0),
            )
            who.addView(sub, ctx.lp(MATCH, WRAP, top = 4))
            addView(who, ctx.lp(0, WRAP, 1f))
            addView(
                ruleButton("恢复规则", Tokens.OK, 0x0F12B886) {
                    state.setMembership(id, Membership.AUTO)
                    state.touchedId = null
                    shell.rebuild()
                },
                ctx.lp(WRAP, WRAP),
            )
        }
    }

    private fun emptyStateFor(): View {
        val state = shell.state
        return when {
            state.mstat == 0 && state.autoCount() == 0 ->
                ctx.emptyState(Tokens.Icon.CHECK, "自动发送名单是空的", "所有会话都被固定不发了吗")

            state.mstat == 1 && state.noSendCount() == 0 ->
                ctx.emptyState(Tokens.Icon.CHECK, "不发送名单是空的", "所有人都还会自动续火花")

            state.visible().isEmpty() ->
                ctx.emptyState(Tokens.Icon.INFO, "还没有会话数据", "进一次抖音，回来点右上角刷新")

            state.filter == 3 && state.todoCount() == 0 ->
                ctx.emptyState(Tokens.Icon.CHECK, "今天都续完了", "该续的 ${state.renewable().size} 个都已经发过，明天再来")

            state.filter == 4 ->
                ctx.emptyState(Tokens.Icon.FIRE, "没有无火花的会话", "所有会话的火花都还在")

            else -> ctx.emptyState(Tokens.Icon.SEARCH, "这一档没有人", "换一个查看条件试试")
        }
    }

    private fun rowOf(snapshot: ConversationSnapshot, member: Boolean): View {
        val state = shell.state
        val id = snapshot.conversationId

        return ctx.row().apply {
            gravity = Gravity.CENTER_VERTICAL
            setPadding(ctx.dp(15), ctx.dp(12), ctx.dp(15), ctx.dp(12))
            minimumHeight = ctx.dp(66)

            if (state.touchedId == id) background = ctx.shape(Tokens.OK_SOFT, Tokens.R_LG)
            isClickable = true
            setOnClickListener { shell.openEditor(conversationId = id) }

            addView(
                ImageView(ctx).apply {
                    AvatarLoader.load(ctx, this, snapshot.peerUid.ifBlank { id }, snapshot.displayName, 42)
                },
                ctx.lp(42, 42, right = 12),
            )

            val who = ctx.column()

            val nameRow = ctx.row().apply { gravity = Gravity.CENTER_VERTICAL }
            nameRow.addView(
                ctx.text(snapshot.displayName, 14.5f, Tokens.INK, bold = true).apply {
                    maxLines = 1
                    ellipsize = android.text.TextUtils.TruncateAt.END
                },
                ctx.lp(WRAP, WRAP, right = 6),
            )
            if (snapshot.hasSpark && snapshot.days > 0) {
                nameRow.addView(ctx.icon(Tokens.Icon.FIRE, 12f, Tokens.ACCENT), ctx.lp(WRAP, WRAP, right = 3))
                nameRow.addView(ctx.text("${snapshot.days}", 14.5f, Tokens.INK, bold = true))
                nameRow.addView(ctx.text("天", 14.5f, Tokens.INK, bold = true))
            }
            if (snapshot.isGroup) nameRow.addView(tag("群", Tokens.INFO, Tokens.INFO_SOFT), ctx.lp(WRAP, WRAP, left = 6))
            who.addView(nameRow, ctx.lp(MATCH, WRAP))

            val subRow = ctx.row().apply { gravity = Gravity.CENTER_VERTICAL }
            subRow.addView(memberTag(snapshot), ctx.lp(WRAP, WRAP, right = 5))
            subRow.addView(statusTag(snapshot), ctx.lp(WRAP, WRAP))
            if (state.noTextNeeded(snapshot)) {
                subRow.addView(tag("未配文案", Tokens.DANGER, 0x1AE5484D), ctx.lp(WRAP, WRAP, left = 5))
            }

            who.addView(subRow, ctx.lp(MATCH, WRAP, top = 4))

            addView(who, ctx.lp(0, WRAP, 1f))

            if (member) addView(rules(snapshot), ctx.lp(WRAP, WRAP, right = 8))
            addView(
                ctx.switchChip(state.isPicked(id), onToggle = { on ->
                    if (state.isPicked(id) != on) state.togglePick(id)
                    shell.rebuild()
                }),
                ctx.lp(44, 26),
            )
        }
    }

    private fun rules(snapshot: ConversationSnapshot): View {
        val state = shell.state
        val id = snapshot.conversationId
        val mode = state.membershipOf(id)
        val inList = state.inAutoList(snapshot)
        val box = ctx.column()

        if (mode != Membership.AUTO) {
            box.addView(
                ruleButton("恢复规则", Tokens.OK, 0x0F12B886) {
                    state.setMembership(id, Membership.AUTO)
                    state.touchedId = id
                    shell.rebuild()
                },
                ctx.lp(MATCH, WRAP, bottom = 4),
            )
        }
        if (inList && mode == Membership.AUTO) {

            box.addView(
                ruleButton("固定发", Tokens.ACCENT, 0x0EFE2C55) {
                    state.setMembership(id, Membership.RENEW)
                    state.touchedId = id
                    shell.rebuild()
                },
                ctx.lp(MATCH, WRAP, bottom = 4),
            )
        }
        if (inList) {
            box.addView(
                ruleButton("固定不发", 0xFF33363B.toInt(), 0x0B000000) {
                    state.setMembership(id, Membership.SKIP)
                    state.touchedId = id
                    shell.rebuild()
                },
                ctx.lp(MATCH, WRAP),
            )
        } else {
            box.addView(
                ruleButton("固定发", Tokens.ACCENT, 0x0EFE2C55) {
                    state.setMembership(id, Membership.RENEW)
                    state.touchedId = id
                    shell.rebuild()
                },
                ctx.lp(MATCH, WRAP),
            )
        }
        return box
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
            Membership.AUTO -> tag("规则", Tokens.INK_FAINT, 0x0B000000)
        }

    private fun statusTag(snapshot: ConversationSnapshot): TextView {
        val state = shell.state
        val sent = state.sentToday(snapshot.conversationId)
        return when {
            snapshot.kind() == SparkKind.NONE -> tag(SparkKind.NONE.label, Tokens.MUTED, Tokens.MUTED_SOFT)
            snapshot.state == 1 -> tag("已燃", Tokens.OK, Tokens.OK_SOFT)
            snapshot.state == 3 && snapshot.expireText.isNotBlank() ->
                tag(willVanishLabel(snapshot), Tokens.DANGER, Tokens.DANGER_SOFT)
            snapshot.state == 3 -> {
                val m = Regex("(\\d+)\\s*/\\s*(\\d+)").find(snapshot.flameText)
                val label = if (m != null) "重燃中 ${m.groupValues[1]}/${m.groupValues[2]}" else "重燃中"
                tag(label, 0xFFB45309.toInt(), Tokens.WARN_SOFT)
            }
            sent -> tag("待互动", Tokens.WARN, Tokens.WARN_SOFT)
            else -> tag("待发", Tokens.WARN, Tokens.WARN_SOFT)
        }
    }

    private fun willVanishLabel(snapshot: ConversationSnapshot): String {
        val days = Regex("(\\d+)\\s*天").find(snapshot.expireText)?.groupValues?.get(1)
        return if (days != null) "$days 天后消失" else "即将消失"
    }

    private fun tag(label: String, color: Int, tint: Int): TextView =
        ctx.badge(label, color, tint)

    private fun explainCard(): View {
        val box = ctx.card()
        box.addView(ctx.text("说明", Tokens.T_SECTION, Tokens.INK_DIM, bold = true))
        val lines = listOf(
            "未配文案：没写脚本、也没挂宏的会话（模板正文不参与判定），自动发送会跳过，主页手动勾选发送同样跳过。",
            "待燃包含所有有火花但尚未点燃的会话。已发按今日记录统计，待发含未配文案的会话。",
            "文案统计范围为自动发送名单。规则未纳入指有火花、未固定归属且被当前规则排除的会话。",
            "到期：火苗已断、抖音给了「N 天后消失」，就挂一整枚红色「N 天后消失」徽章；是否把这类救回来，由设置里的「续火花规则」决定。",
            "续火花规则：待发 / 待重燃 / 火花天数 / 群聊 / 发送时段都可自定义，但只决定“谁被自动续”，徽章永远显示抖音的真实状态。",
            "固定发：没火花也每天发 —— 想从头点亮没火花的人、或者已燃的大火花想额外兜底，都用这个。",
            "固定不发：永远不自动续，即使有火花、明天掉到待互动也不发；点「恢复规则」放回规则。",
            "自动发送名单只按火花和固定归属判定，跟今天发没发过无关，也不影响主页手动勾选发送。",
        )
        lines.forEach { line ->
            box.addView(
                ctx.text(line, 12f, Tokens.INK_DIM).apply { setLineSpacing(ctx.dpF(3f), 1f) },
                ctx.lp(MATCH, WRAP, top = 6),
            )
        }
        return box
    }
}
