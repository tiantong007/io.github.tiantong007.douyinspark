package com.tiantong.spark.host.bridge

/**
 * 自动续火花的各项超时与节奏常量。集中放在这里，调行为时不用在业务代码里翻常量。
 *
 * 只放纯常量，不放函数，避免这里再次堆出一堆未使用的 import。
 */

/** 一次会话扫描最多拉多少条（抖音列表通常几百条，500 足够覆盖）。 */
internal const val DEFAULT_LIMIT = 500

/** 打开抖音后稍等 IM 初始化；之后就靠探测（refreshSnapshot 成功即视为就绪）。 */
internal const val START_DELAY_MS = 5_000L

/** 探测间隔：取不到会话就等这么久再试，近似握手重试。 */
internal const val RETRY_DELAY_MS = 2_500L

/** 最多探测这么多次（约 5s + 22×2.5s ≈ 60s 封顶）。 */
internal const val MAX_ATTEMPTS = 22

/** 唤醒模块进程后等它就绪的时间。 */
internal const val WAKE_WAIT_MS = 2_000L

/** 模块 App 的 applicationId（广播 / Activity 跳转用）。 */
internal const val MODULE_PACKAGE = "io.github.tiantong007.douyinspark"

/** 快照推送的最小间隔。 */
internal const val SNAPSHOT_PUSH_INTERVAL_MS = 60_000L

/** 心跳刷新间隔：模块 App 用 hostAliveAt 判断抖音是否在运行。 */
internal const val HOST_TOUCH_INTERVAL_MS = 15_000L

/** 回前台扫描间隔：避免快速切换界面时重复扫描。 */
internal const val FOREGROUND_SCAN_INTERVAL_MS = 10_000L

/** 自动任务刚跑完的这段时间内，回前台不再重复扫描。 */
internal const val FOREGROUND_SCAN_AFTER_AUTO_MS = 60_000L

/** 闹钟点之前的检查提前量（之后的部分由 SparkConfig.checkWindowMinutes 决定）。 */
internal const val ALARM_WINDOW_BEFORE_MS = 10L * 60 * 1000
