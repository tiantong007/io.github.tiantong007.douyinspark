package com.tiantong.spark.app.ui.v2.screen

import android.view.Gravity
import android.view.View
import android.widget.EditText
import com.tiantong.spark.app.alarm.DailyAlarm
import com.tiantong.spark.app.config.RenewRules
import com.tiantong.spark.app.ui.v2.comp.*
import com.tiantong.spark.app.ui.v2.theme.Tokens

internal fun SettingsScreen.showTip(title: String, tip: String) {
    Sheet.open(shell.activity, title) { body ->
        body.addView(ctx.note(tip, Tokens.INFO, Tokens.INFO_SOFT))
    }.footerButton("知道了") { it.dismiss() }
}

internal fun SettingsScreen.formatClock(hour: Int, minute: Int): String =
        (if (hour < 10) "0$hour" else "$hour") + ":" + (if (minute < 10) "0$minute" else "$minute")

private fun SettingsScreen.clockSheet(
    title: String, hour: Int, minute: Int,
    unlimited: (() -> Unit)? = null,
    onSave: (Int, Int) -> Unit,
) {
    val fields = ctx.row()
    fun unit(name: String, initial: Int, limit: Int): EditText {
        fun digits(value: Int) = value.toString().padStart(2, '0')
        val input = ctx.field(name, digits(initial), numeric = true).apply {
            contentDescription = name
            filters = arrayOf(android.text.InputFilter.LengthFilter(2))
            setSingleLine()
            setSelectAllOnFocus(true)
            gravity = Gravity.CENTER
            textSize = 25f
        }
        fun step(delta: Int) {
            val value = input.text.toString().toIntOrNull() ?: initial
            input.setText(digits(Math.floorMod(value + delta, limit)))
            input.selectAll()
        }
        fields.addView(ctx.column().apply {
            addView(ctx.ghostButton("＋") { step(1) }.apply { contentDescription = "增加$name" }, ctx.lp(MATCH, 44))
            addView(input, ctx.lp(MATCH, WRAP, top = 6, bottom = 6))
            addView(ctx.ghostButton("−") { step(-1) }.apply { contentDescription = "减少$name" }, ctx.lp(MATCH, 44))
        }, ctx.lp(0, WRAP, 1f))
        return input
    }
    val hours = unit("小时", hour, 24)
    fields.addView(ctx.text(":", 24f, Tokens.INK, true).apply { gravity = Gravity.CENTER }, ctx.lp(30, WRAP))
    val minutes = unit("分钟", minute, 60)
    val warning = ctx.text("请填写 00–23 时和 00–59 分", 12f, Tokens.DANGER).apply { visibility = View.GONE }
    val sheet = Sheet.open(shell.activity, title, "24 小时制，可直接输入时、分") { body ->
        body.addView(fields, ctx.lp(MATCH, WRAP, top = 6))
        body.addView(warning, ctx.lp(MATCH, WRAP, top = 8))
    }
    sheet.footerButton("取消", false) { it.dismiss() }
    if (unlimited != null) sheet.footerButton("不限", false) { it.dismiss(); unlimited() }
    sheet.footerButton("确定") {
        val h = hours.text.toString().toIntOrNull() ?: -1
        val m = minutes.text.toString().toIntOrNull() ?: -1
        if (h !in 0..23 || m !in 0..59) {
            warning.visibility = View.VISIBLE
            (if (h !in 0..23) hours else minutes).requestFocus()
        } else {
            it.dismiss()
            onSave(h, m)
        }
    }
}

internal fun SettingsScreen.pickTime() {
    val config = shell.state.config
    clockSheet("唤醒时间", config.alarmHour.coerceAtLeast(0), if (config.alarmHour < 0) 0 else config.alarmMinute) { h, m ->
        if (!shell.state.update { it.copy(alarmHour = h, alarmMinute = m, alarmAsked = true) }) {
            ctx.tip("唤醒时间保存失败")
            return@clockSheet
        }
        DailyAlarm.sync(ctx, shell.state.config)
        shell.rebuild()
        ctx.tip("已设为 ${formatClock(h, m)}")
    }
}

internal fun SettingsScreen.afterRunLabel(action: String): String = when (action) {
    "kill" -> "关闭抖音"
    "keep" -> "保持运行"
    else -> "智能恢复"
}

internal fun SettingsScreen.launchModeLabel(mode: String): String = when (mode) {
    "root" -> "仅 Root（原设置）"
    "enhanced" -> "Root 增强"
    "preload" -> "仅静默"
    else -> "智能启动"
}

internal fun SettingsScreen.launchModeSub(mode: String): String = when (mode) {
    "root" -> "需 Root 授权，优先静默，锁屏失效再重启"
    "enhanced" -> "锁屏无响应时优先重启，解锁后不抢前台"
    "preload" -> "不用 Root，不打开界面"
    else -> "锁屏优先完成，使用手机时减少打扰"
}

internal fun SettingsScreen.showLaunchModeDialog() {
    val current = shell.state.config.launchMode
    val keys = listOf("auto", "enhanced", "preload") + listOfNotNull(current.takeIf { it == "root" })
    shell.activity.pick("启动方式", keys.map { launchModeLabel(it) + "\n" + launchModeSub(it) },
        keys.indexOf(current).coerceAtLeast(0)) { which ->
        if (!shell.state.update { it.copy(launchMode = keys[which]) }) ctx.tip("保存失败")
        shell.rebuild()
    }
}

internal fun SettingsScreen.showAfterRunDialog() {
    val labels = listOf(
        "智能恢复（推荐）\n只关闭本次锁屏重启的抖音，静默运行时保持原状",
        "关闭抖音\n仅在锁屏且确认由本次任务打开时关闭",
        "保持运行\n完成后不主动关闭抖音",
    )
    val keys = listOf("restore", "kill", "keep")
    shell.activity.pick("任务完成后", labels, keys.indexOf(shell.state.config.afterRunAction).coerceAtLeast(0)) { which ->
        shell.state.update { it.copy(afterRunAction = keys[which]) }
        shell.rebuild()
    }
}

internal fun SettingsScreen.pickRetryTime() {
    val c = shell.state.config
    val h = if (c.retryStartHour < 0) 22 else c.retryStartHour
    val m = if (c.retryStartHour < 0) 0 else c.retryStartMinute
    clockSheet("开始补发时间", h, m, unlimited = {
        shell.state.update { it.copy(retryStartHour = -1) }
        shell.rebuild()
        ctx.tip("不限起始时间，到点就补")
    }) { hh, mm ->
        shell.state.update { it.copy(retryStartHour = hh, retryStartMinute = mm) }
        shell.rebuild()
        ctx.tip("从 ${formatClock(hh, mm)} 起补发")
    }
}

internal fun SettingsScreen.editInt(title: String, cur: Int, lo: Int, hi: Int, onSet: (Int) -> Unit) {
    val range = "请输入 $lo 到 $hi 之间的整数"
    shell.activity.prompt(title, range, cur.toString(), numeric = true, validate = {
        if (it.toIntOrNull()?.let { n -> n in lo..hi } == true) null else range
    }) { value ->
        onSet(value.toInt())
        shell.rebuild()
    }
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
    shell.activity.confirm("恢复默认规则", "将恢复续待发、续待重燃、群聊参与、不限天数和全天发送。", "恢复", danger = true) {
        updRules { RenewRules() }
    }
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
            shell.activity.confirm("发送时段和定时任务冲突", "$why\n发送时段是 ${formatWindow(start, end)}。", "仍然保存") { save() }
        } else {
            save()
        }
    }

internal fun SettingsScreen.pickRenewWindow() {
    val rules = shell.state.config.renewRules
    val start = rules.windowStart.takeIf { it >= 0 } ?: 8 * 60
    val end = rules.windowEnd.takeIf { it >= 0 } ?: 23 * 60 + 59
    fun unlimited() {
        updRules { it.copy(windowStart = -1, windowEnd = -1) }
        ctx.tip("发送时段不限（全天）")
    }
    clockSheet("开始时间", start / 60, start % 60, ::unlimited) { h, m ->
        clockSheet("结束时间", end / 60, end % 60, ::unlimited) { eh, em ->
            applyWindow(h * 60 + m, eh * 60 + em)
        }
    }
}
