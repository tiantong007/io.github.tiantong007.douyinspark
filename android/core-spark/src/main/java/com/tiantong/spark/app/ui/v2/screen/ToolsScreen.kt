package com.tiantong.spark.app.ui.v2.screen

import android.view.View
import android.widget.LinearLayout
import com.tiantong.spark.app.ui.v2.comp.Hero
import com.tiantong.spark.app.ui.v2.comp.HeroMetric
import com.tiantong.spark.app.ui.v2.comp.card
import com.tiantong.spark.app.ui.v2.comp.column
import com.tiantong.spark.app.ui.v2.comp.divider
import com.tiantong.spark.app.ui.v2.comp.dp
import com.tiantong.spark.app.ui.v2.comp.emptyState
import com.tiantong.spark.app.ui.v2.comp.sectionLabel
import com.tiantong.spark.app.ui.v2.comp.text
import com.tiantong.spark.app.ui.v2.nav.PageView
import com.tiantong.spark.app.ui.v2.nav.Shell
import com.tiantong.spark.app.ui.v2.theme.Tokens
import org.json.JSONObject

class ToolsScreen(private val shell: Shell) : PageView {

    private val context = shell.context
    private var rootView: LinearLayout? = null

    override fun root(): View {
        val view = rootView ?: context.column().also { rootView = it }
        fill(view)
        return view
    }

    override fun refresh() {
        rootView?.let { fill(it) }
    }

    private fun fill(root: LinearLayout) {
        root.removeAllViews()
        val catalog = loadCatalog()
        val enabled = shell.state.config.mcpEnabled
        root.addView(
            Hero(
                context, "本机工具目录", if (enabled) "MCP 已开启" else "MCP 已关闭",
                if (enabled) Tokens.STATUS_OK else Tokens.STATUS_OFF,
            ).apply {
                metrics(
                    HeroMetric("工具", catalog?.count?.toString() ?: "—"),
                    HeroMetric("分类", catalog?.groups?.size?.toString() ?: "—"),
                    HeroMetric("端口", 19320),
                )
                footer("本机" to "127.0.0.1", "接口" to "REST / MCP")
            },
        )
        if (catalog == null) "工具清单未找到"
                        else "共 ${catalog.count} 个工具 · 本机 127.0.0.1:19320（REST / MCP 同一批）",
                        12f, Tokens.INK_DIM,
                    ).apply { setPadding(0, context.dp(4), 0, 0) },
                )
            },
        )
        if (catalog == null || catalog.groups.isEmpty()) {
            root.addView(
                context.emptyState(
                    Tokens.Icon.SERVER,
                    "B 版未启用工具层",
                    "用 full 包安装并打开抖音后，这里会列出全部工具",
                ),
            )
            return
        }
        catalog.groups.forEach { group ->
            root.addView(context.sectionLabel("${group.label} · ${group.tools.size}"))
            root.addView(
                context.card().apply {
                    group.tools.forEachIndexed { index, tool ->
                        if (index > 0) addView(context.divider())
                        addView(
                            context.column().apply {
                                setPadding(0, context.dp(9), 0, context.dp(9))
                                addView(context.text(tool.name, 14f, Tokens.INK, bold = true))
                                if (tool.desc.isNotBlank()) {
                                    addView(
                                        context.text(shortDesc(tool.desc), 11.5f, Tokens.INK_DIM).apply {
                                            maxLines = 2
                                            setPadding(0, context.dp(2), 0, 0)
                                        },
                                    )
                                }
                            },
                        )
                    }
                },
            )
        }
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

    private fun loadCatalog(): Catalog? = runCatching {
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
