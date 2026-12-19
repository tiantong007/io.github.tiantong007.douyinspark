package com.tiantong.spark.tools.features.account.bridge

import com.tiantong.spark.core.Json
import com.tiantong.spark.core.HostRuntime
import com.tiantong.spark.tools.features.account.resolver.AccountResolver
import org.json.JSONArray
import org.json.JSONObject
import java.lang.reflect.InvocationTargetException
import java.lang.reflect.Modifier

object AccountToolBridge {
    private const val MULTI_ACCOUNTS_MANAGER = "com.ss.android.ugc.aweme.account.business.multiaccounts.MultiAccountsDataManager"
    private const val ACCOUNT_PROXY_SERVICE = "com.ss.android.ugc.aweme.account.AccountProxyService"

    fun getUserAccountsJson(): String {
        val managerClass = Class.forName(MULTI_ACCOUNTS_MANAGER, false, HostRuntime.requireClassLoader())

        val getAllAccounts =
            managerClass.declaredMethods.firstOrNull {
                it.parameterCount == 0 && it.returnType == List::class.java &&
                    Modifier.isStatic(it.modifiers) && it.name == "getAllAccounts"
            } ?: return Json.err("账号列表方法未找到")
        val uidList = getAllAccounts.invoke(null) as List<*>

        val currentUid = getCurrentUserId()
        val result = JSONArray()
        for (uidAny in uidList) {
            val uid = uidAny?.toString() ?: continue
            result.put(JSONObject().put("uid", uid).put("isCurrent", uid == currentUid))
        }
        return JSONObject().put("ok", true).put("accounts", result).toString()
    }

    fun getCurrentUserId(): String? {
        val serviceClass = Class.forName(ACCOUNT_PROXY_SERVICE, false, HostRuntime.requireClassLoader())
        val userService = serviceClass.getDeclaredMethod("userService")
        val userServiceInstance =
            userService.invoke(null)
                ?: return null
        return userServiceInstance.javaClass.getMethod("getCurUserId").invoke(userServiceInstance) as? String
    }

    fun isLoggedIn(): Boolean = !getCurrentUserId().isNullOrBlank()

    fun switchAccount(targetUid: String): String {
        val switchMethod =
            AccountResolver.resolveSwitchMethod()
                ?: return Json.err("切换方法定位失败（需更新 DexKit 特征）")

        return try {
            val serviceInstance = resolveUserServiceInstance()
            switchMethod.invoke(serviceInstance, null, targetUid)
            JSONObject().put("ok", true).put("targetUid", targetUid).toString()
        } catch (t: Throwable) {
            val cause = (t as? InvocationTargetException)?.targetException ?: t
            Json.err("切换账号失败: $cause")
        }
    }

    private fun resolveUserServiceInstance(): Any? {
        val serviceClass = Class.forName(ACCOUNT_PROXY_SERVICE, false, HostRuntime.requireClassLoader())
        return serviceClass.getDeclaredMethod("userService").invoke(null)
    }

    fun getSelfProfileJson(full: Boolean = false): String {
        val uid = getCurrentUserId() ?: return Json.err("未取得当前登录用户 ID")
        return ProfileBridge.getUserProfileJson(uid, full)
    }

}
