package com.tiantong.spark.host.bridge

import com.tiantong.spark.core.TimeFmt
import java.util.Date
import java.util.Locale

internal fun dayKey(): String = dayKey(Date())

internal fun dayKey(at: Date): String = TimeFmt.fmt("yyyy-MM-dd", at, Locale.ROOT)

internal fun hhmm(at: Date): String = TimeFmt.fmt("HH:mm", at, Locale.ROOT)
