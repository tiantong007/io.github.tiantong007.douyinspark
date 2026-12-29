package com.tiantong.spark.app.ui.v2.screen

import android.view.View
import com.tiantong.spark.R
import android.widget.LinearLayout
import com.tiantong.spark.app.ui.v2.comp.*
import com.tiantong.spark.app.ui.v2.nav.PageView
import com.tiantong.spark.app.ui.v2.nav.Shell
import com.tiantong.spark.app.ui.v2.theme.Tokens
import org.json.JSONObject

class ToolsScreen(private val shell: Shell) : PageView {

    private val context = shell.context
    private var rootView: LinearLayout? = null
    private var query = ""
    private var category: String? = null

    override fun root(): View = rootView ?: context.column().also { rootView = it }

    override fun refresh() {
        rootView?.let { fill(it) }
    }

    private fun fill(root: LinearLayout) {
        root.removeAllViews()
        val catalog = catalog(context)
        val enabled = shell.state.config.mcpEnabled
        root.addView(Hero(
            context, R.drawable.art_tools, "本机工具目录", "127.0.0.1 · REST / MCP",
            if (enabled) "MCP 已开启" else "MCP 已关闭", enabled,
            HeroMetric("工具", catalog?.count?.toString() ?: "—"),
            HeroMetric("分类", catalog?.groups?.size?.toString() ?: "—"),
            HeroMetric("端口", 19320),
        ))
        if (catalog == null || catalog.groups.isEmpty()) {
            root.addView(context.emptyState(Tokens.Icon.SERVER, "没有可用的工具目录", "请检查 Full 版内置的工具清单。"))
            return
        }
        val results = context.column()
        fun draw() {
            renderResults(results, catalog) { key ->
                category = key
                draw()
                root.scrollPageTo()
            }
        }
        root.addView(context.searchField("搜索名称、分类或用途", query) {
            query = it
            draw()
            root.scrollPageTo()
        }, context.lp(MATCH, Tokens.SEARCH_HEIGHT, top = 12))
        root.addView(results)
        draw()
    }

    private fun renderResults(root: LinearLayout, catalog: Catalog, select: (String?) -> Unit) {
        root.removeAllViews()
        val keyword = query.trim()
        val selected = catalog.groups.firstOrNull { it.key == category }
        if (keyword.isEmpty() && selected == null) {
            root.addView(context.sectionHeader("工具分类", catalog.groups.size.toString()))
            val compact = context.resources.configuration.screenWidthDp < 356
            catalog.groups.chunked(2).forEachIndexed { rowIndex, groups ->
                root.addView(context.row().apply {
                    groups.forEachIndexed { col, group ->
                        val index = 2 * rowIndex + col
                        addView(context.row().apply {
                            paper()
                            minimumHeight = context.dp(74)
                            val inset = context.dp(if (compact) 8 else 10)
                            setPadding(inset, context.dp(12), inset, context.dp(12))
                            addView(context.tileIcon(iconFor(group.key), index), context.lp(34, 34, right = if (compact) 7 else 9))
                            addView(context.detailText(group.label, "${group.tools.size} 个工具"), context.lp(0, WRAP, 1f))
                            if (!compact) addView(context.lineIcon(Tokens.Icon.CHEVRON, Tokens.INK_DIM), context.lp(14, 14))
                            setOnClickListener { select(group.key) }
                        }, context.lp(0, MATCH, 1f, left = if (col == 0) 0 else 10))
                    }
                    if (groups.size == 1) addView(View(context), context.lp(0, MATCH, 1f, left = 10))
                }, context.lp(MATCH, WRAP, top = if (rowIndex > 0) 10 else 0))
            }
            return
        }

        var count = 0
        catalog.groups.forEachIndexed { index, group ->
            if (keyword.isEmpty() && group != selected) return@forEachIndexed
            val tools = group.tools.filter {
                keyword.isEmpty() || "${group.label} ${it.name} ${it.desc}".contains(keyword, ignoreCase = true)
            }
            if (tools.isEmpty()) return@forEachIndexed
            count += tools.size
            val back = if (keyword.isEmpty()) context.row().apply {
                minimumHeight = context.dp(32)
                addView(context.text("全部分类", 12f, Tokens.ACCENT_INK, true))
                addView(context.lineIcon(Tokens.Icon.SERVER, Tokens.ACCENT_INK), context.lp(15, 15, left = 4))
                setOnClickListener { select(null) }
                layoutParams = context.lp(WRAP, WRAP)
            } else null
            root.addView(context.sectionHeader(group.label, action = back))
            root.addView(context.panel().apply {
                tools.forEachIndexed { position, tool ->
                    if (position > 0) addView(context.divider())
                    addView(context.row().apply {
                        setPadding(0, context.dp(13), 0, context.dp(13))
                        addView(context.detailText(tool.name, shortDesc(tool.desc)), context.lp(0, WRAP, 1f, right = 10))
                        addView(context.lineIcon(Tokens.Icon.CHEVRON, Tokens.INK_DIM), context.lp(16, 16))
                        setOnClickListener { showTool(group, index, tool) }
                    })
                }
            })
        }
        if (count == 0) {
            root.addView(context.emptyState(Tokens.Icon.SEARCH, "没有匹配的工具", "换个名称或用途试试"))
            if (keyword.isEmpty()) root.addView(context.textAction("全部分类") { select(null) })
        } else if (keyword.isNotEmpty()) {
            root.addView(context.text("找到 $count 个工具", 12f, Tokens.INK_DIM), 0, context.lp(MATCH, WRAP, left = 3, top = 9))
        }
    }

    private fun iconFor(key: String): Int = when (key) {
        "im" -> R.drawable.line_chat
        "account" -> Tokens.Icon.PEOPLE
        "video" -> R.drawable.line_video
        "search" -> Tokens.Icon.SEARCH
        "comment" -> Tokens.Icon.MAIL
        "interact" -> R.drawable.line_smile
        "publish" -> Tokens.Icon.SEND
        "database" -> Tokens.Icon.TEMPLATE
        "notice" -> Tokens.Icon.CLOCK
        "pet" -> Tokens.Icon.PET
        "spark" -> Tokens.Icon.FIRE
        "config" -> Tokens.Icon.GEAR
        "data" -> Tokens.Icon.GRAPH
        "system" -> Tokens.Icon.SERVER
        "devtool" -> R.drawable.line_terminal
        else -> R.drawable.line_box
    }

    private fun showTool(group: Group, index: Int, tool: Tool) {
        Sheet.open(shell.activity, tool.name) { body ->
            body.addView(context.row().apply {
                background = context.shape(0xFFFFF0DF.toInt(), 15)
                pad(14)
                addView(context.tileIcon(iconFor(group.key), index).apply {
                    background = context.shape(Tokens.SURFACE, 11)
                }, context.lp(34, 34, right = 10))
                addView(context.text(group.label, 14f, 0xFF753814.toInt(), true))
            })
            body.addView(context.text(tool.desc.ifBlank { "暂无说明" }, 14f, Tokens.INK).apply {
                setTextIsSelectable(true)
                setLineSpacing(0f, 1.52f)
            }, context.lp(MATCH, WRAP, top = 13, bottom = 8))
        }.footerButton("关闭") { it.dismiss() }
    }

    private fun shortDesc(s: String): String {
        if (s.isBlank()) return s
        val cut = s.indexOfFirst { it == '；' || it == ';' || it == '。' || it == '，' }
        val head = if (cut > 0) s.substring(0, cut) else s
        return if (head.length > 30) head.substring(0, 30) + "…" else head
    }

    private data class Tool(val name: String, val desc: String)
    private data class Group(val key: String, val label: String, val tools: List<Tool>)
    private data class Catalog(val count: Int, val groups: List<Group>)

    companion object {
        @Volatile private var cached: Catalog? = null

        internal fun toolCount(context: android.content.Context): Int = catalog(context)?.count ?: 0

        private fun catalog(context: android.content.Context): Catalog? =
            cached ?: synchronized(this) {
                cached ?: loadCatalog(context)?.also { cached = it }
            }

        private fun loadCatalog(context: android.content.Context): Catalog? = runCatching {
            val raw = context.assets.open("tools_catalog.json").bufferedReader().use { it.readText() }
            val root = JSONObject(raw)
            val groupsJson = root.optJSONArray("groups") ?: return@runCatching null
            val groups = ArrayList<Group>()
            for (i in 0 until groupsJson.length()) {
                val g = groupsJson.getJSONObject(i)
                val toolsJson = g.optJSONArray("tools") ?: continue
                val tools = ArrayList<Tool>()
                for (j in 0 until toolsJson.length()) {
                    val t = toolsJson.getJSONObject(j)
                    tools += Tool(t.optString("name"), t.optString("desc"))
                }
                groups += Group(g.optString("key"), g.optString("label"), tools)
            }
            Catalog(root.optInt("count", groups.sumOf { it.tools.size }), groups)
        }.getOrNull()
    }
}
