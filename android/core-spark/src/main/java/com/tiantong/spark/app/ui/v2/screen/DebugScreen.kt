package com.tiantong.spark.app.ui.v2.screen

import android.content.ClipData
import android.content.ClipboardManager
import android.view.View
import android.widget.LinearLayout
import com.tiantong.spark.app.provider.ConfigContract
import com.tiantong.spark.app.ui.v2.comp.card
import com.tiantong.spark.app.ui.v2.comp.column
import com.tiantong.spark.app.ui.v2.comp.dp
import com.tiantong.spark.app.ui.v2.comp.divider
import com.tiantong.spark.app.ui.v2.comp.row
import com.tiantong.spark.app.ui.v2.comp.sectionLabel
import com.tiantong.spark.app.ui.v2.comp.tbtn
import com.tiantong.spark.app.ui.v2.comp.text
import com.tiantong.spark.app.ui.v2.comp.tip
import com.tiantong.spark.app.ui.v2.nav.Page
import com.tiantong.spark.app.ui.v2.nav.PageView
import com.tiantong.spark.app.ui.v2.nav.Shell
import com.tiantong.spark.app.ui.v2.theme.Tokens
import org.json.JSONObject
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

/**
 * 调试页（仅 B 版）。
 *
 * 只汇总本机能看到的运行态：Provider 只读接口版本、宿主存活时间、快照数、工具数，
 * 以及给电脑端用的两份地址（REST / MCP）。真正的调用在电脑侧用 curl / MCP 客户端。
 */
class DebugScreen(shell: Shell) : PageView {

    private val context = shell.context
    private val state = shell.state
    private var rootView: LinearLayout? = null

    private val timeFmt = SimpleDateFormat("MM-dd HH:mm:ss", Locale.US)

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
        val config = state.config
        val toolCount = catalogCount()

        root.addView(
            context.card().apply {
                addView(context.text("调试", Tokens.T_TITLE, Tokens.INK, bold = true))
                addView(
                    context.text(
                        "电脑端联调入口。手机保持解锁，抖音在后台即可。",
                        12f, Tokens.INK_DIM,
                    ).apply { setPadding(0, context.dp(4), 0, 0) },
                )
                addView(
                    context.row().apply {
                        setPadding(0, context.dp(10), 0, 0)
                        addView(
                            context.tbtn(Tokens.Icon.COPY, "复制诊断") {
                                copy(diagnostic(config, toolCount))
                            },
                        )
                        addView(context.tbtn(Tokens.Icon.REFRESH, "刷新") { refresh() })
                    },
                )
            },
        )

        root.addView(context.sectionLabel("只读接口"))
        root.addView(
            context.card().apply {
                kv("apiVersion", ConfigContract.API_VERSION.toString())
                addView(context.divider())
                kv("Provider", ConfigContract.AUTHORITY)
                kv("REST", "http://127.0.0.1:19320/api")
                kv("MCP", "http://127.0.0.1:19320/mcp")
                kv("鉴权", "本机回环，无需 token")
            },
        )

        root.addView(context.sectionLabel("运行状态"))
        root.addView(
            context.card().apply {
                kv("进程", if (Page.toolsVisible) "B 版（带工具层）" else "A 版（纯续火花）")
                kv("宿主存活", if (config.hostAliveAt > 0) timeFmt.format(Date(config.hostAliveAt)) else "未连接")
                kv("会话快照", "${config.snapshots.size} 个")
                kv("工具数", if (toolCount > 0) "$toolCount 个" else "未加载")
                kv("今日已发", "${config.sentDays.values.count { it == today() }} 个")
            },
        )

        root.addView(context.sectionLabel("命令行示例"))
        root.addView(
            context.card().apply {
                addView(
                    context.text(
                        "curl -s http://127.0.0.1:19320/api\n" +
                            "curl -s -X POST http://127.0.0.1:19320/api/getConversations \\\n" +
                            "  -H 'Content-Type: application/json' \\\n" +
                            "  -d '{\"withSpark\":true,\"limit\":5}'",
                        11.5f, Tokens.INK_DIM,
                    ),
                )
                addView(
                    context.text(
                        "首次连接先执行：adb forward tcp:19320 tcp:19320",
                        11.5f, Tokens.INK_FAINT,
                    ).apply { setPadding(0, context.dp(6), 0, 0) },
                )
            },
        )
    }

    private fun LinearLayout.kv(key: String, value: String) {
        addView(
            context.row().apply {
                setPadding(0, context.dp(7), 0, context.dp(7))
                addView(context.text(key, 12.5f, Tokens.INK_DIM), LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f))
                addView(context.text(value, 12.5f, Tokens.INK, bold = true))
            },
        )
    }

    private fun LinearLayout.height(px: Int) {
        addView(View(context), LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, px))
    }

    private fun copy(text: String) {
        val clip = ClipData.newPlainText("诊断信息", text)
        context.getSystemService(ClipboardManager::class.java)?.setPrimaryClip(clip)
        context.tip("已复制诊断信息")
    }

    private fun diagnostic(config: com.tiantong.spark.app.config.SparkConfig, toolCount: Int): String =
        buildString {
            appendLine("抖音续火花cc 诊断")
            appendLine("apiVersion=${ConfigContract.API_VERSION}")
            appendLine("provider=${ConfigContract.AUTHORITY}")
            appendLine("rest=http://127.0.0.1:19320/api")
            appendLine("mcp=http://127.0.0.1:19320/mcp")
            appendLine("hostAliveAt=${config.hostAliveAt}")
            appendLine("snapshots=${config.snapshots.size}")
            appendLine("tools=$toolCount")
            appendLine("sentToday=${config.sentDays.values.count { it == today() }}")
        }

    private fun catalogCount(): Int = runCatching {
        val raw = context.assets.open("tools_catalog.json").bufferedReader().use { it.readText() }
        JSONObject(raw).optInt("count", 0)
    }.getOrDefault(0)

    private fun today(): String = SimpleDateFormat("yyyy-MM-dd", Locale.US).format(Date())
}
