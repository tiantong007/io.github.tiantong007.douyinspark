package com.tiantong.spark.app.ui.v2.sheet

import android.view.View
import com.tiantong.spark.R
import com.tiantong.spark.app.config.SparkConfig
import com.tiantong.spark.app.config.model.ConversationTemplate
import com.tiantong.spark.app.config.model.TemplateGroup
import com.tiantong.spark.app.ui.v2.comp.*
import com.tiantong.spark.app.ui.v2.nav.Page
import com.tiantong.spark.app.ui.v2.nav.Shell
import com.tiantong.spark.app.ui.v2.theme.Tokens
import com.tiantong.spark.host.bridge.scriptFor

internal object BatchSheet {
    fun review(shell: Shell, ids: List<String>, pendingOnly: Boolean) {
        if (ids.isEmpty()) return
        val ctx = shell.context
        val state = shell.state
        val config = state.config
        val today = state.today()
        val programs = ids.associateWith { scriptFor(config, it) }
        val ready = programs.filterValues { it.isNotBlank() }.keys.toList()
        val missing = ids - ready.toSet()
        val repeat = ready.count(state::sentToday)
        val hint = buildString {
            append("可发送 ${ready.size} 个 · 跳过 ${missing.size} 个。点名称查看消息效果。")
            if (!pendingOnly) append("手动发送不受自动开关和名单限制。")
            if (repeat > 0) append("其中 $repeat 个会话今天已发，继续会重复发送。")
        }
        val sheet = Sheet.open(shell.activity, "确认发送预览", hint) { body ->
            for (id in ids) {
                val name = config.conversationLabel(id)
                val program = programs.getValue(id)
                if (program.isBlank()) {
                    body.addView(ctx.text("$name · 缺文案，跳过", 14f, Tokens.WARN), ctx.lp(MATCH, WRAP, top = 10, bottom = 10))
                } else {
                    val preview = ctx.column().apply { visibility = View.GONE }
                    val arrow = ctx.lineIcon(R.drawable.line_down, Tokens.INK_DIM)
                    fun toggle() {
                        if (preview.childCount == 0) PreviewSheet.inline(ctx, preview, program, id, config)
                        preview.visibility = if (preview.visibility == View.GONE) View.VISIBLE else View.GONE
                        arrow.rotation = if (preview.visibility == View.VISIBLE) 180f else 0f
                    }
                    body.addView(ctx.row().apply {
                        val heading = config.snapshot(id)?.let { ConversationHeading(ctx, it) } ?: ctx.text(name, 14f, Tokens.INK, true)
                        addView(heading, ctx.lp(0, WRAP, 1f))
                        if (state.sentToday(id)) addView(ctx.badge("今天已发", Tokens.DANGER, Tokens.DANGER_SOFT))
                        addView(arrow, ctx.lp(16, 16, left = 6))
                        setOnClickListener { toggle() }
                    }, ctx.lp(MATCH, 48))
                    body.addView(preview)
                    if (ids.size == 1) toggle()
                }
                body.addView(ctx.divider())
            }
        }
        if (missing.isNotEmpty()) {
            sheet.footerButton("补齐文案", false) {
                it.dismiss()
                assign(shell, missing, missingOnly = true)
            }
        } else sheet.footerButton("取消", false) { it.dismiss() }
        if (ready.isEmpty()) {
            sheet.footerButton("返回") { it.dismiss() }
            return
        }
        sheet.footerButton("确认发送 ${ready.size} 个") {
            it.dismiss()
            state.reload()
            val allowed = (if (pendingOnly) state.pending() else state.visible()).mapTo(hashSetOf()) { row -> row.conversationId }
            val fresh = state.config
            if (fresh.roster.owner != config.roster.owner || state.today() != today || ready.any { id ->
                    id !in allowed || fresh.sentDays[id] != config.sentDays[id] ||
                        fresh.conversation(id) != config.conversation(id) || scriptFor(fresh, id) != programs[id]
                }) {
                shell.say("名单或文案已变化，请重新预览")
            } else {
                shell.sendNow(ready)
                state.endBatch()
            }
            shell.rebuild()
        }
    }

    fun assign(shell: Shell, ids: List<String>, initial: TemplateGroup? = null, missingOnly: Boolean = false) {
        if (ids.isEmpty()) return
        val ctx = shell.context
        val config = shell.state.config
        val selected = initial ?: config.groups.firstOrNull()
        lateinit var sheet: Sheet
        sheet = Sheet.open(shell.activity, "批量套用模板", "已选 ${ids.size} 个会话") { body ->
            body.addView(ctx.text(ids.joinToString("、", transform = config::conversationLabel), 13f, Tokens.CONTROL_INK))
            if (selected == null) {
                body.addView(ctx.text("还没有模板，请先创建一份文案。", 14f, Tokens.INK), ctx.lp(MATCH, WRAP, top = 12))
            } else {
                if (ids.any(shell.state::hasScript)) {
                    body.addView(ctx.note("将覆盖所选会话的原文案。", Tokens.DANGER, Tokens.DANGER_SOFT), ctx.lp(MATCH, WRAP, top = 10))
                }
                for (group in config.groups) {
                    val active = group.id == selected.id
                    body.addView(ctx.choiceRow(group.name, active) {
                        if (!active) {
                            sheet.dismiss()
                            assign(shell, ids, group, missingOnly)
                        }
                    })
                }
                body.addView(ctx.text("用 ${config.conversationLabel(ids.first())} 的资料预览", 12f, Tokens.INK_DIM))
                val sample = config.withTemplate(selected, setOf(ids.first()))
                PreviewSheet.inline(ctx, body, scriptFor(sample, ids.first()), ids.first(), sample)
            }
        }
        sheet.footerButton("取消", false) { it.dismiss() }
        if (selected == null) {
            sheet.footerButton("去创建模板") {
                it.dismiss()
                shell.go(Page.TEMPLATES)
                shell.openEditor(templateId = "")
            }
            return
        }
        sheet.footerButton("应用到 ${ids.size} 个会话") {
            if (selected.body.isBlank() && config.macrosFor(listOf(selected.id)).isEmpty()) {
                shell.say("请先填写模板文案")
                return@footerButton
            }
            it.dismiss()
            apply(shell, config, selected, ids.toSet(), missingOnly)
        }
    }

    fun apply(shell: Shell, original: SparkConfig, group: TemplateGroup, ids: Set<String>, missingOnly: Boolean = false) {
        val ok = shell.state.update { fresh ->
            check(fresh.roster.owner == original.roster.owner && fresh.group(group.id) == group)
            check(ids.all { id ->
                fresh.snapshot(id)?.isHidden == false && fresh.conversation(id) == original.conversation(id) &&
                    (!missingOnly || scriptFor(fresh, id).isBlank())
            })
            fresh.withTemplate(group, ids)
        }
        if (ok) {
            shell.state.endBatch()
            shell.say("已更新 ${ids.size} 个会话的文案")
        } else shell.say("未保存，请刷新名单和模板后重试")
        shell.rebuild()
    }
}

internal fun SparkConfig.withTemplate(group: TemplateGroup, ids: Set<String>): SparkConfig {
    val stamp = System.currentTimeMillis()
    val hash = group.bodyHash
    val existing = conversations.associateBy { it.conversationId }
    val copies = ids.map { id ->
        existing[id]?.copy(inheritFrom = group.id, body = group.body, parentHashAtSync = hash, autoSync = true, updatedAt = stamp)
            ?: ConversationTemplate(id, group.id, group.body, hash, autoSync = true, updatedAt = stamp)
    }
    return copy(conversations = conversations.filterNot { it.conversationId in ids } + copies)
}
