package com.tiantong.spark.app.ui.v2.screen

import android.text.TextUtils
import android.view.Gravity
import android.view.View
import android.widget.HorizontalScrollView
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView
import com.tiantong.spark.R
import com.tiantong.spark.app.ui.common.AvatarLoader
import com.tiantong.spark.app.config.BuiltinTemplates
import com.tiantong.spark.app.config.model.ConversationSnapshot
import com.tiantong.spark.app.config.model.TemplateGroup
import com.tiantong.spark.app.ui.v2.comp.*
import com.tiantong.spark.app.ui.v2.nav.PageView
import com.tiantong.spark.app.ui.v2.nav.Shell
import com.tiantong.spark.app.ui.v2.sheet.BatchSheet
import com.tiantong.spark.app.ui.v2.sheet.PreviewSheet
import com.tiantong.spark.app.ui.v2.theme.Tokens
import java.util.UUID

class TemplatesScreen(private val shell: Shell) : PageView {

    private val ctx = shell.context
    private var rootView: LinearLayout? = null

    override fun root(): View = rootView ?: ctx.column().also { rootView = it }

    override fun refresh() {
        rootView?.let { fill(it) }
    }

    private var builtin = false
    private var selectedId: String? = null
    private var sampleId: String? = null
    private var source = false

    private fun fill(root: LinearLayout) {
        root.removeAllViews()
        val state = shell.state
        val config = state.config
        state.selectedTemplate?.let {
            selectedId = it
            state.selectedTemplate = null
            builtin = false
            source = false
        }
        val library = BuiltinTemplates.ALL
        val groups = config.groups
        root.addView(ctx.row().apply {
            addView(ctx.chips(listOf("我的模板 ${groups.size}", "内置模板 ${library.size}"), if (builtin) 1 else 0) {
                builtin = it == 1
                selectedId = null
                source = false
                refresh()
            }, ctx.lp(0, WRAP, 1f))
        }, ctx.lp(MATCH, WRAP, top = 2, bottom = 18))

        val items = if (builtin) library.map { it.id to it.name } else groups.map { it.id to it.name }
        if (items.isEmpty()) {
            root.addView(ctx.emptyState(Tokens.Icon.TEMPLATE, "还没有模板", "从内置模板复制一份，或点「新建」。"))
            return
        }
        val selected = items.indexOfFirst { it.first == selectedId }.coerceAtLeast(0)
        selectedId = items[selected].first
        val strip = ctx.row()
        val scrollable = items.size > 2
        val width = ((ctx.resources.configuration.screenWidthDp - 32) * 0.44f).toInt().coerceIn(126, 188)
        items.forEachIndexed { index, (id, name) ->
            val label = if (builtin) "内置模板" else "${config.membersOf(id).size} 个会话使用"
            val program = if (builtin) library[index].body else groups[index].body
            val tile = templateTile(name, label, program, index == selected, items.size == 1)
            tile.setOnClickListener { selectedId = id; source = false; refresh() }
            val gap = if (index == 0) 0 else 10
            strip.addView(tile, if (scrollable) ctx.lp(width, WRAP, left = gap) else ctx.lp(0, WRAP, 1f, left = gap))
        }
        if (scrollable) {
            root.addView(HorizontalScrollView(ctx).apply {
                isHorizontalScrollBarEnabled = false
                addView(strip)
                post { scrollTo(strip.getChildAt(selected).left, 0) }
            }, ctx.lp(MATCH, WRAP))
        } else {
            root.addView(strip)
        }
        val group = if (builtin) null else groups[selected]
        val body = group?.body ?: library[selected].body
        val title = items[selected].second.ifBlank { "未命名模板" }
        val card = ctx.card(14).apply {
            if (ctx.resources.configuration.screenWidthDp < 360) setPadding(ctx.dp(10), paddingTop, ctx.dp(10), paddingBottom)
        }
        root.addView(card, ctx.lp(MATCH, WRAP, top = 14))
        card.addView(ctx.row().apply {
            addView(ctx.text(title, 15f, Tokens.INK, bold = true).apply {
                maxLines = 2
                ellipsize = TextUtils.TruncateAt.END
            }, ctx.lp(0, WRAP, 1f))
            addView(ctx.row().apply {
                addView(ctx.text(if (source) "看消息效果" else "看模板正文", 12.5f, Tokens.ACCENT_INK, bold = true))
                addView(ctx.lineIcon(R.drawable.line_swap, Tokens.ACCENT_INK), ctx.lp(14, 14, left = 4))
                setOnClickListener { source = !source; refresh() }
            }, ctx.lp(WRAP, 38, left = 8))
        })
        if (builtin) card.addView(ctx.text(library[selected].desc, 12f, Tokens.INK_DIM))
        if (source) {
            card.addView(ctx.mono(body.ifBlank { "尚未填写文案" }, 12f, Tokens.EDITOR_TEXT).apply {
                setPadding(ctx.dp(12), ctx.dp(10), ctx.dp(12), ctx.dp(10))
                background = ctx.shape(Tokens.EDITOR_BG, 14)
            }, ctx.lp(MATCH, WRAP, top = 8))
        } else {
            val samples = state.visible()
            val sample = samples.firstOrNull { it.conversationId == sampleId } ?: samples.firstOrNull()
            if (sample != null) {
                card.addView(sampleRow(sample, preview = true).apply {
                    contentDescription = "选择预览会话"
                    setOnClickListener { pickSample(samples, sample.conversationId) }
                }, ctx.lp(MATCH, WRAP, top = 8, bottom = 2))
            } else {
                card.addView(ctx.text("暂用示例资料预览", 12f, Tokens.INK_DIM))
            }
            val program = if (group == null) body else config.composeProgram(body, config.macrosForTemplate(group.id))
            PreviewSheet.inline(ctx, card, program, sample?.conversationId, config)
        }
        if (group == null) {
            card.addView(ctx.miniButton("用这个建模板", primary = true) { createFrom(title, body) }, ctx.lp(MATCH, WRAP, top = 10))
            return
        }
        card.addView(ctx.row().apply {
            addView(cardAction("编辑", Tokens.ON_ACCENT, Tokens.ACCENT) {
                shell.openEditor(templateId = group.id)
            }, ctx.lp(0, WRAP, 1f))
            addView(cardAction("克隆", Tokens.CONTROL_INK, Tokens.SEG_BG) { cloneTo(group) }, ctx.lp(0, WRAP, 1f, left = 5))
            addView(cardAction("重命名", Tokens.CONTROL_INK, Tokens.SEG_BG) { rename(group) }, ctx.lp(0, WRAP, 1f, left = 5))
            addView(cardAction("删除", Tokens.DANGER, Tokens.DANGER_SOFT) { remove(group) }, ctx.lp(0, WRAP, 1f, left = 5))
        }, ctx.lp(MATCH, WRAP, top = 10))
        val missing = state.pending().filter(state::noTextNeeded)
        if (missing.isNotEmpty()) {
            root.addView(ctx.nextAction("用此模板补齐 ${missing.size} 个待发会话") {
                BatchSheet.assign(shell, missing.map { it.conversationId }, group, missingOnly = true)
            }, ctx.lp(MATCH, WRAP, top = 10))
        }
    }

    private fun cardAction(label: String, color: Int, tint: Int, onClick: () -> Unit): TextView =
        ctx.text(label, 11.5f, color, bold = true).apply {
            gravity = Gravity.CENTER
            setPadding(ctx.dp(2), ctx.dp(10), ctx.dp(2), ctx.dp(10))
            background = ctx.shape(tint, 10).apply {
                if (tint != Tokens.SEG_BG) setStroke(ctx.dp(1), (color and 0x00FFFFFF) or 0x42000000)
            }
            maxLines = 1
            isClickable = true
            setOnClickListener { onClick() }
        }

    private fun templateTile(name: String, label: String, program: String, active: Boolean, single: Boolean): LinearLayout {
        val compact = ctx.resources.configuration.screenWidthDp < 360
        val pad = ctx.dp(if (compact) 8 else 12)
        val tile = if (single) ctx.row() else ctx.column()
        tile.isSelected = active
        tile.background = (if (active) ctx.gradient(0xFFFFF5ED.toInt(), 0xFFFFE9DA.toInt(), Tokens.R_LG)
            else ctx.shape(Tokens.SURFACE, Tokens.R_LG)).apply {
            setStroke(ctx.dp(1), if (active) Tokens.ACCENT else Tokens.CARD_BORDER)
        }
        tile.setPadding(pad, ctx.dp(13), pad, ctx.dp(13))
        tile.minimumHeight = ctx.dp(if (single) 66 else if (compact) 90 else 105)
        val sticker = isStickerTemplate(program)
        val mark = ctx.lineIcon(
            if (sticker) R.drawable.line_flame else R.drawable.line_templates,
            when { active -> Tokens.ON_ACCENT; sticker -> Tokens.ACCENT; else -> Tokens.INFO },
        ).apply {
            val inset = ctx.dp(6)
            setPadding(inset, inset, inset, inset)
            background = ctx.shape(when { active -> Tokens.ACCENT; sticker -> Tokens.ACCENT_SOFT; else -> Tokens.INFO_SOFT }, 10)
        }
        val size = if (compact) 26 else 30
        val info = ctx.column().apply {
            addView(ctx.text(name.ifBlank { "未命名模板" }, if (compact) 12f else 14f,
                if (active) 0xFF8C3316.toInt() else Tokens.INK, bold = true).apply {
                maxLines = 1
                ellipsize = TextUtils.TruncateAt.END
            }, ctx.lp(MATCH, WRAP))
            addView(ctx.text(label, 11.5f, Tokens.INK_DIM).apply {
                maxLines = 1
                ellipsize = TextUtils.TruncateAt.END
            }, ctx.lp(MATCH, WRAP, top = 2))
        }
        if (single) {
            tile.addView(mark, ctx.lp(size, size))
            tile.addView(info, ctx.lp(0, WRAP, 1f, left = 10))
            tile.addView(ctx.selectionDot(active), ctx.lp(18, 18, left = 8))
        } else {
            tile.addView(ctx.row().apply {
                addView(mark, ctx.lp(size, size))
                addView(View(ctx), ctx.lp(0, 1, 1f))
                addView(ctx.selectionDot(active), ctx.lp(18, 18))
            })
            tile.addView(info, ctx.lp(MATCH, WRAP, top = if (compact) 5 else 9))
        }
        return tile
    }

    private fun sampleLabel(row: ConversationSnapshot): String =
        (if (row.isGroup) "群聊" else "好友") + " · " + when {
            !row.confirmed -> "待确认"
            row.hasSpark -> "火花 ${row.days} 天"
            else -> "无火花"
        }

    private fun sampleRow(row: ConversationSnapshot, preview: Boolean = false, active: Boolean = false): LinearLayout =
        ctx.row().apply {
            isSelected = active
            setPadding(ctx.dp(10), ctx.dp(10), ctx.dp(10), ctx.dp(10))
            val tint = when {
                preview -> Tokens.WELL
                active -> Tokens.ACCENT_SOFT
                else -> Tokens.SURFACE
            }
            background = ctx.shape(tint, 14)
            addView(ImageView(ctx).apply {
                AvatarLoader.load(ctx, this, row.peerUid.ifBlank { row.conversationId }, row.displayName, 36)
            }, ctx.lp(36, 36, right = 10))
            addView(ctx.column().apply {
                addView(ConversationHeading(ctx, row), ctx.lp(MATCH, WRAP))
                val detail = if (preview) "预览会话" else if (row.isGroup) "群聊" else "好友"
                addView(ctx.text(detail, 11.5f, Tokens.INK_DIM), ctx.lp(MATCH, WRAP, top = 2))
            }, ctx.lp(0, WRAP, 1f))
            if (preview) {
                addView(ctx.text("切换", 12f, Tokens.ACCENT_INK, bold = true), ctx.lp(WRAP, WRAP, left = 6))
                addView(ctx.lineIcon(R.drawable.line_down, Tokens.ACCENT_INK), ctx.lp(14, 14, left = 3))
            } else {
                addView(ctx.selectionDot(active), ctx.lp(18, 18, left = 8))
            }
        }

    private fun pickSample(samples: List<ConversationSnapshot>, currentId: String) {
        lateinit var sheet: Sheet
        sheet = Sheet.open(shell.activity, "选择预览会话", "只用于预览消息，不会更改发送对象。", scrollBody = false) { body ->
            val list = ctx.column()
            val scroll = ScrollView(ctx).apply { addView(list) }
            fun draw(query: String) {
                val key = query.trim()
                scroll.scrollTo(0, 0)
                list.removeAllViews()
                val rows = samples.filter {
                    key.isBlank() || "${it.displayName} ${sampleLabel(it)}".contains(key, ignoreCase = true)
                }
                if (rows.isEmpty()) {
                    list.addView(ctx.emptyState(Tokens.Icon.SEARCH, "没有匹配的会话", "换个关键词试试"))
                    return
                }
                rows.forEach { row ->
                    list.addView(sampleRow(row, active = row.conversationId == currentId).apply {
                        setOnClickListener { sampleId = row.conversationId; sheet.dismiss(); refresh() }
                    }, ctx.lp(MATCH, WRAP, bottom = 5))
                }
            }
            body.addView(ctx.searchField("搜索昵称或群聊", onChange = ::draw), ctx.lp(MATCH, Tokens.SEARCH_HEIGHT, bottom = 10))
            body.addView(scroll, ctx.lp(MATCH, WRAP))
            draw("")
        }
    }

    private fun createFrom(name: String, body: String) {
        val id = UUID.randomUUID().toString()
        val saved = shell.state.update { config ->
            config.copy(
                groups = config.groups + TemplateGroup(
                    id = id,
                    name = name + " 副本",
                    body = body,
                    updatedAt = System.currentTimeMillis(),
                ),
            )
        }
        if (!saved) return shell.say("模板保存失败")
        builtin = false
        source = false
        selectedId = id
        shell.context.tip("已新建模板")
        shell.rebuild()
    }

    private fun rename(group: TemplateGroup) {
        shell.activity.prompt("重命名模板", "模板名称", group.name) { name ->
            val ok = shell.state.update { config ->
                check(config.group(group.id) != null)
                config.copy(groups = config.groups.map {
                    if (it.id == group.id) it.copy(name = name, updatedAt = System.currentTimeMillis()) else it
                })
            }
            if (!ok) ctx.tip("模板已变化或保存失败，请刷新后重试")
            shell.rebuild()
        }
    }

    private fun remove(group: TemplateGroup) {
        val members = shell.state.config.membersOf(group.id)
        val message = if (members.isEmpty()) "确定删除「${group.name}」？" else
            "「${group.name}」有 ${members.size} 个会话在继承。删除后这些会话保留各自的文案副本。"
        shell.activity.confirm("删除模板", message, "删除", danger = true) {
            val ok = shell.state.update { config ->
                check(config.group(group.id) == group && config.membersOf(group.id) == members)
                config.copy(groups = config.groups.filterNot { it.id == group.id })
            }
            ctx.tip(if (ok) "已删除" else "模板或继承关系已变化，请刷新后重试")
            shell.rebuild()
        }
    }

    private fun cloneTo(group: TemplateGroup) {
        val config = shell.state.config
        val targets = shell.state.visible()
        if (targets.isEmpty()) {
            ctx.tip("还没有会话快照，先进一次抖音")
            return
        }
        val groups = com.tiantong.spark.app.ui.v2.state.SparkGroup.entries
        val picked = targets.filter { config.inheritKey(it.conversationId) == group.id }
            .mapTo(linkedSetOf()) { it.conversationId }
        var filter = 0
        var query = ""
        var current = targets
        val count = ctx.text("", 12f, Tokens.INK_DIM)
        val list = ctx.column()
        val scroll = ScrollView(ctx).apply { addView(list) }
        val tabs = ctx.column()
        lateinit var positive: TextView
        fun sync() {
            count.text = "已选 ${picked.size} 个 · 本组 ${current.size} 个"
            positive.text = "克隆到 ${picked.size} 个会话"
            positive.isEnabled = picked.isNotEmpty()
            positive.alpha = if (picked.isEmpty()) 0.4f else 1f
        }
        fun draw() {
            current = targets.filter {
                groups[filter].accepts(it) && "${it.displayName} ${sampleLabel(it)}".contains(query, true)
            }
            list.removeAllViews()
            if (current.isEmpty()) list.addView(ctx.emptyState(Tokens.Icon.SEARCH, "没有匹配的会话"))
            current.forEach { target ->
                val id = target.conversationId
                list.addView(sampleRow(target, active = id in picked).apply {
                    if (config.inheritKey(id) == group.id) {
                        addView(ctx.badge("已继承", Tokens.OK, Tokens.OK_SOFT), 2, ctx.lp(WRAP, WRAP, left = 4))
                    }
                    setOnClickListener {
                        if (!picked.add(id)) picked.remove(id)
                        draw()
                    }
                }, ctx.lp(MATCH, WRAP, bottom = 4))
            }
            sync()
        }
        fun drawTabs() {
            tabs.removeAllViews()
            tabs.addView(ctx.chips(groups.map { it.label }, filter) {
                filter = it
                drawTabs()
                scroll.scrollTo(0, 0)
                draw()
            }, ctx.lp(MATCH, WRAP, top = 8))
        }
        val sheet = Sheet.open(shell.activity, "克隆「${group.name}」", "将覆盖所选会话的原文案。切换分组或搜索会保留勾选。", scrollBody = false) { body ->
            body.addView(ctx.searchField("搜索昵称或群聊") {
                query = it.trim()
                scroll.scrollTo(0, 0)
                draw()
            })
            body.addView(tabs)
            body.addView(ctx.row().apply {
                addView(count, ctx.lp(0, WRAP, 1f))
                addView(ctx.textAction("全选本组") { current.forEach { picked.add(it.conversationId) }; draw() })
                addView(ctx.textAction("清空", Tokens.INK_DIM) { picked.clear(); draw() })
            })
            body.addView(scroll, ctx.lp(MATCH, 0, 1f))
        }
        sheet.footerButton("取消", false) { it.dismiss() }
        positive = sheet.footerButton("克隆") {
            if (picked.isNotEmpty()) {
                it.dismiss()
                BatchSheet.apply(shell, config, group, picked.toSet())
            }
        }
        drawTabs()
        draw()
    }
}
