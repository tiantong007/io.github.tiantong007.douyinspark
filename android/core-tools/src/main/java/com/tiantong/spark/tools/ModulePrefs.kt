package com.tiantong.spark.tools

import android.content.Context
import io.fastkv.FastKV

object ModulePrefs {
    private const val STORE_NAME = "doumcp_settings"

    private const val KEY_PORT = "server_port"
    private const val KEY_TOKEN = "auth_token"
    private const val KEY_ENABLED = "server_enabled"

    private const val DEFAULT_PORT = 19320

    private fun kv(context: Context): FastKV = FastKV.Builder(context, STORE_NAME).build()

    fun getPort(context: Context): Int = kv(context).getInt(KEY_PORT, DEFAULT_PORT)

    fun setPort(
        context: Context,
        port: Int,
    ) {
        kv(context).putInt(KEY_PORT, port)
    }

    fun getToken(context: Context): String = kv(context).getString(KEY_TOKEN, "") ?: ""

    fun setToken(
        context: Context,
        token: String,
    ) {
        kv(context).putString(KEY_TOKEN, token)
    }

    fun isEnabled(context: Context): Boolean = kv(context).getBoolean(KEY_ENABLED, true)

    fun setEnabled(
        context: Context,
        enabled: Boolean,
    ) {
        kv(context).putBoolean(KEY_ENABLED, enabled)
    }
}
