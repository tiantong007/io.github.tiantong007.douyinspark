package com.tiantong.spark.host.account

import com.tiantong.spark.core.HostRuntime

object AccountBridge {
    private const val ACCOUNT_PROXY = "com.ss.android.ugc.aweme.account.AccountProxyService"

    fun getCurrentUserId(): String? {
        val loader = HostRuntime.requireClassLoader()
        return try {
            val proxy = Class.forName(ACCOUNT_PROXY, false, loader)
            val service = proxy.getDeclaredMethod("userService").invoke(null) ?: return null
            service.javaClass.getMethod("getCurUserId").invoke(service) as? String
        } catch (t: Throwable) {
            null
        }
    }
}
