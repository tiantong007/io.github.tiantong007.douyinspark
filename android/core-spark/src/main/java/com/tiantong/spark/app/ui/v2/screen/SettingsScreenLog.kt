package com.tiantong.spark.app.ui.v2.screen

import com.tiantong.spark.core.TimeFmt
import android.view.View
import android.widget.LinearLayout
import android.widget.TextView
import com.tiantong.spark.app.ui.v2.comp.badge
import com.tiantong.spark.app.ui.v2.comp.chips
import com.tiantong.spark.app.ui.v2.comp.shape
import com.tiantong.spark.app.alarm.DailyAlarm
import com.tiantong.spark.app.alarm.WakeLog
import com.tiantong.spark.app.ui.v2.comp.MATCH
import com.tiantong.spark.app.ui.v2.comp.WRAP
import com.tiantong.spark.app.ui.v2.comp.column
import com.tiantong.spark.app.ui.v2.comp.dp
import com.tiantong.spark.app.ui.v2.comp.lp
import com.tiantong.spark.app.ui.v2.comp.row
import com.tiantong.spark.app.ui.v2.comp.text
import com.tiantong.spark.app.ui.v2.theme.Tokens
import com.tiantong.spark.app.ui.v2.comp.mono
import com.tiantong.spark.app.ui.v2.comp.dpF
import com.tiantong.spark.app.ui.v2.comp.tip

internal fun SettingsScreen.wakeSummary(): String {
    val last = WakeLog.entries(shell.state.config).lastOrNull { it.trigger != "手动测试" }
        ?: return "测试连接或查看记录"
    val outcome = last.outcome.ifBlank { if (last.method == DailyAlarm.LaunchMethod.FAILED) "启动失败" else "结果未确认" }
    return TimeFmt.fmt("MM-dd HH:mm", java.util.Date(last.at)) + " · " + outcome
}

internal fun SettingsScreen.showWakeLog() {
    val entries = WakeLog.entries(shell.state.config).asReversed()
    val sheet = com.tiantong.spark.app.ui.v2.comp.Sheet.open(shell.activity, "唤醒诊断") { body ->
        body.addView(ctx.text(wakeSummary(), Tokens.T_SUB, Tokens.INK))
        body.addView(ctx.text("测试只检查连接和消息服务，不发送消息，也不重启抖音。可选择延时测试后锁屏，再回到这里查看记录。", 12f, Tokens.INK_DIM),
            ctx.lp(MATCH, WRAP, top = 6))
        body.addView(ctx.mono(com.tiantong.spark.app.alarm.WakeSchedule.diagnostic(ctx), 12f, Tokens.INK_DIM),
            ctx.lp(MATCH, WRAP, top = 12))
        body.addView(ctx.text("历史记录", 14f, Tokens.INK, true), ctx.lp(MATCH, WRAP, top = 16))
        val lines = entries.joinToString("\n\n") { e ->
            val method = when (e.method) {
                DailyAlarm.LaunchMethod.ONLINE -> "复用进程"
                DailyAlarm.LaunchMethod.LAUNCHER -> "桌面入口"
                DailyAlarm.LaunchMethod.MONKEY -> "旧版冷启动"
                DailyAlarm.LaunchMethod.PRELOAD -> "静默预载"
                DailyAlarm.LaunchMethod.FAILED -> "未就绪"
            }
            listOf(TimeFmt.fmt("MM-dd HH:mm:ss", java.util.Date(e.at)) + " · " + e.trigger + " · " + method,
                e.path, e.outcome, e.detail, e.note.takeIf { it.startsWith("hostNote=") }.orEmpty())
                .filter { it.isNotBlank() }.joinToString("\n")
        }
        body.addView(ctx.mono(lines.ifBlank { "暂无记录" }, 12f, Tokens.INK),
            ctx.lp(MATCH, WRAP, top = 8))
    }
    sheet.footerButton("关闭", false) { it.dismiss() }
    sheet.footerButton("15 秒后测试", false) {
        it.dismiss()
        when {
            DailyAlarm.yieldsToFull(ctx) -> ctx.tip("双版同装，请在 Full 版使用唤醒")
            !exactAlarmOk() -> ctx.tip("延时测试需要精确闹钟权限，请先检查唤醒权限")
            DailyAlarm.scheduleTest(ctx) -> ctx.tip("15 秒后测试，现在可以锁屏", true)
            else -> ctx.tip("测试闹钟登记失败，请检查唤醒权限")
        }
    }
    sheet.footerButton("测试唤醒") { it.dismiss(); testWake() }
}

internal data class LogEntry(
    val kind: String,
    val time: String = "",
    val name: String = "",
    val state: Int = 0,
    val days: Int = 0,
    val text: String = "",
    val recover: String = "",
    val head: String = "",
    val sent: Int = 0,
    val skip: Int = 0,
    val fail: Int = 0,
    val tag: String = "",
    val who: String = "",
    val body: String = "",
)

internal fun SettingsScreen.showHostLog() {
        val activity = shell.activity
        val entries = parseHostNote(shell.state.config.hostNote)
        var bodyRef: LinearLayout? = null
        var renderRef: ((Int) -> Unit)? = null

        val render: (Int) -> Unit = { f ->
            bodyRef?.let { body ->
                body.removeAllViews()
                val st = entries.filter { it.kind == "state" }
                val lit = st.count { it.state == 1 }
                val wait = st.count { it.state == 2 || it.state == 3 }
                val none = st.count { it.state == -1 }
                val sentN = entries.filter { it.kind == "result" }.sumOf { it.sent }
                val bad = entries.count { it.kind == "bad" }
                val head = if (entries.isEmpty()) {
                    "宿主还没回写过东西。进一次抖音，再回来点刷新。"
                } else {
                    "今天已发 $sentN 条 · 抓到 ${st.size} 个会话（在燃 $lit / 待回 $wait / 无火花 $none）" +
                        if (bad > 0) " · $bad 条异常" else ""
                }
                body.addView(ctx.text(head, Tokens.T_SUB, Tokens.INK_DIM).apply { setLineSpacing(ctx.dpF(2f), 1f) }, ctx.lp(MATCH, WRAP, bottom = 2))
                body.addView(ctx.chips(listOf("全部", "发送", "状态", "异常"), f) { i -> renderRef?.invoke(i) }, ctx.lp(MATCH, WRAP))
                val rows = when (f) {
                    1 -> entries.filter { it.kind == "result" || it.kind == "detail" }
                    2 -> st
                    3 -> entries.filter { it.kind == "bad" }
                    else -> entries
                }
                if (rows.isEmpty()) {
                    body.addView(
                        ctx.text(if (entries.isEmpty()) "没有内容。" else "这一类暂时没有记录。", Tokens.T_SUB, Tokens.INK_DIM).apply { setPadding(0, ctx.dp(18), 0, 0) },
                        ctx.lp(MATCH, WRAP),
                    )
                } else {
                    rows.asReversed().forEach { e -> body.addView(logRowView(e), ctx.lp(MATCH, WRAP)) }
                }
            }
        }
        renderRef = render

        com.tiantong.spark.app.ui.v2.comp.Sheet.open(activity, "运行日志", "宿主最近回写") { body ->
            bodyRef = body
            render(0)
        }
    }

internal fun SettingsScreen.logRowView(e: LogEntry): View {
        val time = ctx.text(e.time, Tokens.T_TINY, Tokens.INK_DIM)
        return when (e.kind) {
            "state" -> ctx.row().apply {
                setPadding(0, ctx.dp(7), 0, ctx.dp(7))
                addView(time, ctx.lp(56, WRAP))
                addView(
                    ctx.column().apply {
                        val line = ctx.row()
                        line.addView(ctx.text(e.name, Tokens.T_SUB, Tokens.INK, bold = true), ctx.lp(WRAP, WRAP))
                        val style = flameStyle(e.state)
                        line.addView(pill(style.first, style.second, style.third), ctx.lp(WRAP, WRAP).also { it.leftMargin = ctx.dp(6) })
                        addView(line, ctx.lp(MATCH, WRAP))
                        val detail = stateDetail(e)
                        if (detail.isNotEmpty()) addView(ctx.text(detail, Tokens.T_TINY, Tokens.INK_DIM), ctx.lp(MATCH, WRAP, top = 2))
                    },
                    ctx.lp(0, WRAP, 1f),
                )
            }
            "result" -> ctx.row().apply {
                setPadding(0, ctx.dp(7), 0, ctx.dp(7))
                addView(time, ctx.lp(56, WRAP))
                addView(
                    ctx.column().apply {
                        val line = ctx.row()
                        line.addView(ctx.text(e.head, Tokens.T_SUB, Tokens.INK, bold = true), ctx.lp(WRAP, WRAP))
                        line.addView(pill("已发 ${e.sent}", if (e.sent > 0) Tokens.OK else Tokens.INK_DIM, if (e.sent > 0) Tokens.OK_SOFT else Tokens.SEG_BG), ctx.lp(WRAP, WRAP).also { it.leftMargin = ctx.dp(6) })
                        line.addView(pill("跳过 ${e.skip}", Tokens.INK_DIM, Tokens.SEG_BG), ctx.lp(WRAP, WRAP).also { it.leftMargin = ctx.dp(4) })
                        line.addView(pill("失败 ${e.fail}", if (e.fail > 0) Tokens.DANGER else Tokens.INK_DIM, if (e.fail > 0) Tokens.DANGER_SOFT else Tokens.SEG_BG), ctx.lp(WRAP, WRAP).also { it.leftMargin = ctx.dp(4) })
                        addView(line, ctx.lp(MATCH, WRAP))
                    },
                    ctx.lp(0, WRAP, 1f),
                )
            }
            "detail" -> ctx.row().apply {
                setPadding(0, ctx.dp(5), 0, ctx.dp(5))
                addView(time, ctx.lp(56, WRAP))
                val fg = when (e.tag) { "已发" -> Tokens.OK; "失败" -> Tokens.DANGER; else -> Tokens.WARN }
                val bg = when (e.tag) { "已发" -> Tokens.OK_SOFT; "失败" -> Tokens.DANGER_SOFT; else -> Tokens.WARN_SOFT }
                addView(pill(e.tag, fg, bg), ctx.lp(WRAP, WRAP).also { it.rightMargin = ctx.dp(8) })
                addView(ctx.text(e.who, Tokens.T_SUB, Tokens.INK), ctx.lp(0, WRAP, 1f))
            }
            else -> ctx.row().apply {
                setPadding(0, ctx.dp(5), 0, ctx.dp(5))
                addView(time, ctx.lp(56, WRAP))
                val color = when (e.kind) { "bad" -> Tokens.DANGER; "warn" -> Tokens.WARN; "ok" -> Tokens.OK; else -> Tokens.INK_DIM }
                addView(ctx.text(e.body, Tokens.T_SUB, color).apply { setLineSpacing(ctx.dpF(2f), 1f) }, ctx.lp(0, WRAP, 1f))
            }
        }
    }

internal fun SettingsScreen.pill(label: String, fg: Int, bg: Int): TextView =
        ctx.badge(label, fg, bg)

internal fun SettingsScreen.flameStyle(state: Int): Triple<String, Int, Int> = when (state) {
        1 -> Triple("已燃", Tokens.OK, Tokens.OK_SOFT)
        2 -> Triple("待互动", Tokens.WARN, Tokens.WARN_SOFT)
        3 -> Triple("待重燃", Tokens.INFO, Tokens.INFO_SOFT)
        else -> Triple("无火花", Tokens.MUTED, Tokens.MUTED_SOFT)
    }

internal fun SettingsScreen.stateDetail(e: LogEntry): String {
        val parts = ArrayList<String>()
        if (e.days > 0) parts.add("火花 ${e.days} 天")
        if (e.recover.isNotEmpty()) parts.add(e.recover)
        if (e.state == 3 && e.text.isNotEmpty() && !e.text.matches(DIGIT_RE)) parts.add(e.text)
        if (e.state == -1) parts.add("无火花")
        return parts.joinToString(" · ")
    }

private val lineRe = Regex("^(\\d\\d-\\d\\d \\d\\d:\\d\\d:\\d\\d)\\s+([\\s\\S]*)$")
private val stateRe = Regex("^(.+?) · hasSpark=(true|false) state=(-?\\d+) days=(\\d+) text=(.*?)(?: level=|$)")
private val rawRe = Regex("^raw\\[(.*?)\\]=([\\s\\S]*)$")
private val resultRe = Regex("^(手动发送|续火花结果)：已发 (\\d+) / 跳过 (\\d+) / 失败 (\\d+)")
private val detailRe = Regex("^(已发|跳过|失败)：(.*)$")

private val DIGIT_RE = Regex("^\\d+$")
private val NO_SPARK_RE = Regex("\\s*·\\s*无火花数据\\s*")
private val BAD_RE = Regex("失败|错误|未就绪|不可读|异常|Exception|error", RegexOption.IGNORE_CASE)
private val OK_RE = Regex("已发|成功|已同步|已刷新")
private val WARN_RE = Regex("跳过|等待|未开始")

internal fun SettingsScreen.parseHostNote(raw: String): List<LogEntry> {
        val out = ArrayList<LogEntry>()
        if (raw.isBlank()) return out
        var last = -1
        raw.split("\n").forEach { rawLine ->
            val l = rawLine.trim()
            if (l.isEmpty()) return@forEach
            val m = lineRe.find(l)
            val time = m?.groupValues?.get(1) ?: ""
            val body = m?.groupValues?.get(2) ?: l
            val st = stateRe.find(body)
            if (st != null) {
                out.add(
                    LogEntry(
                        kind = "state",
                        time = time,
                        name = st.groupValues[1],
                        state = st.groupValues[3].toIntOrNull() ?: 0,
                        days = st.groupValues[4].toIntOrNull() ?: 0,
                        text = st.groupValues[5].trim(),
                    ),
                )
                last = out.size - 1
                return@forEach
            }
            val rw = rawRe.find(body)
            if (rw != null) {
                if (last >= 0 && out[last].name == rw.groupValues[1]) {
                    val par = runCatching { org.json.JSONObject(rw.groupValues[2]) }.getOrNull()
                    val arr = par?.optJSONArray("flame_infos")
                    if (arr != null) {
                        for (k in 0 until arr.length()) {
                            val f = arr.optJSONObject(k) ?: continue
                            if (f.optInt("state") == 3 && f.optInt("recover_need_days", 0) > 0) {
                                out[last] = out[last].copy(recover = "重燃 ${f.optInt("recover_days")}/${f.optInt("recover_need_days")}")
                                break
                            }
                        }
                    }
                }
                return@forEach
            }
            if (body.contains("无火花数据")) {
                out.add(LogEntry(kind = "state", time = time, name = body.replace(NO_SPARK_RE, ""), state = -1))
                last = out.size - 1
                return@forEach
            }
            val rs = resultRe.find(body)
            if (rs != null) {
                out.add(LogEntry(kind = "result", time = time, head = rs.groupValues[1], sent = rs.groupValues[2].toIntOrNull() ?: 0, skip = rs.groupValues[3].toIntOrNull() ?: 0, fail = rs.groupValues[4].toIntOrNull() ?: 0))
                return@forEach
            }
            val dt = detailRe.find(body)
            if (dt != null) {
                out.add(LogEntry(kind = "detail", time = time, tag = dt.groupValues[1], who = dt.groupValues[2]))
                return@forEach
            }
            val kind = when {
                body.startsWith("待发") -> "warn"
                BAD_RE.containsMatchIn(body) -> "bad"
                OK_RE.containsMatchIn(body) -> "ok"
                WARN_RE.containsMatchIn(body) -> "warn"
                else -> "plain"
            }
            out.add(LogEntry(kind = kind, time = time, body = body))
        }
        return out
    }
