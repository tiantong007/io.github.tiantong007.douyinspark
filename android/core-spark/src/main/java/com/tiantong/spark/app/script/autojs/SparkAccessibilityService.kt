package com.tiantong.spark.app.script.autojs

import android.accessibilityservice.AccessibilityService
import android.view.accessibility.AccessibilityEvent

/**
 * 脚本用的无障碍服务。
 *
 * 只做一件事：把「当前服务实例」暴露给 [AutoJsApi]，让 Rhino 里的
 * `auto.service` / `auto.root` / `click(x,y)` / `swipe(...)` 有落地对象。
 *
 * 事件回调全部空实现——dy.js 不订阅事件，只在需要时主动拉根节点。
 */
class SparkAccessibilityService : AccessibilityService() {

    override fun onServiceConnected() {
        super.onServiceConnected()
        INSTANCE = this
    }

    override fun onAccessibilityEvent(event: AccessibilityEvent?) = Unit

    override fun onInterrupt() = Unit

    override fun onUnbind(intent: android.content.Intent?): Boolean {
        if (INSTANCE === this) INSTANCE = null
        return super.onUnbind(intent)
    }

    override fun onDestroy() {
        if (INSTANCE === this) INSTANCE = null
        super.onDestroy()
    }

    companion object {
        @Volatile
        var INSTANCE: SparkAccessibilityService? = null
            private set
    }
}
