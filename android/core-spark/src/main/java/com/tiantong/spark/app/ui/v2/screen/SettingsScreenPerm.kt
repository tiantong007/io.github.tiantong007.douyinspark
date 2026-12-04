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

internal fun SettingsScreen.alarmPermSummary(): String {
        val missing = ArrayList<String>()
        if (!exactAlarmOk()) missing.add("精确闹钟")
        if (!batteryOk()) missing.add("电池不限制")
        if (miuiAutoStart(ctx.packageName) == false) missing.add("本应用自启动")
        if (shell.state.config.launchMode != "root" && miuiAutoStart(SettingsScreen.DOUYIN_PACKAGE) == false) {
            missing.add("抖音自启动")
        }
        return if (missing.isEmpty()) "已就绪" else "还需：" + missing.joinToString("、")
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
                "抖音自启动", "免 root 唤醒要靠系统把抖音进程拉起来", miuiAutoStart(SettingsScreen.DOUYIN_PACKAGE),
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
