package com.tiantong.spark.app.ui.v2.screen

import com.tiantong.spark.R
import com.tiantong.spark.core.TimeFmt
import android.content.ClipData
import android.content.ClipboardManager
import android.view.View
import android.widget.LinearLayout
import com.tiantong.spark.app.provider.ConfigContract
import com.tiantong.spark.host.bridge.ModuleIdentity
import com.tiantong.spark.app.ui.v2.comp.*
import com.tiantong.spark.app.ui.v2.nav.Page
import com.tiantong.spark.app.ui.v2.nav.PageView
import com.tiantong.spark.app.ui.v2.nav.Shell
import com.tiantong.spark.app.ui.v2.theme.Tokens
import java.util.Date

class DebugScreen(shell: Shell) : PageView {

    private val context = shell.context
    private val state = shell.state
    private var rootView: LinearLayout? = null

    override fun root(): View = rootView ?: context.column().also { rootView = it }

    override fun refresh() {
        rootView?.let { fill(it) }
    }

    private fun fill(root: LinearLayout) {
        root.removeAllViews()
        val config = state.config
        val toolCount = ToolsScreen.toolCount(context)
        val online = state.hostOnline()
        val today = today()
        root.addView(Hero(
            context, R.drawable.art_debug, "调试服务 · Full", "127.0.0.1:19320 · API v${ConfigContract.API_VERSION}",
            if (online) "抖音在线" else "抖音离线", online,
            HeroMetric("工具", if (toolCount > 0) toolCount.toString() else "—"),
            HeroMetric("会话快照", config.snapshots.size),
            HeroMetric("今日已发", config.sentDays.values.count { it == today }),
        ))
        root.addView(context.row().apply {
            addView(context.tbtn(Tokens.Icon.COPY, "复制诊断", primary = true) {
                copy(diagnostic(config, toolCount), "诊断信息")
            }, context.lp(0, WRAP, 1f, right = 8))
            addView(context.tbtn(Tokens.Icon.REFRESH, "刷新") {
                state.reload()
                refresh()
            }, context.lp(0, WRAP, 1f))
        }, context.lp(MATCH, WRAP, top = 13, bottom = 13))
        root.addView(context.text("电脑联调时请保持手机解锁，首次连接先转发端口。", 12f, Tokens.INK_DIM))

        root.addView(context.sectionLabel("只读接口"))
        root.addView(context.panel().apply {
            endpoint("REST", "http://127.0.0.1:19320/api", Tokens.Icon.LINK, 1)
            endpoint("MCP", "http://127.0.0.1:19320/mcp", Tokens.Icon.SERVER, 2)
            kv("API 版本", ConfigContract.API_VERSION.toString())
            kv("Provider", ConfigContract.AUTHORITY)
            kv("鉴权", "仅本机回环")
        })
        root.addView(context.sectionLabel("运行状态"))
        root.addView(context.panel().apply {
            kv("进程", if (Page.toolsVisible) "Full · 带工具层" else "Lite · 纯续火花")
            kv("宿主存活", if (config.hostAliveAt > 0)
                TimeFmt.fmt("MM-dd HH:mm:ss", Date(config.hostAliveAt), java.util.Locale.US) else "未连接")
            kv("MCP 服务", if (config.mcpEnabled) "已开启" else "已关闭")
            addView(context.divider())
            addView(context.detailText("会话同步", state.rosterDiagnostics()), context.lp(MATCH, WRAP, top = 12, bottom = 12))
        })
        root.addView(context.sectionLabel("命令行示例"))
        root.addView(context.column().apply {
            background = context.shape(0xFF262628.toInt(), Tokens.R_LG)
            setPadding(context.dp(16), context.dp(4), context.dp(16), context.dp(4))
            example("端口转发", "adb forward tcp:19320 tcp:19320")
            example("查看工具目录", "curl -s http://127.0.0.1:19320/api")
            example("查询会话示例",
                "curl -s -X POST http://127.0.0.1:19320/api/getConversations \\\n" +
                    "  -H 'Content-Type: application/json' \\\n" +
                    "  -d '{\"withSpark\":true,\"limit\":5}'",
            )
        })
    }

    private fun LinearLayout.endpoint(label: String, url: String, icon: Int, tone: Int) {
        if (childCount > 0) addView(context.divider())
        addView(context.row().apply {
            setPadding(0, context.dp(13), 0, context.dp(13))
            addView(context.tileIcon(icon, tone), context.lp(34, 34, right = 10))
            addView(context.column().apply {
                addView(context.text(label, 14f, Tokens.INK, true))
                addView(context.mono(url, 12f, Tokens.INK_DIM), context.lp(MATCH, WRAP, top = 2))
            }, context.lp(0, WRAP, 1f, right = 8))
            addView(context.lineIcon(Tokens.Icon.COPY, Tokens.INK_DIM), context.lp(16, 16))
            contentDescription = "复制 $label 地址 $url"
            setOnClickListener { copy(url, "$label 地址") }
        })
    }

    private fun LinearLayout.kv(key: String, value: String) {
        if (childCount > 0) addView(context.divider())
        addView(context.row().apply {
            setPadding(0, context.dp(13), 0, context.dp(13))
            addView(context.text(key, 12.5f, Tokens.INK_DIM), context.lp(WRAP, WRAP, right = 10))
            addView(context.text(value, 12.5f, Tokens.INK, true).apply {
                gravity = android.view.Gravity.END
            }, context.lp(0, WRAP, 1f))
        })
    }

    private fun LinearLayout.example(label: String, command: String) {
        if (childCount > 0) addView(context.divider(0x20FFFFFF))
        addView(context.row().apply {
            addView(context.text(label, 12f, 0xFFFFB691.toInt(), true), context.lp(0, WRAP, 1f))
            addView(context.lineIcon(Tokens.Icon.COPY, Tokens.BG).apply {
                importantForAccessibility = View.IMPORTANT_FOR_ACCESSIBILITY_YES
                contentDescription = "复制$label"
                pad(11)
                setOnClickListener { copy(command, label) }
            }, context.lp(38, 38))
        })
        addView(context.mono(command, 12.5f, Tokens.BG).apply {
            setTextIsSelectable(true)
            setLineSpacing(context.dpF(4f), 1f)
        }, context.lp(MATCH, WRAP, bottom = 15))
    }

    private fun copy(text: String, label: String) {
        val clipboard = context.getSystemService(ClipboardManager::class.java) ?: return context.tip("无法访问剪贴板")
        clipboard.setPrimaryClip(ClipData.newPlainText(label, text))
        context.tip("已复制$label")
    }

    private fun diagnostic(config: com.tiantong.spark.app.config.SparkConfig, toolCount: Int): String =
        buildString {
            appendLine("${ModuleIdentity.displayName(context)} 诊断")
            appendLine("moduleVersion=${versionOf(context.packageName)}")
            appendLine("hostVersion=${versionOf(DOUYIN_PACKAGE)}")
            appendLine("apiVersion=${ConfigContract.API_VERSION}")
            appendLine("provider=${ConfigContract.AUTHORITY}")
            appendLine("rest=http://127.0.0.1:19320/api")
            appendLine("mcp=http://127.0.0.1:19320/mcp")
            appendLine("hostAliveAt=${config.hostAliveAt}")
            appendLine(state.rosterDiagnostics())
            appendLine("snapshots=${config.snapshots.size}")
            appendLine("snapshotsBlankName=${config.snapshots.count { it.name.isBlank() && it.remark.isBlank() }}")
            appendLine("snapshotsBlankAvatar=${config.snapshots.count { it.avatar.isBlank() }}")
            appendLine("tools=$toolCount")
            appendLine("sentToday=${config.sentDays.values.count { it == today() }}")
        }

    private fun versionOf(pkg: String): String = runCatching {
        val info = context.packageManager.getPackageInfo(pkg, 0)
        info.versionName ?: "?"
    }.getOrDefault("未安装")

    private fun today(): String = TimeFmt.fmt("yyyy-MM-dd", locale = java.util.Locale.US)

    private companion object {
        const val DOUYIN_PACKAGE = "com.ss.android.ugc.aweme"
    }
}
