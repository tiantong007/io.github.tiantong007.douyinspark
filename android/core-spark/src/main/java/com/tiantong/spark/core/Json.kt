package com.tiantong.spark.core

import org.json.JSONObject
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

object Json {
    fun err(message: String): String = JSONObject().put("ok", false).put("error", message).toString()
}

object Time {
    fun fmt(seconds: Long): String = TimeFmt.fmt("yyyy-MM-dd HH:mm:ss", Date(seconds * 1000))
}

object TimeFmt {
    private val FORMATS: ThreadLocal<HashMap<String, SimpleDateFormat>> =
        ThreadLocal.withInitial { HashMap() }

    fun fmt(pattern: String, date: Date = Date(), locale: Locale = Locale.getDefault()): String {
        val cache = FORMATS.get()!!
        val key = pattern + "|" + locale
        return (cache[key] ?: SimpleDateFormat(pattern, locale).also { cache[key] = it }).format(date)
    }
}
