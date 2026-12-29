package com.tiantong.spark.tools.core

import android.app.Activity

internal object ForegroundActivity {
    fun current(): Activity? =
        runCatching {
            val atCls = Class.forName("android.app.ActivityThread")
            val at = atCls.getDeclaredMethod("currentActivityThread").apply { isAccessible = true }.invoke(null) ?: return null
            val f = atCls.getDeclaredField("mActivities").apply { isAccessible = true }
            val map = f.get(at) as? Map<*, *> ?: return null
            var fallback: Activity? = null
            for (rec in map.values) {
                if (rec == null) continue
                val af = rec.javaClass.getDeclaredField("activity").apply { isAccessible = true }
                val a = af.get(rec) as? Activity ?: continue
                if (a.isFinishing || a.window == null) continue
                val pausedF = runCatching { rec.javaClass.getDeclaredField("paused").apply { isAccessible = true } }.getOrNull()
                val paused = (pausedF?.get(rec) as? Boolean) ?: false
                if (!paused) return a
                if (fallback == null) fallback = a
            }
            fallback
        }.getOrNull()
}
