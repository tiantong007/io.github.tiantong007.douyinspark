package com.tiantong.spark.tools.core

import org.json.JSONObject
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

object JsonOut {
    fun err(message: String): String = JSONObject().put("ok", false).put("error", message).toString()
}

object TimeOut {
    fun fmt(seconds: Long): String =
        SimpleDateFormat("yyyy-MM-dd HH:mm:ss", Locale.getDefault()).format(Date(seconds * 1000))
}
