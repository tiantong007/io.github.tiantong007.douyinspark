package com.tiantong.spark.tools.core

import android.content.Context
import io.fastkv.FastKV
import com.tiantong.spark.tools.BuildConfig

object ResolvedCache {
    private const val STORE_NAME = "doumcp_resolved"

    private fun kv(context: Context): FastKV = FastKV.Builder(context, STORE_NAME).build()

    fun save(
        context: Context,
        key: String,
        value: String,
    ) {
        kv(context).putString(key, value)
    }

    fun load(
        context: Context,
        key: String,
    ): String? = kv(context).getString(key, "")?.takeIf { it.isNotEmpty() }

    fun versionedKey(
        hostVersionCode: Long,
        feature: String,
    ): String = "m${BuildConfig.VERSION_NAME}/v$hostVersionCode/$feature"
}
