package com.tiantong.spark.app.ui.v2.screen

import android.net.Uri
import android.content.Intent
import android.text.Html
import android.text.method.LinkMovementMethod
import android.view.View
import android.widget.TableLayout
import android.widget.TableRow
import com.tiantong.spark.R
import com.tiantong.spark.app.ui.common.Markdown
import com.tiantong.spark.app.ui.v2.comp.*
import com.tiantong.spark.app.ui.v2.nav.Page
import com.tiantong.spark.app.ui.v2.sheet.SupportSheet
import com.tiantong.spark.app.ui.v2.nav.PageView
import com.tiantong.spark.app.ui.v2.nav.Shell
import com.tiantong.spark.app.ui.v2.theme.Tokens
import com.tiantong.spark.host.bridge.ModuleIdentity

private val HTML_COMMENT_RE = Regex("<!--[\\s\\S]*?-->")
private val LIST_ITEM = Regex("<li>(.*?)</li>")
private val TABLE_ROW = Regex("<tr>(.*?)</tr>")
private val TABLE_CELL = Regex("<t[dh]>(.*?)</t[dh]>")

class DocsScreen(shell: Shell) : PageView {
    private val ctx = shell.activity
    private val page by lazy { buildPage() }

    override fun root(): View = page

    override fun refresh() = Unit

    private fun buildPage(): View {
        val rawText = runCatching {
            ctx.assets.open("docs/manual.md").bufferedReader().use { it.readText() }
                .replace(HTML_COMMENT_RE, "").trim()
        }.getOrNull()
        if (rawText.isNullOrBlank()) {
            return ctx.emptyState(Tokens.Icon.BOOK, "读不到文档", "安装包中缺少离线手册。")
        }

        val root = ctx.column()
        val article = ctx.panel(15)
        val topics = mutableListOf<Pair<String, View>>()
        val html = runCatching { Markdown.toHtml(rawText) }.getOrNull()
        if (html == null) {
            article.addView(ctx.text(rawText).apply { setTextIsSelectable(true) })
        } else {
            val blocks = Regex("""<pre>[\s\S]*?</pre>|[^\n]+""")
            blocks.findAll(html).forEach { match ->
                val block = match.value
                val tag = block.substringAfter('<').substringBefore('>')
                val content = block.substringAfter('>').substringBeforeLast("</")
                val view = renderBlock(tag, content)
                if (tag == "h2") {
                    topics += inline(content).toString() to view
                    article.addView(ctx.divider(), ctx.lp(MATCH, 1, top = 20))
                }
                val height = if (tag.startsWith("hr")) 1 else WRAP
                article.addView(view, ctx.lp(MATCH, height, top = if (article.childCount == 0) 0 else 12))
            }
        }
        val version = runCatching { ctx.packageManager.getPackageInfo(ctx.packageName, 0).versionName?.removeSuffix("-full") }.getOrNull()
        val edition = if (Page.toolsVisible) "Full" else "Lite"
        val hero = Hero(
            ctx, R.drawable.art_docs, ModuleIdentity.displayName(ctx),
            listOfNotNull(version, edition).joinToString(" · "), "离线手册", true,
        )
        val shortcuts = linkedMapOf(
            "快速上手" to Tokens.Icon.PLAY, "续火花指南" to Tokens.Icon.FIRE, "常见问题" to Tokens.Icon.INFO,
        )
        val anchors = topics.toMap()
        if (shortcuts.keys.all { it in anchors }) {
            hero.addView(ctx.row().apply {
                background = ctx.shape(0xCFFFFDF7.toInt(), 14)
                shortcuts.forEach { (title, icon) ->
                    if (childCount > 0) addView(ctx.divider(), ctx.lp(1, 32))
                    addView(ctx.column().apply {
                        gravity = android.view.Gravity.CENTER
                        setPadding(0, ctx.dp(11), 0, ctx.dp(11))
                        addView(ctx.lineIcon(icon, Tokens.ACCENT_INK), ctx.lp(21, 21))
                        addView(ctx.text(title, 12f, Tokens.BANNER_INK, true), ctx.lp(top = 5))
                        setOnClickListener { root.scrollPageTo(anchors.getValue(title)) }
                    }, ctx.lp(0, WRAP, 1f))
                }
            }, ctx.lp(MATCH, WRAP, left = 10, right = 10, bottom = 10))
        }
        root.addView(hero)
        root.addView(ctx.row().apply {
            addView(ctx.tbtn(R.drawable.line_star, "Star", primary = true) {
                runCatching {
                    ctx.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(SettingsScreen.REPO_URL))
                        .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
                }.onFailure { ctx.tip("无法打开项目仓库") }
            }, ctx.lp(0, WRAP, 1f, right = 8))
            addView(ctx.tbtn(R.drawable.line_heart, "支持作者") {
                SupportSheet.show(ctx)
            }, ctx.lp(0, WRAP, 1f))
        }, ctx.lp(MATCH, WRAP, top = 13))
        if (topics.isNotEmpty()) {
            val start = ctx.nextAction("开始阅读") { root.scrollPageTo(anchors["快速上手"] ?: topics.first().second) }.apply {
                layoutParams = ctx.lp(WRAP, WRAP)
            }
            root.addView(ctx.sectionHeader("章节目录", action = start))
            root.addView(ctx.panel().apply {
                topics.forEachIndexed { index, (title, anchor) ->
                    if (index > 0) addView(ctx.divider())
                    addView(ctx.row().apply {
                        setPadding(0, ctx.dp(13), 0, ctx.dp(13))
                        addView(ctx.tileIcon(shortcuts[title] ?: Tokens.Icon.BOOK, index), ctx.lp(34, 34, right = 10))
                        addView(ctx.text(title, 14f, Tokens.INK, true), ctx.lp(0, WRAP, 1f, right = 10))
                        addView(ctx.lineIcon(Tokens.Icon.CHEVRON, Tokens.INK_DIM), ctx.lp(15, 15))
                        setOnClickListener { root.scrollPageTo(anchor) }
                    })
                }
            })
        }
        root.addView(article, ctx.lp(MATCH, WRAP, top = 14))
        return root
    }

    private fun inline(value: String) = Html.fromHtml(value, Html.FROM_HTML_MODE_COMPACT)

    private fun paragraph(value: String) = ctx.text(inline(value), 14f).apply {
        setLineSpacing(ctx.dpF(5f), 1f)
        setLinkTextColor(Tokens.ACCENT_INK)
        setTextIsSelectable(true)
        if (value.contains("<a ")) movementMethod = LinkMovementMethod.getInstance()
    }

    private fun renderBlock(tag: String, content: String): View = when (tag) {
        "h1" -> ctx.text(inline(content), 19f, Tokens.INK, true)
        "h2", "h3", "h4", "h5", "h6" -> ctx.text(inline(content), Tokens.T_SECTION, Tokens.INK, true)
        "ul", "ol" -> ctx.column().apply {
            LIST_ITEM.findAll(content).forEachIndexed { index, item ->
                val prefix = if (tag == "ul") "• " else "${index + 1}. "
                addView(paragraph(prefix + item.groupValues[1]), ctx.lp(MATCH, WRAP, top = if (index > 0) 6 else 0))
            }
        }
        "pre" -> ctx.hscroll().apply {
            val code = content.substringAfter('>').substringBeforeLast("</code>").trimEnd()
                .replace("&lt;", "<").replace("&gt;", ">").replace("&amp;", "&")
            background = ctx.shape(Tokens.EDITOR_BG, 14)
            addView(ctx.mono(code, 12.5f, Tokens.EDITOR_TEXT).apply {
                setTextIsSelectable(true)
                setLineSpacing(ctx.dpF(4f), 1f)
                pad(13)
            })
        }
        "table" -> ctx.hscroll().apply {
            addView(TableLayout(ctx).apply {
                TABLE_ROW.findAll(content).forEachIndexed { index, row ->
                    addView(TableRow(ctx).apply {
                        if (index == 0) setBackgroundColor(Tokens.WELL)
                        TABLE_CELL.findAll(row.groupValues[1]).forEach { cell ->
                            addView(paragraph(cell.groupValues[1]).apply {
                                maxWidth = ctx.dp(240)
                                pad(8)
                            })
                        }
                    })
                }
            })
        }
        "blockquote" -> paragraph(content).apply {
            background = ctx.shape(Tokens.ACCENT_SOFT, Tokens.R_MD)
            pad(12)
        }
        "hr", "hr/" -> ctx.divider()
        else -> paragraph(content)
    }
}
