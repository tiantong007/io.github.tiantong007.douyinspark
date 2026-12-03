package com.tiantong.spark.tools.core

object ApiPrefix {
    @Volatile
    private var prefix: String? = null

    fun get(): String {
        prefix?.let { return it }
        synchronized(this) {
            if (prefix == null) {
                val constantsClass = ToolHostRuntime.hostClass("com.ss.android.constants.CommonConstants")
                prefix = constantsClass.getDeclaredField("API_URL_PREFIX_SI").get(null) as String
            }
            return prefix!!
        }
    }
}
