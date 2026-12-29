package com.tiantong.spark.app.ui.v2.screen

import com.tiantong.spark.app.alarm.WakeRunner
import com.tiantong.spark.app.alarm.RootShell
import com.tiantong.spark.app.alarm.WakeKind
import com.tiantong.spark.app.ui.v2.comp.note
import com.tiantong.spark.app.ui.v2.comp.settingRow
import com.tiantong.spark.app.ui.v2.comp.text
import com.tiantong.spark.app.ui.v2.comp.tip
import com.tiantong.spark.app.ui.v2.theme.Tokens

internal fun SettingsScreen.exactAlarmOk(): Boolean =
        if (android.os.Build.VERSION.SDK_INT >= 31) {
            (ctx.getSystemService(android.content.Context.ALARM_SERVICE) as android.app.AlarmManager).canScheduleExactAlarms()
        } else {
            true
        }

internal fun SettingsScreen.batteryOk(): Boolean =
        (ctx.getSystemService(android.content.Context.POWER_SERVICE) as android.os.PowerManager)
            .isIgnoringBatteryOptimizations(ctx.packageName)

internal fun SettingsScreen.miuiAutoStart(pkg: String): Boolean? {
        if (shell.state.config.launchMode == "preload") return null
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

internal fun SettingsScreen.testWake() {
    ctx.tip("正在检查模块连接与消息服务…")
    Thread({
        val text = runCatching { WakeRunner(ctx.applicationContext, WakeKind.TEST).execute() }
            .getOrElse { "测试失败，请查看运行日志" }
        shell.activity.runOnUiThread {
            if (!shell.activity.isDestroyed) {
                shell.state.reload()
                shell.rebuild()
                ctx.tip(text, true)
            }
        }
    }, "spark-wake-test").start()
}

internal fun SettingsScreen.alarmPermSummary(): String {
    val missing = ArrayList<String>()
    if (!exactAlarmOk()) missing.add("精确闹钟")
    if (!batteryOk()) missing.add("电池不限制")
    val own = miuiAutoStart(ctx.packageName)
    val host = miuiAutoStart(SettingsScreen.DOUYIN_PACKAGE)
    if (own == false) missing.add("本应用自启动")
    if (host == false) missing.add("抖音自启动")
    return when {
        missing.isNotEmpty() -> "还需：" + missing.joinToString("、")
        own == null || host == null -> "自启动待确认"
        else -> "已检查可检测项"
    }
}

internal fun SettingsScreen.openSys(intent: android.content.Intent) {
        runCatching { ctx.startActivity(intent.addFlags(android.content.Intent.FLAG_ACTIVITY_NEW_TASK)) }
    }

internal fun SettingsScreen.showAlarmPerm() {
        val selfPkg = "package:" + ctx.packageName
        val douyinPkg = "package:" + SettingsScreen.DOUYIN_PACKAGE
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
                    glyphColor = if (ok == true) Tokens.OK else Tokens.INK_DIM,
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
                "抖音自启动", "免 root 唤醒要靠系统把抖音进程拉起来", miuiAutoStart(SettingsScreen.DOUYIN_PACKAGE),
                android.content.Intent(android.provider.Settings.ACTION_APPLICATION_DETAILS_SETTINGS, android.net.Uri.parse(douyinPkg)),
            )
            rowPrem(
                "抖音省电策略", "设为「无限制」，否则拉起后可能被立刻冻结", null,
                android.content.Intent(android.provider.Settings.ACTION_APPLICATION_DETAILS_SETTINGS, android.net.Uri.parse(douyinPkg)),
                passive = "去设置",
            )
        }
    }
