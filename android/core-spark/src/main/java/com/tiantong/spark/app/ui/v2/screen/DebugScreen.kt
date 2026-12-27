package com.tiantong.spark.app.ui.v2.screen

import com.tiantong.spark.core.TimeFmt
import android.content.ClipData
import android.content.ClipboardManager
import android.view.View
import android.widget.LinearLayout
import com.tiantong.spark.app.provider.ConfigContract
import com.tiantong.spark.host.bridge.ModuleIdentity
import com.tiantong.spark.app.ui.v2.comp.mono
import com.tiantong.spark.app.ui.v2.comp.rounded
import com.tiantong.spark.app.ui.v2.comp.Hero
import com.tiantong.spark.app.ui.v2.comp.HeroMetric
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
import java.util.Date

class DebugScreen(shell: Shell) : PageView {

    private val context = shell.context
    private val state = shell.state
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
        val config = state.config
        val toolCount = catalogCount()
        val online = state.hostOnline()
        val today = today()
        root.addView(
            Hero(
                context, "调试服务 · Full", if (online) "抖音在线" else "抖音离线",
                if (online) Tokens.STATUS_OK else Tokens.STATUS_OFF,
            ).apply {
                metrics(
                    HeroMetric("工具", if (toolCount > 0) toolCount.toString() else "—"),
                    HeroMetric("会话快照", config.snapshots.size),
                    HeroMetric("今日已发", config.sentDays.values.count { it == today }, Tokens.STATUS_OK),
                )
                footer("本机" to "127.0.0.1:19320", "API 版本" to ConfigContract.API_VERSION.toString())
            },
        )

        root.addView(
            context.card().apply {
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
                kv("宿主存活", if (config.hostAliveAt > 0) TimeFmt.fmt("MM-dd HH:mm:ss", Date(config.hostAliveAt), java.util.Locale.US) else "未连接")
            },
        )

        root.addView(context.sectionLabel("命令行示例"))
        root.addView(
            context.card().apply {
                addView(
                    context.mono(
                        "curl -s http://127.0.0.1:19320/api\n" +
                            "curl -s -X POST http://127.0.0.1:19320/api/getConversations \\\n" +
                            "  -H 'Content-Type: application/json' \\\n" +
                            "  -d '{\"withSpark\":true,\"limit\":5}'",
                        11.5f, Tokens.EDITOR_TEXT,
                    ).apply {
                        rounded(Tokens.EDITOR_BG, Tokens.R_MD)
                        setPadding(context.dp(12), context.dp(10), context.dp(12), context.dp(10))
                    },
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
            appendLine("${ModuleIdentity.displayName(context)} 诊断")
            appendLine("moduleVersion=${versionOf(context.packageName)}")
            appendLine("hostVersion=${versionOf(DOUYIN_PACKAGE)}")
            appendLine("apiVersion=${ConfigContract.API_VERSION}")
            appendLine("provider=${ConfigContract.AUTHORITY}")
            appendLine("rest=http://127.0.0.1:19320/api")
            appendLine("mcp=http://127.0.0.1:19320/mcp")
            appendLine("hostAliveAt=${config.hostAliveAt}")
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

    private fun catalogCount(): Int = runCatching {
        val raw = context.assets.open("tools_catalog.json").bufferedReader().use { it.readText() }
        JSONObject(raw).optInt("count", 0)
    }.getOrDefault(0)

    private fun today(): String = TimeFmt.fmt("yyyy-MM-dd", locale = java.util.Locale.US)

    private companion object {
        const val DOUYIN_PACKAGE = "com.ss.android.ugc.aweme"
    }
}
