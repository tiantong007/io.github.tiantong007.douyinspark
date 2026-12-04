package com.tiantong.spark.app.ui.v2.screen

import android.app.TimePickerDialog
import android.view.Gravity
import android.view.View
import android.widget.LinearLayout
import android.widget.TextView
import com.tiantong.spark.app.ui.v2.comp.chips
import com.tiantong.spark.app.ui.v2.comp.gradient
import com.tiantong.spark.app.ui.v2.comp.shape
import com.tiantong.spark.app.alarm.DailyAlarm
import com.tiantong.spark.app.alarm.RootShell
import com.tiantong.spark.app.alarm.WakeLog
import com.tiantong.spark.app.config.RenewRules
import com.tiantong.spark.app.ui.v2.comp.MATCH
import com.tiantong.spark.app.ui.v2.comp.WRAP
import com.tiantong.spark.app.ui.v2.comp.card
import com.tiantong.spark.app.ui.v2.comp.column
import com.tiantong.spark.app.ui.v2.comp.dp
import com.tiantong.spark.app.ui.v2.comp.lp
import com.tiantong.spark.app.ui.v2.comp.note
import com.tiantong.spark.app.ui.v2.comp.row
import com.tiantong.spark.app.ui.v2.comp.settingRow
import com.tiantong.spark.app.ui.v2.comp.text
import com.tiantong.spark.app.ui.v2.comp.tip
import com.tiantong.spark.app.ui.v2.nav.Page
import com.tiantong.spark.app.ui.v2.nav.PageView
import com.tiantong.spark.app.ui.v2.nav.Shell
import com.tiantong.spark.app.ui.v2.theme.Tokens
import com.tiantong.spark.BuildConfig
import com.tiantong.spark.app.ui.v2.comp.mono
import com.tiantong.spark.app.ui.v2.comp.divider
import com.tiantong.spark.app.ui.v2.comp.dpF

class SettingsScreen(internal val shell: Shell) : PageView {

    private companion object {
        const val REPO_URL = "https://github.com/tiantong007/io.github.tiantong007.douyinspark"
        const val ISSUE_URL = REPO_URL + "/issues"
        const val DOUYIN_PACKAGE = "com.ss.android.ugc.aweme"
    }

    internal val ctx = shell.context
    private var rootView: LinearLayout? = null

    override fun root(): View {
        val view = rootView ?: ctx.column().also { rootView = it }
        fill(view)
        return view
    }

    override fun refresh() {
        rootView?.let { fill(it) }
    }

    private fun fill(root: LinearLayout) {
        root.removeAllViews()
        val config = shell.state.config
        val autoOn = config.enabled
        val alarmOn = config.alarmHour >= 0

        root.addView(settingsHero())

        addRenewCard(root)
        addRulesCard(root)
        addRetryCard(root)
        addFinishCard(root)

        root.addView(secHead("数据与工具"))
        root.addView(
            ctx.card(8).apply {
                addView(
                    ctx.settingRow(
                        "", "运行日志", "抖音进程最近写下的话", "查看", emoji = "📖",
                        onClick = { showHostLog() },
                    ),
                )
                addView(ctx.divider())
                addView(
                    ctx.settingRow(
                        "", "系统诊断", "安装包自校验", "正常", emoji = "🛡",
                        onClick = { showSelfCheck() },
                    ),
                )
            },
        )

        root.addView(secHead("关于"))
        root.addView(
            ctx.card(8).apply {
                addView(ctx.settingRow("", "版本", "", versionText(), emoji = "ℹ️"))
                addView(ctx.divider())
                addView(
                    ctx.settingRow(
                        "", "许可与来源", "Apache-2.0", "查看", emoji = "📜",
                        onClick = { showLicense() },
                    ),
                )
                addView(ctx.divider())
                addView(
                    ctx.settingRow(
                        "", "源码", "github.com/tiantong007", "", emoji = "🔗",
                        onClick = {
                            runCatching {
                                ctx.startActivity(
                                    android.content.Intent(
                                        android.content.Intent.ACTION_VIEW,
                                        android.net.Uri.parse(REPO_URL),
                                    ).addFlags(android.content.Intent.FLAG_ACTIVITY_NEW_TASK),
                                )
                            }
                        },
                    ),
                )
                addView(ctx.divider())
                addView(
                    ctx.settingRow("", "使用文档", "", "查看", emoji = "📘", onClick = { shell.go(Page.DOCS) }),
                )
                addView(ctx.divider())
                addView(
                    ctx.settingRow(
                        "", "问题反馈", "GitHub Issues", "打开", emoji = "✉️",
                        onClick = { openUrl(ISSUE_URL) },
                    ),
                )
            },
        )

        root.addView(android.view.View(ctx), ctx.lp(MATCH, 28))
    }

    private fun settingsHero(): View {
        val config = shell.state.config
        val on = config.enabled
        val alarmOn = config.alarmHour >= 0
        val tstr = if (alarmOn) formatClock(config.alarmHour, config.alarmMinute) else "—"
        val frame = android.widget.FrameLayout(ctx).apply {
            background = ctx.gradient(Tokens.HERO_START, Tokens.HERO_END, Tokens.R_XL)
            layoutParams = ctx.lp(MATCH, WRAP, top = 10, bottom = 4)
        }
        val body = ctx.column().apply { setPadding(ctx.dp(18), ctx.dp(14), ctx.dp(18), ctx.dp(15)) }
        frame.addView(body, android.widget.FrameLayout.LayoutParams(MATCH, WRAP))
        body.addView(
            ctx.row().apply {
                gravity = Gravity.CENTER_VERTICAL
                addView(
                    View(ctx).apply { background = ctx.shape(if (on) 0xFF35D0A5.toInt() else 0xFF8A8F98.toInt(), 5) },
                    ctx.lp(5, 5, right = 7),
                )
                addView(ctx.text("自动续火花 · " + (if (on) "已开启" else "已关闭") + " · 规则" + (if (config.renewRules.isDefault) "默认" else "自定义"), 11.5f, Tokens.ON_HERO_DIM))
            },
        )
        body.addView(
            ctx.row().apply {
                addView(hstat(tstr, "每天唤醒"), ctx.lp(0, WRAP, 1f))
                addView(hstat(if (alarmOn) "正常" else "未启用", "调度兜底"), ctx.lp(0, WRAP, 1f))
                addView(hstat(if (config.checkAtAlarmOnly) "开" else "关", "只在设定时间"), ctx.lp(0, WRAP, 1f))
            },
            ctx.lp(MATCH, WRAP, top = 10),
        )
        return frame
    }

    private fun hstat(value: String, label: String): View =
        ctx.column().apply {
            addView(ctx.text(value, 18f, Tokens.ON_HERO, bold = true))
            addView(ctx.text(label, 10.5f, Tokens.ON_HERO_FAINT), ctx.lp(WRAP, WRAP, top = 2))
        }

    internal fun groupGap(): View =
        View(ctx).apply { layoutParams = ctx.lp(MATCH, ctx.dp(10)) }

    internal fun secHead(title: String, tip: String = ""): View =
        ctx.row().apply {
            gravity = Gravity.CENTER_VERTICAL
            layoutParams = ctx.lp(MATCH, WRAP, top = 18, bottom = 8)
            setPadding(ctx.dp(4), 0, ctx.dp(4), 0)
            val accent =
                when {
                    title.startsWith("续火花规则") -> Tokens.INFO
                    title.startsWith("续火花") -> Tokens.ACCENT
                    title.startsWith("数据") -> Tokens.OK
                    else -> Tokens.MUTED
                }
            addView(
                View(ctx).apply { background = ctx.shape(accent, 3) },
                ctx.lp(3, 15, right = 8),
            )
            addView(ctx.text(title, 14.5f, Tokens.INK, bold = true), ctx.lp(0, WRAP, 1f))
            if (tip.isNotBlank()) {
                addView(
                    ctx.text("?", 11f, Tokens.INK_FAINT, bold = true).apply {
                        gravity = Gravity.CENTER
                        background = ctx.shape(Tokens.SEG_BG, 9)
                        isClickable = true
                        setOnClickListener { showTip(title, tip) }
                    },
                    ctx.lp(18, 18),
                )
            }
        }

    private fun showTip(title: String, tip: String) {
        android.app.AlertDialog.Builder(ctx).setTitle(title).setMessage(tip)
            .setPositiveButton("知道了", null).show()
    }

    internal fun formatClock(hour: Int, minute: Int): String =
        (if (hour < 10) "0$hour" else "$hour") + ":" + (if (minute < 10) "0$minute" else "$minute")

    internal fun pickTime() {
        val config = shell.state.config
        val hour = if (config.alarmHour < 0) 8 else config.alarmHour
        val minute = if (config.alarmHour < 0) 0 else config.alarmMinute
        runCatching {
            TimePickerDialog(
                shell.activity,
                { _, h, m ->
                    shell.state.update { it.copy(alarmHour = h, alarmMinute = m, alarmAsked = true) }
                    DailyAlarm.schedule(ctx, h, m)
                    shell.rebuild()
                    ctx.tip("已设为 ${formatClock(h, m)}")
                },
                hour,
                minute,
                true,
            ).show()
        }
    }

    internal fun afterRunLabel(action: String): String = when (action) {
        "kill" -> "关闭抖音"
        "keep" -> "留在抖音"
        else -> "回到原应用"
    }

    internal fun launchModeLabel(mode: String): String = when (mode) {
        "root" -> "仅 root"
        "preload" -> "仅免 root"
        else -> "自动"
    }

    internal fun launchModeSub(mode: String): String = when (mode) {
        "root" -> "只走 su，未授权则失败"
        "preload" -> "只走抖音 provider，不用 su"
        else -> "root 优先，失败回退免 root"
    }

    internal fun showLaunchModeDialog() {
        val labels = arrayOf(
            "自动\nroot 优先，失败后回退免 root",
            "仅 root\nsu 未授权时直接失败，不回退",
            "仅免 root\n不调用 su，靠抖音「自启动」拉起后台",
        )
        val keys = arrayOf("auto", "root", "preload")
        val cur = keys.indexOf(shell.state.config.launchMode).coerceAtLeast(0)
        android.app.AlertDialog.Builder(ctx)
            .setTitle("启动方式")
            .setSingleChoiceItems(labels, cur) { dialog, which ->
                shell.state.update { it.copy(launchMode = keys[which]) }
                dialog.dismiss()
                shell.rebuild()
            }
            .setNegativeButton("取消", null)
            .show()
    }

    internal fun showAfterRunDialog() {
        val labels = arrayOf(
            "回到运行前的应用（推荐）\n运行前在哪个 App，跑完就切回哪个；运行前息屏则只关抖音、不点亮",
            "关闭抖音\n跑完只把抖音关掉，停在桌面",
            "留在抖音\n跑完不动，抖音留在前台",
        )
        val keys = arrayOf("restore", "kill", "keep")
        val cur = keys.indexOf(shell.state.config.afterRunAction).coerceAtLeast(0)
        android.app.AlertDialog.Builder(ctx)
            .setTitle("任务完成后")
            .setSingleChoiceItems(labels, cur) { dialog, which ->
                shell.state.update { it.copy(afterRunAction = keys[which]) }
                dialog.dismiss()
                shell.rebuild()
            }
            .setNegativeButton("取消", null)
            .show()
    }

    internal fun pickRetryTime() {
        val c = shell.state.config
        val h = if (c.retryStartHour < 0) 22 else c.retryStartHour
        val m = if (c.retryStartHour < 0) 0 else c.retryStartMinute
        runCatching {
            val dialog = TimePickerDialog(
                shell.activity,
                { _, hh, mm ->
                    shell.state.update { it.copy(retryStartHour = hh, retryStartMinute = mm) }
                    shell.rebuild()
                    ctx.tip("从 ${formatClock(hh, mm)} 起补发")
                },
                h,
                m,
                true,
            )

            dialog.setButton(android.content.DialogInterface.BUTTON_NEUTRAL, "不限") { _, _ ->
                shell.state.update { it.copy(retryStartHour = -1) }
                shell.rebuild()
                ctx.tip("不限起始时间，到点就补")
            }
            dialog.show()
        }
    }

    internal fun editInt(title: String, cur: Int, lo: Int, hi: Int, onSet: (Int) -> Unit) {
        val input =
            android.widget.EditText(ctx).apply {
                setText(cur.toString())
                inputType = android.text.InputType.TYPE_CLASS_NUMBER
                setSelection(text.length)
            }
        android.app.AlertDialog.Builder(ctx)
            .setTitle(title)
            .setView(input)
            .setPositiveButton("保存") { _, _ ->
                val v = input.text.toString().toIntOrNull()?.coerceIn(lo, hi)
                if (v != null) {
                    onSet(v)
                    shell.rebuild()
                }
            }
            .setNegativeButton("取消", null)
            .show()
    }

    internal fun updRules(block: (RenewRules) -> RenewRules) {
        shell.state.update { it.copy(renewRules = block(it.renewRules)) }
        shell.rebuild()
    }

    internal fun formatWindow(start: Int, end: Int): String =
        if (start < 0 || end < 0 || (start == 0 && end == 0)) {
            "全天"
        } else {
            formatClock(start / 60, start % 60) + " – " + formatClock(end / 60, end % 60)
        }

    internal fun confirmResetRules() {
        android.app.AlertDialog.Builder(ctx)
            .setTitle("恢复默认规则")
            .setMessage("恢复为：续待发、续待重燃、群聊参与、不限天数、全天发送。")
            .setNegativeButton("取消", null)
            .setPositiveButton("恢复") { _, _ ->
                updRules { RenewRules() }
            }
            .show()
    }

    private fun applyWindow(start: Int, end: Int) {
        val config = shell.state.config
        val full = start < 0 || end < 0 || (start == 0 && end == 0)
        fun within(minute: Int): Boolean =
            full || if (start < end) minute in start until end else minute >= start || minute < end
        val alarmBad = !full && config.alarmHour >= 0 && !within(config.alarmHour * 60 + config.alarmMinute)
        val retryBad = !full && config.retryEnabled && config.retryStartHour >= 0 &&
            !within(config.retryStartHour * 60 + config.retryStartMinute)
        fun save() {
            updRules { it.copy(windowStart = start, windowEnd = end) }
            ctx.tip("发送时段 ${formatWindow(start, end)}")
        }
        if (alarmBad || retryBad) {
            val why = buildString {
                if (alarmBad) {
                    append("定时唤醒是 ${formatClock(config.alarmHour, config.alarmMinute)}，不在发送时段内；到点醒来自动轮会直接跳过。")
                }
                if (retryBad) {
                    if (isNotEmpty()) append("\n")
                    append("补发开始时间是 ${formatClock(config.retryStartHour, config.retryStartMinute)}，也不在发送时段内；补发同样会被跳过。")
                }
            }
            android.app.AlertDialog.Builder(ctx)
                .setTitle("发送时段和定时任务冲突")
                .setMessage(why + "\n发送时段是 ${formatWindow(start, end)}。")
                .setNegativeButton("取消", null)
                .setPositiveButton("仍然保存") { _, _ -> save() }
                .show()
        } else {
            save()
        }
    }

    internal fun pickRenewWindow() {
        val rules = shell.state.config.renewRules
        val sh = if (rules.windowStart < 0) 8 else rules.windowStart / 60
        val sm = if (rules.windowStart < 0) 0 else rules.windowStart % 60
        runCatching {
            val startDialog =
                TimePickerDialog(
                    shell.activity,
                    { _, h, m ->
                        val start = h * 60 + m
                        val endDialog =
                            TimePickerDialog(
                                shell.activity,
                                { _, eh, em ->
                                    val end = eh * 60 + em
                                    applyWindow(start, end)
                                },
                                if (rules.windowEnd < 0) 23 else rules.windowEnd / 60,
                                if (rules.windowEnd < 0) 59 else rules.windowEnd % 60,
                                true,
                            )
                        endDialog.setTitle("结束时间")
                        endDialog.setButton(android.content.DialogInterface.BUTTON_NEUTRAL, "不限") { _, _ ->
                            updRules { it.copy(windowStart = -1, windowEnd = -1) }
                            ctx.tip("发送时段不限（全天）")
                        }
                        endDialog.show()
                    },
                    sh,
                    sm,
                    true,
                )
            startDialog.setTitle("开始时间")
            startDialog.setButton(android.content.DialogInterface.BUTTON_NEUTRAL, "不限") { _, _ ->
                updRules { it.copy(windowStart = -1, windowEnd = -1) }
                ctx.tip("发送时段不限（全天）")
            }
            startDialog.show()
        }.onFailure { ctx.tip("无法打开时间选择") }
    }

    private fun exactAlarmOk(): Boolean =
        if (android.os.Build.VERSION.SDK_INT >= 31) {
            (ctx.getSystemService(android.content.Context.ALARM_SERVICE) as android.app.AlarmManager).canScheduleExactAlarms()
        } else {
            true
        }

    private fun batteryOk(): Boolean =
        (ctx.getSystemService(android.content.Context.POWER_SERVICE) as android.os.PowerManager)
            .isIgnoringBatteryOptimizations(ctx.packageName)

    @Volatile
    private var autoStartMap: Map<String, Boolean> = emptyMap()

    @Volatile
    private var autoStartAt: Map<String, Long> = emptyMap()
    private val autoStartInflight = java.util.concurrent.ConcurrentHashMap<String, Boolean>()

    private fun miuiAutoStart(pkg: String): Boolean? {
        val now = System.currentTimeMillis()
        val stale = now - (autoStartAt[pkg] ?: 0L) > 2000L
        if (stale && autoStartInflight.putIfAbsent(pkg, true) == null) {
            Thread {
                val v = runCatching {
                    val out = RootShell.appopsGet(pkg, 10008) ?: return@runCatching null
                    val line = out.lineSequence().firstOrNull { it.contains("10008") }
                        ?: return@runCatching null
                    when {
                        line.contains("allow") -> true
                        line.contains("ignore") || line.contains("deny") -> false
                        else -> null
                    }
                }.getOrNull()
                if (v != null) {
                    autoStartMap = autoStartMap + (pkg to v)
                    autoStartAt = autoStartAt + (pkg to System.currentTimeMillis())
                    shell.activity.runOnUiThread { shell.rebuild() }
                }
                autoStartInflight.remove(pkg)
            }.start()
        }
        return autoStartMap[pkg]
    }

    private fun testWake() {
        ctx.tip("正在测试…")
        Thread {
            val method = runCatching { DailyAlarm.launchDouyin(ctx) }
                .getOrElse { DailyAlarm.LaunchMethod.FAILED }
            val text = when (method) {
                DailyAlarm.LaunchMethod.MONKEY -> "成功：已通过 root 拉起抖音"
                DailyAlarm.LaunchMethod.PRELOAD -> "成功：已通过免 root 通道拉起抖音"
                else -> "失败：" + (DailyAlarm.lastLaunchError ?: "未知原因")
            }
            val extra = DailyAlarm.lastLaunchError.orEmpty()
            WakeLog.record(
                ctx, method,
                when {
                    method == DailyAlarm.LaunchMethod.FAILED -> "手动测试：" + extra.ifBlank { "未知原因" }
                    extra.isBlank() -> "手动测试"
                    else -> "手动测试；" + extra
                },
            )
            shell.activity.runOnUiThread { ctx.tip(text, true) }
        }.start()
    }

    internal fun alarmPermSummary(): String {
        val missing = ArrayList<String>()
        if (!exactAlarmOk()) missing.add("精确闹钟")
        if (!batteryOk()) missing.add("电池不限制")
        if (miuiAutoStart(ctx.packageName) == false) missing.add("本应用自启动")
        if (shell.state.config.launchMode != "root" && miuiAutoStart(DOUYIN_PACKAGE) == false) {
            missing.add("抖音自启动")
        }
        return if (missing.isEmpty()) "已就绪" else "还需：" + missing.joinToString("、")
    }

    private fun openSys(intent: android.content.Intent) {
        runCatching { ctx.startActivity(intent.addFlags(android.content.Intent.FLAG_ACTIVITY_NEW_TASK)) }
    }

    internal fun showAlarmPerm() {
        val selfPkg = "package:" + ctx.packageName
        val douyinPkg = "package:" + DOUYIN_PACKAGE
        com.tiantong.spark.app.ui.v2.comp.Sheet.open(shell.activity, "定时唤醒权限") { body ->
            body.addView(
                ctx.note(
                    "为确保到点能唤醒，建议开启下面各项。点右侧「去开启」跳到系统设置，开不开由你自己决定。",
                    Tokens.WARN,
                    Tokens.WARN_SOFT,
                ),
            )
            fun rowPrem(
                title: String,
                sub: String,
                ok: Boolean?,
                action: android.content.Intent?,
                passive: String = "按需",
            ) {
                val act = action
                val state = when {
                    ok == true -> "已开启"
                    ok == false && act != null -> "去开启"
                    else -> passive
                }
                body.addView(
                    ctx.settingRow(
                        if (ok == true) Tokens.Icon.CHECK else Tokens.Icon.REFRESH,
                        title,
                        sub,
                        state,
                        glyphColor = if (ok == true) 0xFF35D0A5.toInt() else Tokens.INK_DIM,
                        onClick = if (ok != true && act != null) ({ openSys(act) }) else null,
                    ),
                )
            }
            rowPrem(
                "精确闹钟", "到点准时触发（Android 12+ 需授权）", exactAlarmOk(),
                android.content.Intent(android.provider.Settings.ACTION_REQUEST_SCHEDULE_EXACT_ALARM, android.net.Uri.parse(selfPkg)),
            )
            rowPrem(
                "电池不限制", "防止后台被省电策略冻结", batteryOk(),
                android.content.Intent(android.provider.Settings.ACTION_REQUEST_IGNORE_BATTERY_OPTIMIZATIONS, android.net.Uri.parse(selfPkg)),
            )
            rowPrem(
                "本应用自启动", "系统清理后台后仍能被闹钟叫醒", miuiAutoStart(ctx.packageName),
                android.content.Intent(android.provider.Settings.ACTION_APPLICATION_DETAILS_SETTINGS, android.net.Uri.parse(selfPkg)),
            )
            rowPrem(
                "抖音自启动", "免 root 唤醒要靠系统把抖音进程拉起来", miuiAutoStart(DOUYIN_PACKAGE),
                android.content.Intent(android.provider.Settings.ACTION_APPLICATION_DETAILS_SETTINGS, android.net.Uri.parse(douyinPkg)),
            )
            rowPrem(
                "抖音省电策略", "设为「无限制」，否则拉起后可能被立刻冻结", null,
                android.content.Intent(android.provider.Settings.ACTION_APPLICATION_DETAILS_SETTINGS, android.net.Uri.parse(douyinPkg)),
                passive = "去设置",
            )
            body.addView(
                ctx.settingRow(
                    Tokens.Icon.REFRESH,
                    "测试唤醒",
                    "立即跑一次，看现在能不能打开抖音",
                    "测试",
                    glyphColor = Tokens.INK_DIM,
                    onClick = { testWake() },
                ),
            )
        }
    }

    internal fun wakeSummary(): String {
        val entries = WakeLog.entries(shell.state.config)
        if (entries.isEmpty()) return "还没有记录"
        val ok = entries.count {
            it.method == DailyAlarm.LaunchMethod.MONKEY || it.method == DailyAlarm.LaunchMethod.PRELOAD
        }
        val fail = entries.count { it.method == DailyAlarm.LaunchMethod.FAILED }
        return "共 ${entries.size} 次 · 成功 $ok / 失败 $fail"
    }

    internal fun showWakeLog() {
        val entries = WakeLog.entries(shell.state.config).asReversed()
        val fmt = java.text.SimpleDateFormat("MM-dd HH:mm", java.util.Locale.getDefault())
        val body = if (entries.isEmpty()) {
            "还没有唤醒记录。"
        } else {
            entries.joinToString("\n") { e ->
                fmt.format(java.util.Date(e.at)) + "  " + when (e.method) {
                    DailyAlarm.LaunchMethod.MONKEY -> "root·拉起界面"
                    DailyAlarm.LaunchMethod.PRELOAD -> "免root·拉起后台"
                    DailyAlarm.LaunchMethod.FAILED -> "失败"
                } + if (e.detail.isNotBlank()) " · ${e.detail}" else ""
            }
        }
        com.tiantong.spark.app.ui.v2.comp.Sheet.open(shell.activity, "唤醒日志") { b ->
            b.addView(ctx.text(wakeSummary(), Tokens.T_SUB, Tokens.INK_DIM))
            b.addView(
                ctx.mono(body, 12f, Tokens.INK).apply { setLineSpacing(ctx.dpF(4f), 1f) },
                ctx.lp(MATCH, WRAP, top = 8),
            )
            b.addView(
                ctx.text(
                    "说明：定时唤醒通过 root 拉起抖音界面。重装本应用后 KernelSU/Magisk 的授权会被撤销，需要重新授予。",
                    11f, Tokens.INK_FAINT,
                ),
                ctx.lp(MATCH, WRAP, top = 10),
            )
        }
    }

    private data class LogEntry(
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

    private fun showHostLog() {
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
                        ctx.text(if (entries.isEmpty()) "没有内容。" else "这一类暂时没有记录。", Tokens.T_SUB, Tokens.INK_FAINT).apply { setPadding(0, ctx.dp(18), 0, 0) },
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

    private fun logRowView(e: LogEntry): View {
        val time = ctx.text(e.time, Tokens.T_TINY, Tokens.INK_FAINT)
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

    private fun pill(label: String, fg: Int, bg: Int): TextView =
        ctx.text(label, 10f, fg, bold = true).apply {
            setPadding(ctx.dp(6), ctx.dp(2), ctx.dp(6), ctx.dp(2))
            background = ctx.shape(bg, Tokens.R_PILL)
        }

    private fun flameStyle(state: Int): Triple<String, Int, Int> = when (state) {
        1 -> Triple("在燃", Tokens.OK, Tokens.OK_SOFT)
        2 -> Triple("待对方回", Tokens.WARN, Tokens.WARN_SOFT)
        3 -> Triple("可重燃", Tokens.INFO, Tokens.INFO_SOFT)
        else -> Triple("无火花", Tokens.MUTED, Tokens.MUTED_SOFT)
    }

    private fun stateDetail(e: LogEntry): String {
        val parts = ArrayList<String>()
        if (e.days > 0) parts.add("火花 ${e.days} 天")
        if (e.recover.isNotEmpty()) parts.add(e.recover)
        if (e.state == 3 && e.text.isNotEmpty() && !e.text.matches(Regex("^\\d+$"))) parts.add(e.text)
        if (e.state == -1) parts.add("无火花")
        return parts.joinToString(" · ")
    }

    private fun parseHostNote(raw: String): List<LogEntry> {
        val out = ArrayList<LogEntry>()
        if (raw.isBlank()) return out
        val lineRe = Regex("^(\\d\\d-\\d\\d \\d\\d:\\d\\d:\\d\\d)\\s+([\\s\\S]*)$")
        val stateRe = Regex("^(.+?) · hasSpark=(true|false) state=(-?\\d+) days=(\\d+) text=(.*?)(?: level=|$)")
        val rawRe = Regex("^raw\\[(.*?)\\]=([\\s\\S]*)$")
        val resultRe = Regex("^(手动发送|续火花结果)：已发 (\\d+) / 跳过 (\\d+) / 失败 (\\d+)")
        val detailRe = Regex("^(已发|跳过|失败)：(.*)$")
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
                out.add(LogEntry(kind = "state", time = time, name = body.replace(Regex("\\s*·\\s*无火花数据\\s*"), ""), state = -1))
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
                Regex("失败|错误|未就绪|不可读|异常|Exception|error", RegexOption.IGNORE_CASE).containsMatchIn(body) -> "bad"
                Regex("已发|成功|已同步|已刷新").containsMatchIn(body) -> "ok"
                Regex("跳过|等待|未开始").containsMatchIn(body) -> "warn"
                else -> "plain"
            }
            out.add(LogEntry(kind = kind, time = time, body = body))
        }
        return out
    }

    private fun showSelfCheck() {
        val info = buildString {
            append("版本：").append(versionText()).append('\n')
            append("包名：").append(ctx.packageName).append('\n')
            append("资源指纹：").append(BuildConfig.CONTENT_SHA256.take(16)).append("…\n")
            append("ABI：").append(android.os.Build.SUPPORTED_ABIS.firstOrNull().orEmpty()).append('\n')
            append('\n')
            append("打开界面时会在后台核一遍签名证书与资源指纹，结果写进模块日志：")
            append("「自校验：签名 OK / 资源指纹 OK」。")
        }
        shell.activity.let { activity ->
            com.tiantong.spark.app.ui.v2.comp.Sheet.open(activity, "安装包自校验") { body ->
                body.addView(
                    ctx.mono(info, 12f, Tokens.INK).apply { setLineSpacing(ctx.dpF(4f), 1f) },
                    ctx.lp(MATCH, WRAP, top = 8),
                )
            }
        }
    }

    private fun openUrl(url: String) {
        runCatching {
            ctx.startActivity(
                android.content.Intent(android.content.Intent.ACTION_VIEW, android.net.Uri.parse(url))
                    .addFlags(android.content.Intent.FLAG_ACTIVITY_NEW_TASK),
            )
        }.onFailure { ctx.tip("无法打开浏览器") }
    }

    private fun showLicense() {
        shell.activity.let { activity ->
            com.tiantong.spark.app.ui.v2.comp.Sheet.open(activity, "许可与来源", "Apache-2.0") { body ->
                body.addView(
                    ctx.text(
                        "本模块以 Apache-2.0 发布，包含第三方代码（已修改）。部分抖音 IM 协议与工具命名参考 doumcp 项目（Apache-2.0）。许可全文见仓库根目录的 LICENSE。",
                        13f,
                        Tokens.INK,
                    ).apply { setLineSpacing(ctx.dpF(4f), 1f) },
                    ctx.lp(MATCH, WRAP, top = 8),
                )
            }
        }
    }

    private fun versionText(): String =
        runCatching {
            val info = ctx.packageManager.getPackageInfo(ctx.packageName, 0)
            "${info.versionName}（${info.versionCode}）"
        }.getOrDefault("未知")
}
