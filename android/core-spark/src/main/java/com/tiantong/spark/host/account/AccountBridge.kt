package com.tiantong.spark.host.account

import com.tiantong.spark.core.HostRuntime

object AccountBridge {
    private const val ACCOUNT_PROXY_SERVICE = "com.ss.android.ugc.aweme.account.AccountProxyService"

    fun getCurrentUserId(): String? =
        runCatching {
            val serviceClass = Class.forName(ACCOUNT_PROXY_SERVICE, false, HostRuntime.requireClassLoader())
            val userService = serviceClass.getDeclaredMethod("userService").invoke(null) ?: return@runCatching null
            userService.javaClass.getMethod("getCurUserId").invoke(userService) as? String
        }.getOrNull()
}
