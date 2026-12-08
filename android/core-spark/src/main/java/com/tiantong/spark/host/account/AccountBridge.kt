package com.tiantong.spark.host.account

import com.tiantong.spark.core.HostRuntime

object AccountBridge {
    private const val PROXY_CLASS = "com.ss.android.ugc.aweme.account.AccountProxyService"

    fun getCurrentUserId(): String? = try {
        val loader = HostRuntime.requireClassLoader()
        val proxy = Class.forName(PROXY_CLASS, false, loader)
        val service = proxy.getDeclaredMethod("userService").invoke(null)
        service?.javaClass?.getMethod("getCurUserId")?.invoke(service) as? String
    } catch (t: Throwable) {
        null
    }
}
