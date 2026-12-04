package com.tiantong.spark.core

import org.json.JSONObject
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

object Json {
    fun err(message: String): String = JSONObject().put("ok", false).put("error", message).toString()
}

object Time {
    fun fmt(seconds: Long): String =
        SimpleDateFormat("yyyy-MM-dd HH:mm:ss", Locale.getDefault()).format(Date(seconds * 1000))
}
