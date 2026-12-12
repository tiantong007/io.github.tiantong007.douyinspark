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

internal fun SettingsScreen.showTip(title: String, tip: String) {
        android.app.AlertDialog.Builder(ctx).setTitle(title).setMessage(tip)
            .setPositiveButton("知道了", null).show()
    }

internal fun SettingsScreen.formatClock(hour: Int, minute: Int): String =
        (if (hour < 10) "0$hour" else "$hour") + ":" + (if (minute < 10) "0$minute" else "$minute")

internal fun SettingsScreen.pickTime() {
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

internal fun SettingsScreen.afterRunLabel(action: String): String = when (action) {
        "kill" -> "关闭抖音"
        "keep" -> "留在抖音"
        else -> "回到原应用"
    }

internal fun SettingsScreen.launchModeLabel(mode: String): String = when (mode) {
        "root" -> "仅 root"
        "preload" -> "仅免 root"
        else -> "自动"
    }

internal fun SettingsScreen.launchModeSub(mode: String): String = when (mode) {
        "root" -> "先试预载，失败才用 su"
        "preload" -> "只走抖音 provider，不用 su"
        else -> "先试预载，失败回退 root / 免 root"
    }

internal fun SettingsScreen.showLaunchModeDialog() {
        val labels = arrayOf(
            "自动\n先试 provider 预载，失败回退 root / 免 root",
            "仅 root\n先试 provider 预载，失败才用 su，未授权即失败",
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

internal fun SettingsScreen.showAfterRunDialog() {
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

internal fun SettingsScreen.pickRetryTime() {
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

internal fun SettingsScreen.editInt(title: String, cur: Int, lo: Int, hi: Int, onSet: (Int) -> Unit) {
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

internal fun SettingsScreen.updRules(block: (RenewRules) -> RenewRules) {
        shell.state.update { it.copy(renewRules = block(it.renewRules)) }
        shell.rebuild()
    }

internal fun SettingsScreen.formatWindow(start: Int, end: Int): String =
        if (start < 0 || end < 0 || (start == 0 && end == 0)) {
            "全天"
        } else {
            formatClock(start / 60, start % 60) + " – " + formatClock(end / 60, end % 60)
        }

internal fun SettingsScreen.confirmResetRules() {
        android.app.AlertDialog.Builder(ctx)
            .setTitle("恢复默认规则")
            .setMessage("恢复为：续待发、续待重燃、群聊参与、不限天数、全天发送。")
            .setNegativeButton("取消", null)
            .setPositiveButton("恢复") { _, _ ->
                updRules { RenewRules() }
            }
            .show()
    }

internal fun SettingsScreen.applyWindow(start: Int, end: Int) {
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

internal fun SettingsScreen.pickRenewWindow() {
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
