package com.tiantong.spark.host.bridge

import android.content.Context

internal const val DEFAULT_LIMIT = 500

internal const val START_DELAY_MS = 5_000L

internal const val RETRY_DELAY_MS = 2_500L

internal const val MAX_ATTEMPTS = 22

internal const val WAKE_WAIT_MS = 2_000L

private const val MODULE_PKG_PREFIX = "io.github.tiantong007."

private const val FALLBACK_DISPLAY_NAME = "续火花模块"

internal object ModuleIdentity {
    @Volatile
    var packageName: String = "io.github.tiantong007.douyinspark"

    fun displayName(context: Context): String {
        val pm = context.packageManager
        val pkg =
            if (context.packageName.startsWith(MODULE_PKG_PREFIX)) context.packageName
            else packageName
        return runCatching { pm.getApplicationLabel(pm.getApplicationInfo(pkg, 0)).toString() }
            .getOrDefault(FALLBACK_DISPLAY_NAME)
    }
}

internal const val SNAPSHOT_PUSH_INTERVAL_MS = 60_000L

internal const val HOST_TOUCH_INTERVAL_MS = 15_000L

internal const val FOREGROUND_SCAN_INTERVAL_MS = 10_000L

internal const val FOREGROUND_SCAN_AFTER_AUTO_MS = 60_000L

internal const val ALARM_WINDOW_BEFORE_MS = 10L * 60 * 1000

internal const val CONV_STABLE_SAMPLE_MS = 1_500L

internal const val CONV_STABLE_BUDGET_MS = 20_000L

internal const val CONV_STABLE_REFRESH_BUDGET_MS = 6_000L
