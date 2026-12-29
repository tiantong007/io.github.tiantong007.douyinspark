package com.tiantong.spark.app.ui.v2.screen

import android.view.Gravity
import com.tiantong.spark.app.ui.v2.comp.pick
import com.tiantong.spark.app.ui.v2.comp.tip
import android.widget.LinearLayout
import com.tiantong.spark.app.alarm.DailyAlarm
import com.tiantong.spark.app.ui.v2.comp.MATCH
import com.tiantong.spark.app.ui.v2.comp.WRAP
import com.tiantong.spark.app.ui.v2.comp.SettingTitle
import com.tiantong.spark.app.ui.v2.comp.column
import com.tiantong.spark.app.ui.v2.comp.divider
import com.tiantong.spark.app.ui.v2.comp.dp
import com.tiantong.spark.app.ui.v2.comp.lp
import com.tiantong.spark.app.ui.v2.comp.row
import com.tiantong.spark.app.ui.v2.comp.settingRow
import com.tiantong.spark.app.ui.v2.comp.text
import com.tiantong.spark.app.ui.v2.comp.textAction
import com.tiantong.spark.app.ui.v2.comp.toggleRow
import com.tiantong.spark.app.ui.v2.nav.Page
import com.tiantong.spark.app.ui.v2.theme.Tokens

internal fun SettingsScreen.addWakeRows(root: LinearLayout) {
    val config = shell.state.config
    val on = config.alarmHour in 0..23
    with(root) {
        addView(ctx.toggleRow("定时唤醒", "每天按设定时间检查", on, enabled = config.enabled) { value ->
            val saved = shell.state.update {
                it.copy(alarmHour = if (value) it.alarmHour.coerceAtLeast(0) else -1,
                    alarmMinute = if (value && it.alarmHour < 0) 0 else it.alarmMinute,
                    alarmAsked = true, retryPending = false)
            }
            if (!saved) {
                ctx.tip("定时设置保存失败")
            } else {
                DailyAlarm.sync(ctx, shell.state.config)
                if (value) showAlarmPerm()
            }
            shell.rebuild()
        })
        val enabled = config.enabled && on
        addView(ctx.divider())
        addView(ctx.settingRow(0, "唤醒时间", "", if (on) formatClock(config.alarmHour, config.alarmMinute) else "未设置",
            enabled = enabled, onClick = { pickTime() }))
        addView(ctx.divider())
        addView(ctx.settingRow(0, "启动方式", launchModeSub(config.launchMode), launchModeLabel(config.launchMode),
            enabled = enabled, onClick = { showLaunchModeDialog() }))
        addView(ctx.divider())
        addView(ctx.settingRow(0, "检查时机", "定时唤醒照常执行", if (config.checkAtAlarmOnly) "仅定时时段" else "每次打开",
            enabled = enabled, onClick = {
                shell.activity.pick("检查时机", listOf("每次打开抖音时检查", "仅在定时时段检查"),
                    if (config.checkAtAlarmOnly) 1 else 0) { which ->
                    shell.state.update { it.copy(checkAtAlarmOnly = which == 1) }
                    shell.rebuild()
                }
            }))
        if (enabled && config.checkAtAlarmOnly) {
            addView(ctx.divider())
            addView(ctx.settingRow(0, "检查范围", "从唤醒前 10 分钟开始，设置结束时间", "延后 ${config.checkWindowMinutes} 分钟",
                indent = 14, onClick = {
                    editInt("唤醒后允许检查的分钟数", config.checkWindowMinutes, 1, 720) { value ->
                        shell.state.update { it.copy(checkWindowMinutes = value) }
                    }
                }))
        }
    }
}

internal fun SettingsScreen.addWakeAdvancedRows(root: LinearLayout) {
    with(root) {
        addView(ctx.settingRow(0, "唤醒权限", alarmPermSummary(), "查看", onClick = { showAlarmPerm() }))
        addView(ctx.divider())
        addView(ctx.settingRow(0, "唤醒诊断", wakeSummary(), "查看", onClick = { showWakeLog() }))
    }
}

internal fun SettingsScreen.addRuleRows(root: LinearLayout) {
    val config = shell.state.config
    val autoOn = config.enabled
    val rules = config.renewRules
    with(root) {
        addView(
            ctx.row().apply {
                tag = SettingTitle("规则状态")
                if (!autoOn) alpha = 0.38f
                gravity = Gravity.CENTER_VERTICAL
                setPadding(0, ctx.dp(11), ctx.dp(4), ctx.dp(11))
                addView(
                    ctx.column().apply {
                        addView(ctx.text("规则状态", 14f, Tokens.INK, bold = true))
                        addView(ctx.text("恢复默认不会改变固定名单", 11.5f, Tokens.INK_DIM), ctx.lp(MATCH, WRAP, top = 3))
                    },
                    ctx.lp(0, WRAP, 1f),
                )
                if (rules.isDefault) {
                    addView(ctx.text("默认", Tokens.T_SUB, Tokens.INK_DIM))
                } else {
                    addView(ctx.textAction("恢复默认", Tokens.ACCENT) { if (autoOn) confirmResetRules() })
                }
            },
        )
        addView(ctx.divider())
        addView(
            ctx.toggleRow("续「待发」", "今天还没互动、火苗变灰", rules.renewState2, enabled = autoOn) { on ->
                updRules { it.copy(renewState2 = on) }
            },
        )
        addView(ctx.divider())
        addView(
            ctx.toggleRow("续「待重燃」", "火苗已断、显示 N 天后消失，窗口内连续互发可救回", rules.renewState3, enabled = autoOn) { on ->
                updRules { it.copy(renewState3 = on) }
            },
        )
        addView(ctx.divider())
        addView(
            ctx.settingRow(
                0, "待重燃门槛", "只救火花天数 ≥ 这个值的待重燃会话，0 = 不限",
                if (rules.state3MinDays <= 0) "不限" else "≥ ${rules.state3MinDays} 天",
                enabled = autoOn && rules.renewState3,

                onClick = { editInt("待重燃门槛（0 = 不限）", rules.state3MinDays, 0, 9999) { v -> updRules { it.copy(state3MinDays = v) } } },
            ),
        )
        addView(ctx.divider())
        addView(
            ctx.settingRow(
                0, "火花最少天数", "只续火花天数 ≥ 这个值的会话，0 = 不限；对待重燃再叠加「待重燃门槛」",
                if (rules.minDays <= 0) "不限" else "≥ ${rules.minDays} 天",
                enabled = autoOn,
                onClick = { editInt("火花最少天数（0 = 不限）", rules.minDays, 0, 9999) { v -> updRules { it.copy(minDays = v) } } },
            ),
        )
        addView(ctx.divider())
        addView(
            ctx.toggleRow("群聊续火花", "群聊也参与自动续火花；关掉后群聊只能手动或固定发", !rules.skipGroups, enabled = autoOn) { on ->
                updRules { it.copy(skipGroups = !on) }
            },
        )
        addView(ctx.divider())
        addView(
            ctx.settingRow(
                0, "允许发送时段", "只在这个时间段里自动续火花，默认全天",
                formatWindow(rules.windowStart, rules.windowEnd),
                enabled = autoOn,
                onClick = { pickRenewWindow() },
            ),
        )
    }
}

internal fun SettingsScreen.addRuleAdvancedRows(root: LinearLayout) {
    val config = shell.state.config
    val autoOn = config.enabled
    val rules = config.renewRules
    with(root) {
        addView(
            ctx.settingRow(
                0, "会话间随机间隔", "不同会话之间随机等待；0–0 秒 = 关闭",
                if (rules.sendGapMinSec <= 0 && rules.sendGapMaxSec <= 0) {
                    "关闭"
                } else {
                    "${rules.sendGapMinSec}–${rules.sendGapMaxSec} 秒"
                },
                enabled = autoOn,
                onClick = {
                    editInt("发送间隔下限（秒）", rules.sendGapMinSec, 0, 120) { min ->
                        editInt("发送间隔上限（秒）", rules.sendGapMaxSec.coerceAtLeast(min), 0, 120) { max ->
                            updRules { it.copy(sendGapMinSec = min, sendGapMaxSec = max.coerceAtLeast(min)) }
                        }
                    }
                },
            ),
        )
        addView(ctx.divider())
        addView(
            ctx.settingRow(
                0, "连续失败上限", "连续发送失败达到这个数就中止本轮；0 = 不中止",
                if (rules.maxConsecutiveFailures <= 0) "不中止" else "${rules.maxConsecutiveFailures} 次",
                enabled = autoOn,
                onClick = {
                    editInt("连续失败几次中止本轮（0 = 不中止）", rules.maxConsecutiveFailures, 0, 20) { v ->
                        updRules { it.copy(maxConsecutiveFailures = v) }
                    }
                },
            ),
        )
        addView(ctx.divider())
        addView(
            ctx.settingRow(
                0, "单条发送超时", "等待抖音发送回调的最长时间",
                "${rules.sendTimeoutSec} 秒",
                enabled = autoOn,
                onClick = {
                    editInt("单条发送超时（秒）", rules.sendTimeoutSec, 3, 120) { v ->
                        updRules { it.copy(sendTimeoutSec = v) }
                    }
                },
            ),
        )
    }
}

internal fun SettingsScreen.addRetryRows(root: LinearLayout) {
    val config = shell.state.config
    with(root) {
        addView(
            ctx.toggleRow("补发", "对今天还没点亮的会话隔一段再发同一条，直到点亮或用完轮数", config.retryEnabled) { on ->
                if (shell.state.update { it.copy(retryEnabled = on, retryPending = false, retryRound = 0) }) {
                    DailyAlarm.sync(ctx, shell.state.config)
                }
                shell.rebuild()
            },
        )
        addView(ctx.divider())
        addView(
            ctx.settingRow(
                0, "开始补发时间", "从几点起允许补发；之前不补；也必须在允许发送时段内",
                if (config.retryStartHour >= 0) formatClock(config.retryStartHour, config.retryStartMinute) else "不限（到点就补）",
                enabled = config.retryEnabled,
                onClick = { pickRetryTime() },
            ),
        )
        addView(ctx.divider())
        addView(
            ctx.settingRow(
                0, "每次发几条", "同一个会话一次连发几条相同文案",
                "${config.retryRepeatCount} 条",
                enabled = config.retryEnabled,
                onClick = { editInt("每次发几条", config.retryRepeatCount, 1, 20) { v -> shell.state.update { it.copy(retryRepeatCount = v) } } },
            ),
        )
        addView(ctx.divider())
        addView(
            ctx.settingRow(
                0, "两轮补发间隔", "同一个会话两轮补发之间隔几分钟（系统最小约 15 分钟）",
                "${config.retryIntervalMin} 分钟",
                enabled = config.retryEnabled,
                onClick = { editInt("两轮补发间隔（分钟）", config.retryIntervalMin, 1, 1440) { v -> shell.state.update { it.copy(retryIntervalMin = v) } } },
            ),
        )
        addView(ctx.divider())
        addView(
            ctx.settingRow(
                0, "最多补发轮数", "每天最多补发几轮，用完就停",
                "${config.retryMaxRounds} 轮",
                enabled = config.retryEnabled,
                onClick = { editInt("最多补发轮数", config.retryMaxRounds, 0, 20) { v -> shell.state.update { it.copy(retryMaxRounds = v) } } },
            ),
        )
    }
}

internal fun SettingsScreen.addFinishRows(root: LinearLayout) {
    val config = shell.state.config
    with(root) {
        addView(
            ctx.settingRow(
                0, "任务完成后",
                "仅处理本次打开的抖音，解锁后不干预",
                afterRunLabel(config.afterRunAction), onClick = { showAfterRunDialog() },
            ),
        )
        addView(ctx.divider())
        addView(
            ctx.toggleRow("智能静音", "仅锁屏重启时暂时关闭媒体声音", config.muteDuringRun) { on ->
                shell.state.update { it.copy(muteDuringRun = on) }
            },
        )
    }
}

internal fun SettingsScreen.addRelationRows(root: LinearLayout) {
    val config = shell.state.config
    with(root) {
        addView(
            ctx.toggleRow("每日关系快照", "开启后每次打开抖音顺便采集一次，当天只采一次", config.relationSnapshotEnabled) { on ->
                shell.state.update { it.copy(relationSnapshotEnabled = on) }
                shell.rebuild()
            },
        )
        addView(ctx.divider())
        addView(
            ctx.settingRow(
                0, "关系变化", "查看最近一次采集的新增关注 / 取关 / 新粉 / 掉粉", "查看", onClick = { shell.go(Page.RELATION) },
            ),
        )
        addView(ctx.divider())
        addView(
            ctx.settingRow(
                0, "媒体明细", "查看/复制当前作品的视频、音频、封面链接，并管理采集记录", "查看", onClick = { shell.go(Page.MEDIA) },
            ),
        )
    }
}
