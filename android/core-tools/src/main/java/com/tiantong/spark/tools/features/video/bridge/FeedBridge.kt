package com.tiantong.spark.tools.features.video.bridge

import android.app.Activity
import com.tiantong.spark.core.Reflect
import com.tiantong.spark.host.aweme.CurrentAwemeBridge
import com.tiantong.spark.tools.core.JsonOut
import org.json.JSONArray
import org.json.JSONObject

object FeedBridge {
    private const val AWEME_CLASS = "com.ss.android.ugc.aweme.feed.model.Aweme"

    fun currentJson(): String {
        val act = currentActivity() ?: return JsonOut.err("当前没有可读取的前台 Activity（请先打开信息流）")
        val fragments = collectFragments(act)
        if (fragments.isEmpty()) {
            return JsonOut.err("当前页面未取到 Fragment（activity=${act.javaClass.simpleName}）")
        }

        val candidates = ArrayList<Candidate>()
        val diag = JSONArray()
        for (f in fragments) {
            val aweme = findAwemeIn(f)
            diag.put(
                JSONObject()
                    .put("fragment", f.javaClass.name)
                    .put("resumed", fragBool(f, "isResumed"))
                    .put("visible", fragBool(f, "isVisible"))
                    .put("hidden", fragBool(f, "isHidden"))
                    .put("hasAweme", aweme != null),
            )
            if (aweme != null) candidates.add(Candidate(f, aweme))
        }

        if (candidates.isEmpty()) {
            return JSONObject()
                .put("ok", false)
                .put("error", "当前页面 Fragment 中都没有解析到作品对象（可能不在信息流，或宿主结构变化）")
                .put("activity", act.javaClass.name)
                .put("fragmentCount", fragments.size)
                .put("diag", diag)
                .toString()
        }

        val best =
            candidates.firstOrNull { fragBool(it.fragment, "isResumed") }
                ?: candidates.firstOrNull { fragBool(it.fragment, "isVisible") && !fragBool(it.fragment, "isHidden") }
                ?: candidates.first()

        val out = runCatching { CurrentAwemeBridge.summaryOf(best.aweme) }
            .getOrElse { return JsonOut.err("作品序列化失败：${it.message}") }
        out.put("source", "fragment")
        out.put("activity", act.javaClass.name)
        out.put("fragmentClass", best.fragment.javaClass.name)
        out.put("fragmentCount", fragments.size)
        out.put("candidateCount", candidates.size)
        val list = JSONArray()
        for (c in candidates) {
            list.put(
                JSONObject()
                    .put("fragment", c.fragment.javaClass.name)
                    .put("aid", Reflect.field(c.aweme, "aid")?.toString() ?: "")
                    .put("desc", Reflect.field(c.aweme, "desc")?.toString() ?: ""),
            )
        }
        out.put("candidates", list)
        out.put("diag", diag)
        return out.toString()
    }

    private class Candidate(val fragment: Any, val aweme: Any)

    private fun collectFragments(act: Activity): List<Any> {
        val out = ArrayList<Any>()
        val fm = supportFragmentManager(act) ?: return out
        addFragments(fm, out)
        return out
    }

    private fun supportFragmentManager(act: Activity): Any? =
        runCatching { act.javaClass.getMethod("getSupportFragmentManager").invoke(act) }.getOrNull()

    private fun addFragments(fm: Any, out: MutableList<Any>) {
        val list = runCatching { fm.javaClass.getMethod("getFragments").invoke(fm) as? List<*> }.getOrNull() ?: return
        for (f in list) {
            if (f == null) continue
            out.add(f)
            val child = runCatching { f.javaClass.getMethod("getChildFragmentManager").invoke(f) }.getOrNull()
            if (child != null) addFragments(child, out)
        }
    }

    private fun fragBool(f: Any, name: String): Boolean =
        runCatching { f.javaClass.getMethod(name).invoke(f) as? Boolean }.getOrNull() ?: false

    private fun findAwemeIn(holder: Any): Any? {
        directScan(holder)?.let { return it }
        var cls: Class<*>? = holder.javaClass
        while (cls != null && cls != Any::class.java) {
            for (f in cls.declaredFields) {
                if (f.type.isPrimitive) continue
                val tn = f.type.name
                if (tn.startsWith("android.") || tn.startsWith("java.") || tn.startsWith("kotlin.")) continue
                val lower = tn.lowercase()
                if (!lower.contains("aweme") && !lower.contains("feed")) continue
                val v = runCatching { f.isAccessible = true; f.get(holder) }.getOrNull() ?: continue
                if (isAwemeType(v) || looksLikeAweme(v)) return v
                directScan(v)?.let { return it }
            }
            cls = cls.superclass
        }
        return null
    }

    private fun directScan(holder: Any): Any? {
        var cls: Class<*>? = holder.javaClass
        while (cls != null && cls != Any::class.java) {
            for (f in cls.declaredFields) {
                if (f.type.isPrimitive) continue
                val v = runCatching { f.isAccessible = true; f.get(holder) }.getOrNull() ?: continue
                if (isAwemeType(v) || looksLikeAweme(v)) return v
            }
            cls = cls.superclass
        }
        return null
    }

    private fun isAwemeType(v: Any): Boolean {
        var c: Class<*>? = v.javaClass
        while (c != null) {
            if (c.name == AWEME_CLASS) return true
            c = c.superclass
        }
        return false
    }

    private fun looksLikeAweme(o: Any): Boolean =
        runCatching { Reflect.field(o, "author") }.getOrNull() != null &&
            (runCatching { Reflect.field(o, "aid") }.getOrNull() != null ||
                runCatching { Reflect.field(o, "awemeId") }.getOrNull() != null)

    private fun currentActivity(): Activity? =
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
