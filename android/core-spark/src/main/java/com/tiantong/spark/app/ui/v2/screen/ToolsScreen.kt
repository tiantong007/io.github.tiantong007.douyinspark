package com.tiantong.spark.app.ui.v2.screen

import android.view.View
import android.widget.LinearLayout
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

/**
 * 工具台（仅 B 版）。
 *
 * 工具清单来自构建时生成的 `assets/tools_catalog.json`（由 tools/gen_tools_catalog.py
 * 扫描 `:core-tools` 里的 addDouMcpTool 调用生成），所以原生界面和真实注册的工具
 * 永远同源：改工具 → 重跑脚本 → 校验脚本会拦住不同步。
 *
 * 这里只做「看」和「照着调」：真正执行走本机 19320 端口的 REST / MCP。
 */
class ToolsScreen(shell: Shell) : PageView {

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
        root.addView(
            context.card().apply {
                addView(context.text("工具台", Tokens.T_TITLE, Tokens.INK, bold = true))
                addView(
                    context.text(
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

    // ── 清单模型 ─────────────────────────────────────────────────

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
