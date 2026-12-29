package com.tiantong.spark.app.ui.v2.sheet

import android.text.TextWatcher
import android.view.Gravity
import android.view.View
import android.widget.EditText
import android.widget.LinearLayout
import com.tiantong.spark.R
import com.tiantong.spark.app.config.Hash
import com.tiantong.spark.app.config.SparkConfig
import com.tiantong.spark.app.config.EmojiImages
import com.tiantong.spark.app.config.model.ConversationTemplate
import com.tiantong.spark.app.config.model.TemplateGroup
import com.tiantong.spark.app.ui.v2.comp.*
import com.tiantong.spark.app.ui.v2.nav.Shell
import com.tiantong.spark.app.ui.v2.theme.Tokens
import java.util.UUID

private val CODE_FENCE_RE = Regex("^```[a-zA-Z]*\\s*$", RegexOption.MULTILINE)

object EditorSheet {

    private const val DEFAULT_BODY = "ctx.result.push({ type: \"emoji\", name: \"续火花\" });"

    private val VAR_GROUPS = listOf(
        "时间" to listOf(
            Triple("date", "ctx.builtin.date", "今天日期，如 2026-11-26"),
            Triple("time", "ctx.builtin.time", "当前时间，如 22:14"),
            Triple("weekday", "ctx.builtin.weekday", "星期几"),
            Triple("timestamp", "ctx.builtin.timestamp", "Unix 时间戳（毫秒）"),
        ),
        "对方" to listOf(
            Triple("nickname", "ctx.io.nickname", "对方昵称"),
            Triple("remark", "ctx.io.remark", "对方备注名"),
            Triple("name", "ctx.io.name", "显示名（备注优先）"),
            Triple("days", "ctx.io.days", "火花天数"),
        ),
        "会话" to listOf(
            Triple("state", "ctx.io.state", "火花状态数字（1 已燃 / 2 待互动 / 3 重燃中）"),
            Triple("stateText", "ctx.io.stateText", "状态文字，如 待发 / 已燃"),
            Triple("peerUid", "ctx.io.peerUid", "对方 UID"),
            Triple("id", "ctx.io.id", "会话 ID（UUID）"),
        ),
    )

    private fun normalize(text: String): String {
        val cleaned = text
            .replace("\u200B", "")
            .replace("\u200C", "")
            .replace("\u200D", "")
            .replace("\uFEFF", "")
            .replace('\u201C', '"')
            .replace('\u201D', '"')
            .replace('\u2018', '\'')
            .replace('\u2019', '\'')
        return CODE_FENCE_RE.replace(cleaned, "").trim()
    }

    fun open(shell: Shell, conversationId: String? = null, templateId: String? = null) {
        val activity = shell.activity
        val context = shell.context
        val config = shell.state.config
        val group = templateId?.let { config.group(it) }
        val conversation = conversationId?.let { config.conversation(it) }
        val snapshot = conversationId?.let { config.snapshot(it) }
        val isNewTemplate = templateId != null && group == null

        val title = when {
            conversationId != null -> "编辑脚本"
            isNewTemplate -> "新建模板"
            else -> "编辑模板"
        }
        val body = conversation?.body ?: group?.body ?: if (conversationId == null) DEFAULT_BODY else ""
        val nameField = if (conversationId == null) context.field("模板名称", group?.name ?: "新模板").apply {
            setSingleLine()
            filters = arrayOf(android.text.InputFilter.LengthFilter(maxOf(48, text.length)))
        } else null
        val editor = context.scriptField(body, "直接输入文字，或用下面按钮插入表情和变量")
        var pendingInherit: String? = null
        fun currentParent() = (pendingInherit ?: conversation?.inheritFrom)?.takeIf { it.isNotEmpty() }

        Sheet.open(activity, title, editor = true) { bodyView ->
            var previewBlock: View? = null
            val hint = context.text("", 12f, Tokens.INK_DIM)
            val reset = context.textAction("重置", Tokens.ACCENT_INK) {
                val parent = config.group(currentParent())
                if (parent == null) {
                    context.tip("父模板已删除")
                } else {
                    editor.setText(parent.body)
                    editor.setSelection(editor.text.length)
                    context.tip("已恢复为父模板内容，保存后生效")
                }
            }
            fun updateHint() {
                val key = currentParent()
                val source = if (key == null) "不继承模板" else "继承自 ${config.inheritLabel(key)}"
                hint.text = "${snapshot?.displayName ?: "会话文案"} · $source"
                reset.visibility = if (key != null && key != SparkConfig.BUILTIN_BLANK) View.VISIBLE else View.GONE
            }
            if (conversationId != null) {
                updateHint()
                bodyView.addView(context.row().apply {
                    addView(hint, context.lp(0, WRAP, 1f, right = 8))
                    addView(reset)
                })
            }
            if (nameField != null) {
                bodyView.addView(context.text("模板名称", 12f, Tokens.INK_DIM))
                bodyView.addView(nameField)
            }
            val warning = context.text("这个会话还没有文案，发送时会被跳过。", 12f, Tokens.NEGATIVE)
            if (conversationId != null) bodyView.addView(warning, context.lp(MATCH, WRAP, top = 6))
            bodyView.addView(editor, context.lp(MATCH, WRAP, top = 8))
            if (conversationId != null) {
                bodyView.addView(context.formHint("ctx.result 是这一轮要发的内容。ctx.commit() 可以分成多条发。"))
            }

            fun hidePreview() {
                previewBlock?.let { bodyView.removeView(it) }
                previewBlock = null
            }
            bodyView.addView(context.row().apply {
                fun action(glyph: Int, label: String, fire: Boolean = false, click: () -> Unit) {
                    addView(context.tbtn(glyph, label, fire = fire, toolbar = true, onClick = click),
                        context.lp(0, WRAP, 1f, left = if (childCount == 0) 0 else 6))
                }
                if (conversationId != null) action(Tokens.Icon.TEMPLATE, "模板") {
                    pickTemplate(shell, config, currentParent()) { selected ->
                        pendingInherit = selected?.id.orEmpty()
                        if (selected != null) {
                            editor.setText(selected.body)
                            editor.setSelection(editor.text.length)
                        }
                        updateHint()
                        hidePreview()
                    }
                }
                action(R.drawable.line_smile, "表情", fire = true) { pickEmoji(shell, editor) }
                action(Tokens.Icon.VARS, "变量") { pickVar(shell, conversationId, templateId, currentParent(), editor) }
                action(Tokens.Icon.PLAY, "预览") {
                    hidePreview()
                    val draft = editor.text.toString()
                    val previewConfig = if (conversationId != null && pendingInherit != null) {
                        val item = conversation?.copy(body = draft, inheritFrom = currentParent())
                            ?: ConversationTemplate(conversationId, currentParent(), draft, Hash.of(draft), false, 0L)
                        config.copy(conversations = config.conversations.filterNot { it.conversationId == conversationId } + item)
                    } else config
                    previewBlock = PreviewSheet.inline(context, bodyView,
                        programOf(previewConfig, draft, conversationId, templateId), conversationId, config = previewConfig)
                }
            }, context.lp(MATCH, WRAP, top = 12))
            val count = context.text("", 11.5f, Tokens.INK_DIM).apply { gravity = Gravity.END }
            bodyView.addView(count, context.lp(MATCH, WRAP, top = 6))
            fun updateCount() {
                count.text = "${editor.text.length} 字符"
                warning.visibility = if (editor.text.isBlank()) View.VISIBLE else View.GONE
            }
            updateCount()
            editor.addTextChangedListener(object : TextWatcher {
                override fun beforeTextChanged(s: CharSequence?, a: Int, b: Int, c: Int) = Unit
                override fun onTextChanged(s: CharSequence?, a: Int, b: Int, c: Int) = Unit
                override fun afterTextChanged(s: android.text.Editable?) {
                    updateCount()
                    hidePreview()
                }
            })
        }.footerButton("保存") { sheet ->
            val text = normalize(editor.text.toString())
            val name = nameField?.text?.toString()?.trim().orEmpty()
            if (nameField != null && name.isEmpty()) {
                nameField.error = "请输入模板名称"
                return@footerButton
            }
            val saved = if (conversationId != null) {
                saveConversation(shell, config, conversationId, text, pendingInherit)
            } else {
                saveTemplate(shell, config, group, name, text)
            }
            if (saved) {
                sheet.dismiss()
                context.tip("已保存")
            } else {
                shell.say("内容已变化或保存失败，请重新打开")
            }
        }
    }

    private fun programOf(config: SparkConfig, body: String, conversationId: String?, templateId: String?): String =
        runCatching {
            when {
                conversationId != null -> {
                    val inherit = config.conversation(conversationId)?.inheritFrom
                    config.composeProgram(body, config.macrosFor(listOfNotNull(conversationId, inherit)))
                }
                templateId != null -> config.composeProgram(body, config.macrosForTemplate(templateId))
                else -> body
            }
        }.getOrDefault(body)

    private fun saveTemplate(shell: Shell, config: SparkConfig, group: TemplateGroup?, name: String, body: String): Boolean {
        val now = System.currentTimeMillis()
        val next = group?.copy(name = name, body = body, updatedAt = now)
            ?: TemplateGroup(id = UUID.randomUUID().toString(), name = name, body = body, updatedAt = now)
        if (!shell.state.update { fresh ->
                check(fresh.roster.owner == config.roster.owner)
                check(group == null || fresh.group(group.id) == group)
                fresh.withSavedTemplate(next)
            }) return false
        shell.state.selectedTemplate = next.id
        shell.rebuild()
        return true
    }

    private fun saveConversation(
        shell: Shell,
        config: SparkConfig,
        conversationId: String,
        body: String,
        pendingInherit: String? = null,
    ): Boolean {
        val now = System.currentTimeMillis()
        val existing = config.conversation(conversationId)

        val nextInherit =
            if (pendingInherit == null) {
                existing?.inheritFrom
            } else {
                pendingInherit.takeIf { it.isNotEmpty() }
            }
        val next = if (existing == null) {
            ConversationTemplate(
                conversationId = conversationId,
                inheritFrom = nextInherit,
                body = body,
                parentHashAtSync = Hash.of(body),
                autoSync = false,
                updatedAt = now,
                selectedAt = now,
            )
        } else {
            existing.copy(
                body = body, inheritFrom = nextInherit, parentHashAtSync = Hash.of(body),
                autoSync = existing.autoSync && existing.inheritFrom == nextInherit && existing.body == body,
                updatedAt = now, selectedAt = now,
            )
        }
        if (!shell.state.update { fresh ->
                check(fresh.roster.owner == config.roster.owner && fresh.conversation(conversationId) == existing)
                if (!pendingInherit.isNullOrEmpty()) check(fresh.group(pendingInherit) == config.group(pendingInherit))
                fresh.copy(conversations = fresh.conversations.filterNot { it.conversationId == conversationId } + next)
            }) return false
        shell.rebuild()
        return true
    }

    private fun picker(
        shell: Shell,
        title: String,
        tip: String,
        prompt: String,
        draw: (LinearLayout, String, () -> Unit) -> Unit,
    ): Sheet {
        val ctx = shell.context
        lateinit var sheet: Sheet
        sheet = Sheet.open(shell.activity, title, tip, scrollBody = false, picker = true) { body ->
            val scroll = ctx.scroll().apply { isFillViewport = false }
            val results = scroll.body().apply { setPadding(ctx.dp(2), ctx.dp(10), ctx.dp(2), ctx.dp(4)) }
            fun filter(input: String) {
                results.removeAllViews()
                draw(results, input.trim()) { sheet.dismiss() }
                if (results.childCount == 0) {
                    results.addView(ctx.emptyState(Tokens.Icon.SEARCH, "没有匹配的结果", "换个关键词试试"))
                }
                scroll.scrollTo(0, 0)
            }
            body.addView(ctx.searchField(prompt, fill = Tokens.SURFACE, onChange = ::filter).apply {
                elevation = ctx.dpF(1.5f)
            }, ctx.lp(MATCH, Tokens.SEARCH_HEIGHT))
            body.addView(scroll, ctx.lp(MATCH, 0, 1f))
            filter("")
        }
        sheet.footerButton("取消", primary = false) { it.dismiss() }
        return sheet
    }

    private fun LinearLayout.pickerRow(
        glyph: Int,
        tone: Int,
        title: String,
        subtitle: String,
        trailing: Int,
        selected: Boolean = false,
        click: () -> Unit,
    ) {
        val ctx = context
        if (childCount > 0) addView(ctx.divider())
        addView(ctx.row().apply {
            setPadding(0, ctx.dp(12), 0, ctx.dp(12))
            isSelected = selected
            addView(ctx.tileIcon(glyph, tone), ctx.lp(34, 34, right = 10))
            addView(ctx.detailText(title, subtitle), ctx.lp(0, WRAP, 1f, right = 10))
            val end = if (selected) ctx.lineIcon(Tokens.Icon.CHECK, Tokens.ACCENT) else ctx.lineIcon(trailing, Tokens.INK_DIM)
            addView(end, ctx.lp(16, 16))
            setOnClickListener { click() }
        })
    }

    private fun pickEmoji(shell: Shell, editor: EditText) {
        val ctx = shell.context
        val names = EmojiImages.names(ctx)
        val cols = if (ctx.resources.configuration.screenWidthDp < 356) 4 else 5
        val sheet = picker(shell, "插入表情", "插入后将作为一条独立消息发送。", "搜索表情") { grid, query, close ->
            val matches = names.filter { it.contains(query, ignoreCase = true) }
            matches.chunked(cols).forEachIndexed { index, line ->
                grid.addView(ctx.row().apply {
                    repeat(cols) { column ->
                        val name = line.getOrNull(column)
                        val cell = if (name == null) View(ctx) else emojiCell(shell, name) {
                            close()
                            insertEmoji(shell, editor, name)
                        }
                        addView(cell, ctx.lp(0, WRAP, 1f, left = if (column == 0) 0 else 8))
                    }
                }, ctx.lp(MATCH, WRAP, top = if (index == 0) 0 else 8))
            }
        }
        sheet.footerButton("手动输入名称", primary = false) {
            it.dismiss()
            askEmojiName(shell, editor)
        }
    }

    private fun emojiCell(shell: Shell, name: String, onClick: () -> Unit): View {
        val ctx = shell.context
        return ctx.column().apply {
            paper(13)
            gravity = Gravity.CENTER_HORIZONTAL
            setPadding(0, ctx.dp(9), 0, ctx.dp(7))
            val bitmap = EmojiImages.bitmap(ctx, name)
            val image = if (bitmap != null) android.widget.ImageView(ctx).apply {
                setImageBitmap(bitmap)
                scaleType = android.widget.ImageView.ScaleType.FIT_CENTER
            } else ctx.lineIcon(R.drawable.line_smile, Tokens.WARN)
            addView(image, ctx.lp(34, 34))
            addView(ctx.text(name, Tokens.T_TINY, Tokens.INK).apply {
                gravity = Gravity.CENTER
                maxLines = 1
                ellipsize = android.text.TextUtils.TruncateAt.END
            }, ctx.lp(MATCH, WRAP, top = 6))
            contentDescription = "插入表情 $name"
            setOnClickListener { onClick() }
        }
    }

    private fun insertEmoji(shell: Shell, editor: EditText, name: String) {
        val stmt = "ctx.result.push({ type: \"emoji\", name: ${org.json.JSONObject.quote(name)} });"
        val v = editor.text.toString()
        if (v.isBlank()) {
            editor.setText(stmt)
            editor.setSelection(editor.text.length)
        } else {
            val glue = if (v.endsWith("\n")) "" else "\n"
            editor.text.append(glue + stmt)
            editor.setSelection(editor.text.length)
        }
        shell.context.tip("已插入表情「$name」")
    }

    private fun askEmojiName(shell: Shell, editor: EditText) {
        shell.activity.prompt("表情名字", "抖音里显示的名字，例如 比心", action = "插入") {
            insertEmoji(shell, editor, it)
        }
    }

    private fun pickVar(
        shell: Shell,
        conversationId: String?,
        templateId: String?,
        parent: String?,
        editor: EditText,
    ) {
        val ctx = shell.context
        val config = shell.state.config
        fun tplVar(name: String, desc: String) = Triple(name, "ctx.template.vars[${org.json.JSONObject.quote(name)}]", desc)
        val sections = VAR_GROUPS.toMutableList()
        if (conversationId != null) {
            val local = config.conversation(conversationId)?.variables.orEmpty()
            sections += "这个会话的变量" to local.map { tplVar(it.name, it.expr.ifBlank { "（空）" }) }
            val inherited = config.group(parent)?.variables.orEmpty()
            sections += "继承模板的变量" to inherited.map { tplVar(it.name, "来自模板") }
        }
        if (templateId != null) {
            val local = config.group(templateId)?.variables.orEmpty()
            sections += "这个模板的变量" to local.map { tplVar(it.name, it.expr.ifBlank { "（空）" }) }
        }
        picker(shell, "插入变量", "点击变量插入到当前文案。", "搜索名称或变量路径") { results, query, close ->
            sections.forEach { (section, vars) ->
                val matches = vars.filter { (name, path, description) ->
                    "$section $name $path $description".contains(query, ignoreCase = true)
                }
                if (matches.isNotEmpty()) {
                    val (icon, tone) = when (section) {
                        "时间" -> Tokens.Icon.CLOCK to 0
                        "对方", "会话" -> Tokens.Icon.PEOPLE to 1
                        else -> Tokens.Icon.VARS to 2
                    }
                    results.addView(ctx.text(section, Tokens.T_SECTION, Tokens.INK, true),
                        ctx.lp(MATCH, WRAP, top = if (results.childCount == 0) 2 else 12, bottom = 7))
                    results.addView(ctx.panel().apply {
                        paper(Tokens.R_LG)
                        matches.forEach { (name, path, description) ->
                            val custom = path.startsWith("ctx.template.")
                            val title = if (custom) name else description
                            val detail = if (custom) "$path · $description" else path
                            pickerRow(icon, tone, title, detail, R.drawable.line_plus) {
                                insertVarSmart(editor, path)
                                close()
                            }
                        }
                    })
                }
            }
        }
    }

    private fun pickTemplate(
        shell: Shell,
        config: SparkConfig,
        inheritFrom: String?,
        onPick: (TemplateGroup?) -> Unit,
    ) {
        val ctx = shell.context
        picker(shell, "选择模板", "套用后会替换正文，保存后生效。", "搜索模板名称") { results, query, close ->
            val rows = ctx.panel().apply { paper(Tokens.R_LG) }
            config.groups.filter { it.name.contains(query, ignoreCase = true) }.forEach { group ->
                val sticker = isStickerTemplate(group.body)
                rows.pickerRow(
                    if (sticker) Tokens.Icon.FIRE else R.drawable.line_templates, if (sticker) 0 else 1,
                    group.name, "${config.membersOf(group.id).size} 个会话在用", Tokens.Icon.CHEVRON,
                    selected = group.id == inheritFrom,
                ) {
                    onPick(group)
                    close()
                    ctx.tip("已套用模板「${group.name}」，保存后生效")
                }
            }
            if ("不继承 独立文案".contains(query, ignoreCase = true)) {
                rows.pickerRow(R.drawable.line_compose, 2, "不继承", "仅保留此会话自己的文案", Tokens.Icon.CHEVRON,
                    selected = inheritFrom == null) {
                    onPick(null)
                    close()
                    ctx.tip("保存后不再同步模板改动")
                }
            }
            if (rows.childCount > 0) results.addView(rows)
        }
    }

    private data class PushSpan(val open: Int, val close: Int, val inner: String)

    private fun findLastPush(text: String): PushSpan? {
        val key = "ctx.result.push("
        val idx = text.lastIndexOf(key)
        if (idx < 0) return null
        val open = idx + key.length - 1
        var depth = 0
        var inStr = false
        var quote = ""
        var esc = false
        var i = open
        while (i < text.length) {
            val s = text[i].toString()
            if (inStr) {
                if (esc) esc = false
                else if (s == "\\") esc = true
                else if (s == quote) inStr = false
            } else {
                if (s == "\"" || s == "'" || s == "`") { inStr = true; quote = s }
                else if (s == "(") depth++
                else if (s == ")") { depth--; if (depth == 0) return PushSpan(open, i, text.substring(open + 1, i)) }
            }
            i++
        }
        return null
    }

    private fun insertVarSmart(editor: EditText, path: String) {
        val v = editor.text.toString()
        if (v.isBlank()) {
            editor.setText("ctx.result.push($path);")
            editor.setSelection(editor.text.length)
            return
        }
        val span = findLastPush(v)
        if (span != null && !span.inner.trimStart().startsWith("{")) {
            val ins = " + $path"
            editor.text.insert(span.close, ins)
            editor.setSelection(span.close + ins.length)
        } else {
            val glue = if (v.endsWith("\n")) "" else "\n"
            editor.text.append(glue + "ctx.result.push($path);")
            editor.setSelection(editor.text.length)
        }
    }

    private fun insert(editor: EditText, snippet: String) {
        val start = editor.selectionStart.coerceAtLeast(0)
        val end = editor.selectionEnd.coerceAtLeast(start)
        editor.text.replace(start, end, snippet)
        editor.setSelection((start + snippet.length).coerceAtMost(editor.text.length))
    }
}

internal fun SparkConfig.withSavedTemplate(next: TemplateGroup): SparkConfig {
    val old = group(next.id) ?: return copy(groups = groups + next)
    val updated = groups.map { if (it.id == next.id) next else it }
    if (old.body == next.body) return copy(groups = updated)
    val hash = next.bodyHash
    return copy(groups = updated, conversations = conversations.map { item ->
        if (item.inheritFrom == old.id && item.autoSync && item.body == old.body) {
            item.copy(body = next.body, parentHashAtSync = hash, updatedAt = next.updatedAt)
        } else item
    })
}
