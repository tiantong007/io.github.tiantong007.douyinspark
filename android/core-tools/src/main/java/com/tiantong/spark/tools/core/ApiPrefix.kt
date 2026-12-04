package com.tiantong.spark.tools.core

import com.tiantong.spark.core.HostRuntime

object ApiPrefix {
    @Volatile
    private var prefix: String? = null

    fun get(): String {
        prefix?.let { return it }
        synchronized(this) {
            if (prefix == null) {
                val constantsClass = HostRuntime.hostClass("com.ss.android.constants.CommonConstants")
                prefix = constantsClass.getDeclaredField("API_URL_PREFIX_SI").get(null) as String
            }
            return prefix!!
        }
    }
}
