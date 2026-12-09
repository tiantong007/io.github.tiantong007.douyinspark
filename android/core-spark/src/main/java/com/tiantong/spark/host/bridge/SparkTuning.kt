package com.tiantong.spark.host.bridge

internal const val DEFAULT_LIMIT = 500

internal const val START_DELAY_MS = 5_000L

internal const val RETRY_DELAY_MS = 2_500L

internal const val MAX_ATTEMPTS = 22

internal const val WAKE_WAIT_MS = 2_000L

internal object ModuleIdentity {
    @Volatile
    var packageName: String = "io.github.tiantong007.douyinspark"
}

internal const val SNAPSHOT_PUSH_INTERVAL_MS = 60_000L

internal const val HOST_TOUCH_INTERVAL_MS = 15_000L

internal const val FOREGROUND_SCAN_INTERVAL_MS = 10_000L

internal const val FOREGROUND_SCAN_AFTER_AUTO_MS = 60_000L

internal const val ALARM_WINDOW_BEFORE_MS = 10L * 60 * 1000

internal const val CONV_STABLE_SAMPLE_MS = 1_500L

internal const val CONV_STABLE_BUDGET_MS = 20_000L
