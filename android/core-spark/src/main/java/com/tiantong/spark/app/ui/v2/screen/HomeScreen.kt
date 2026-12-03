package com.tiantong.spark.app.ui.v2.screen

import android.graphics.Canvas
import android.graphics.ColorFilter
import android.graphics.Outline
import android.graphics.Paint
import android.graphics.PixelFormat
import android.graphics.RadialGradient
import android.graphics.Shader
import android.graphics.drawable.Drawable
import android.view.Gravity
import android.view.View
import android.view.ViewOutlineProvider
import android.widget.FrameLayout
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.TextView
import com.tiantong.spark.app.config.model.ConversationSnapshot
import com.tiantong.spark.app.config.model.SparkKind
import com.tiantong.spark.app.ui.common.AvatarLoader
import com.tiantong.spark.app.ui.v2.comp.MATCH
import com.tiantong.spark.app.ui.v2.comp.WRAP
import com.tiantong.spark.app.ui.v2.comp.card
import com.tiantong.spark.app.ui.v2.comp.column
import com.tiantong.spark.app.ui.v2.comp.divider
import com.tiantong.spark.app.ui.v2.comp.dp
import com.tiantong.spark.app.ui.v2.comp.dpF
import com.tiantong.spark.app.ui.v2.comp.emptyState
import com.tiantong.spark.app.ui.v2.comp.gradient
import com.tiantong.spark.app.ui.v2.comp.icon
import com.tiantong.spark.app.ui.v2.comp.lp
import com.tiantong.spark.app.ui.v2.comp.row
import com.tiantong.spark.app.ui.v2.comp.shape
import com.tiantong.spark.app.ui.v2.comp.switchChip
import com.tiantong.spark.app.ui.v2.comp.text
import com.tiantong.spark.app.ui.v2.nav.PageView
import com.tiantong.spark.app.ui.v2.nav.Shell
import com.tiantong.spark.app.ui.v2.state.Membership
import com.tiantong.spark.app.ui.v2.theme.Tokens
import java.text.SimpleDateFormat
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
        root.addView(hero())
        root.addView(segmentRow1())
        root.addView(segmentRow2())
        root.addView(listOfConversations())
        root.addView(explainCard())
    }

    private fun hero(): View {
        val state = shell.state
        val autoRows = state.autoRows()
        val autoN = autoRows.size
        val fixedIn = state.fixedSendCount()
        val canLightIn = state.canLightInAutoCount()
        val sparkIn = (autoN - fixedIn - canLightIn).coerceAtLeast(0)
        val noN = state.noSendCount()

        val statRows = if (autoN > 0) autoRows else state.visible()
        val done = statRows.count { state.sentToday(it.conversationId) }
        val lit = statRows.count { it.state == 1 }

        val frame = FrameLayout(ctx).apply {
            background = ctx.gradient(Tokens.HERO_START, Tokens.HERO_END, Tokens.R_XL)
            clipToOutline = true
            outlineProvider = object : ViewOutlineProvider() {
                override fun getOutline(view: View, outline: Outline) {
                    outline.setRoundRect(0, 0, view.width, view.height, ctx.dpF(Tokens.R_XL.toFloat()))
                }
            }
            layoutParams = ctx.lp(MATCH, WRAP, top = 10, bottom = 12)
        }

        val glow = ctx.dp(170)
        frame.addView(
            View(ctx).apply { background = GlowDrawable(Tokens.ACCENT) },
            FrameLayout.LayoutParams(glow, glow).apply {
                gravity = Gravity.TOP or Gravity.END
                topMargin = -ctx.dp(50)
                rightMargin = -ctx.dp(40)
            },
        )

        val body = ctx.column().apply {
            setPadding(ctx.dp(18), ctx.dp(12), ctx.dp(18), ctx.dp(15))
        }
        frame.addView(body, FrameLayout.LayoutParams(MATCH, WRAP))

        body.addView(
            ctx.row().apply {
                gravity = Gravity.CENTER_VERTICAL
                val online = state.hostOnline()
                addView(
                    View(ctx).apply {
                        background = ctx.shape(if (online) 0xFF35D0A5.toInt() else 0xFF8A8F98.toInt(), 5)
                    },
                    ctx.lp(5, 5, right = 7),
                )
                addView(ctx.text("记录时间 ${recordTime()} · 抖音" + if (online) "在线" else "离线", 11.5f, Tokens.ON_HERO_DIM))
            },
        )

        body.addView(
            ctx.row().apply {
                addView(heroStat("$autoN", "自动发送", Gravity.START), ctx.lp(0, WRAP, 1f))
                addView(heroStat("$done", "已续", Gravity.CENTER_HORIZONTAL), ctx.lp(0, WRAP, 1f))
                addView(heroStat("$lit", "已燃", Gravity.END), ctx.lp(0, WRAP, 1f))
            },
            ctx.lp(MATCH, WRAP, top = 10),
        )

        body.addView(
            ctx.row().apply {
                gravity = Gravity.CENTER_VERTICAL
                addView(stat("固定发送", fixedIn), ctx.lp(WRAP, WRAP, right = 14))
                addView(stat("有火花", sparkIn), ctx.lp(WRAP, WRAP, right = 14))
                if (canLightIn > 0) addView(stat("可点亮", canLightIn), ctx.lp(WRAP, WRAP, right = 14))
                addView(stat("不会续", noN), ctx.lp(WRAP, WRAP))
            },
            ctx.lp(MATCH, WRAP, top = 8),
        )

        val hint = (if (state.config.enabled) "自动续火花已开启" else "自动续火花已关闭") +
            " · 下一轮 ${nextRound()}"
        body.addView(ctx.text(hint, 11.5f, 0x80FFFFFF.toInt()), ctx.lp(MATCH, WRAP, top = 4))
        return frame
    }

    private fun heroStat(value: String, suffix: String, gravity: Int = Gravity.CENTER_HORIZONTAL): View =
        ctx.column().apply {
            this.gravity = gravity
            addView(
                ctx.row().apply {
                    this.gravity = Gravity.BOTTOM
                    addView(ctx.text(value, 26f, Tokens.ON_HERO, bold = true))
                    addView(
                        ctx.text(suffix, 11.5f, Tokens.ON_HERO_FAINT, bold = true),
                        ctx.lp(WRAP, WRAP, left = 3, bottom = 3),
                    )
                },
                ctx.lp(WRAP, WRAP),
            )
        }

    private fun stat(label: String, value: Int): View =
        ctx.row().apply {
            gravity = Gravity.CENTER_VERTICAL
            addView(ctx.text(label, 11.5f, Tokens.ON_HERO_FAINT))
            addView(ctx.text(" $value", 11.5f, Tokens.ON_HERO, bold = true), ctx.lp(WRAP, WRAP, left = 2))
        }

    private fun recordTime(): String =
        if (shell.state.recordedAt() <= 0) "还没抓到" else
            SimpleDateFormat("MM-dd HH:mm", Locale.getDefault()).format(Date(shell.state.recordedAt()))

    private fun nextRound(): String {
        val hour = shell.state.config.alarmHour
        return if (hour < 0) "未设" else String.format(Locale.US, "%02d:%02d", hour, shell.state.config.alarmMinute)
    }

    private fun segmentRow1(): View {
        val state = shell.state
        val labels = listOf(
            "全部 ${state.visible().size}",
            "已燃 ${state.litCount()}",
            "待燃 ${state.waitingCount()}",
            "待续 ${state.todoCount()}",
            "无火花 ${state.deadCount()}",
        )
        val selected = if (state.mstat >= 0) -1 else state.filter
        return seg(labels, selected, top = 16, bottom = 5) { index ->
            state.filter = index
            state.mstat = -1
            shell.rebuild()
        }
    }

    private fun segmentRow2(): View {
        val state = shell.state
        val labels = listOf("自动发送 ${state.autoCount()}", "不发送 ${state.noSendCount()}")
        return seg(labels, state.mstat, top = 0, bottom = 12) { index ->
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
            labels.forEachIndexed { index, label ->
                val on = index == selected
                addView(
                    ctx.text(label, 13f, if (on) Tokens.INK else Tokens.INK_DIM, bold = on).apply {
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
        val box = ctx.column().apply { background = ctx.shape(Tokens.SURFACE, 18) }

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
                ruleButton("恢复默认", Tokens.OK, 0x0F12B886) {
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

            if (state.touchedId == id) background = ctx.shape(0x0F12B886, 18)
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
                subRow.addView(tag("无文案", Tokens.DANGER, 0x1AE5484D), ctx.lp(WRAP, WRAP, left = 5))
            }

            who.addView(subRow, ctx.lp(MATCH, WRAP, top = 4))

            addView(who, ctx.lp(0, WRAP, 1f))

            if (member) addView(rules(snapshot), ctx.lp(WRAP, WRAP, right = 8))
            addView(
                ctx.switchChip(state.isPicked(id)) { on ->
                    if (state.isPicked(id) != on) state.togglePick(id)
                    shell.rebuild()
                },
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
                ruleButton("恢复默认", Tokens.OK, 0x0F12B886) {
                    state.setMembership(id, Membership.AUTO)
                    state.touchedId = id
                    shell.rebuild()
                },
                ctx.lp(MATCH, WRAP, bottom = 4),
            )
        }
        if (inList && mode == Membership.AUTO) {

            box.addView(
                ruleButton("固定发送", Tokens.ACCENT, 0x0EFE2C55) {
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
                ruleButton("固定发送", Tokens.ACCENT, 0x0EFE2C55) {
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
            Membership.RENEW -> tag("固定发送", Tokens.OK, 0x1712B886)
            Membership.SKIP -> tag("固定不发", 0xFF33363B.toInt(), 0x12000000)
            Membership.AUTO -> tag("默认", Tokens.INK_FAINT, 0x0B000000)
        }

    private fun statusTag(snapshot: ConversationSnapshot): TextView {
        val state = shell.state
        val sent = state.sentToday(snapshot.conversationId)
        return when {
            snapshot.kind() == SparkKind.LIGHTABLE -> tag(SparkKind.LIGHTABLE.label, Tokens.INFO, Tokens.INFO_SOFT)
            snapshot.kind() == SparkKind.NONE -> tag(SparkKind.NONE.label, Tokens.MUTED, Tokens.MUTED_SOFT)
            snapshot.state == 1 -> tag("已燃", Tokens.OK, Tokens.OK_SOFT)
            snapshot.state == 3 && snapshot.expireText.isNotBlank() ->
                tag(willVanishLabel(snapshot), Tokens.DANGER, Tokens.DANGER_SOFT)
            snapshot.state == 3 -> {
                val m = Regex("(\\d+)\\s*/\\s*(\\d+)").find(snapshot.flameText)
                val label = if (m != null) "重燃中 ${m.groupValues[1]}/${m.groupValues[2]}" else "重燃中"
                tag(label, 0xFFB45309.toInt(), Tokens.WARN_SOFT)
            }
            snapshot.hasSpark && snapshot.state < 1 -> tag(willVanishLabel(snapshot), Tokens.DANGER, Tokens.DANGER_SOFT)
            sent -> tag("待燃", Tokens.WARN, Tokens.WARN_SOFT)
            else -> tag("待续", Tokens.WARN, Tokens.WARN_SOFT)
        }
    }

    private fun willVanishLabel(snapshot: ConversationSnapshot): String {
        val days = Regex("(\\d+)\\s*天").find(snapshot.expireText)?.groupValues?.get(1)
        return if (days != null) "$days 天后消失" else "即将消失"
    }

    private fun tag(label: String, color: Int, tint: Int): TextView =
        ctx.text(label, 10.5f, color, bold = true).apply {
            setPadding(ctx.dp(7), ctx.dp(2), ctx.dp(7), ctx.dp(2))
            background = ctx.shape(tint, 6)
        }

    @Suppress("UNUSED_PARAMETER")
    private fun subtitle(snapshot: ConversationSnapshot): String {
        return ""
    }

    private fun explainCard(): View {
        val box = ctx.card()
        box.addView(ctx.text("说明", Tokens.T_SECTION, Tokens.INK_DIM, bold = true))
        val lines = listOf(
            "无文案：没写脚本、也没挂宏的会话（模板正文不参与判定），自动发送会跳过，主页手动勾选发送同样跳过。",
            "默认：已燃 / 待燃 一定在名单里，每天自动续一次 —— 已燃只是今天续过了，明天照样续。",
            "到期：火苗已断、抖音给了「N 天后消失」，就挂一整枚红色「N 天后消失」徽章；是否把这类救回来，由设置里的「续火花规则」决定。",
            "规则：待续 / 待重燃 / 可点亮 / 火花天数 / 群聊 / 每日上限 / 发送时段都可自定义，但只决定“谁被自动续”，徽章永远显示抖音的真实状态。",
            "固定发送：没火花也每天发 —— 想从头点亮没火花的人、或者已燃的大火花想额外兜底，都用这个。",
            "固定不发：永远不自动续，即使有火花、明天掉到待燃也不发；点「恢复默认」放回默认。",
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

private class GlowDrawable(private val color: Int) : Drawable() {

    private val paint = Paint(Paint.ANTI_ALIAS_FLAG).apply { isDither = true }

    override fun draw(canvas: Canvas) {
        val r = bounds.width().coerceAtMost(bounds.height()) / 2f
        if (r <= 0f) return
        paint.shader = RadialGradient(
            bounds.exactCenterX(),
            bounds.exactCenterY(),
            r,
            intArrayOf((color and 0x00FFFFFF) or 0x8C000000.toInt(), color and 0x00FFFFFF),
            floatArrayOf(0f, 1f),
            Shader.TileMode.CLAMP,
        )
        canvas.drawCircle(bounds.exactCenterX(), bounds.exactCenterY(), r, paint)
    }

    override fun setAlpha(alpha: Int) {
        paint.alpha = alpha
    }

    override fun setColorFilter(colorFilter: ColorFilter?) {
        paint.colorFilter = colorFilter
    }

    @Deprecated("Deprecated in Java")
    override fun getOpacity(): Int = PixelFormat.TRANSLUCENT
}
