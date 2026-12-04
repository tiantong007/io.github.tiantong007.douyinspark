package com.tiantong.spark.tools.core

import android.app.Activity
import android.view.View
import android.view.ViewGroup
import com.tiantong.spark.core.Reflect
import org.json.JSONArray
import org.json.JSONObject

object UiListBridge {
    private val KEY_FIELDS =
        listOf(
            "uid", "secUid", "sec_uid", "nickname", "remarkName", "remark_name",
            "uniqueId", "unique_id", "shortId", "followStatus", "followerStatus",
            "awemeId", "aid", "desc", "createTime", "userDigg", "awemeType",
        )

    private val LIST_FIELDS = listOf("mItems", "items", "data", "mData", "mList", "mObjects", "mDataSet")

    @Volatile
    private var lastDiag: String = ""

    fun dumpCurrentList(all: Boolean = false, limit: Int = 200): String {
        val act = currentActivity() ?: return JsonOut.err("当前没有可读取的前台 Activity（请先打开目标页面）")
        val root = act.window?.decorView ?: act.findViewById(android.R.id.content)
        if (root == null) return JsonOut.err("拿不到页面根视图（${act.javaClass.simpleName}）")

        val stats = intArrayOf(0, 0)
        val rv = findRecyclerView(root, stats)
        if (rv == null) {
            val kids = (root as? ViewGroup)?.childCount ?: -1
            return JsonOut.err(
                "未找到可读列表（activity=${act.javaClass.simpleName}, root=${root.javaClass.simpleName}, " +
                    "childCount=$kids, 遍历节点=${stats[0]}, RecyclerView候选=${stats[1]}）",
            )
        }

        val adapter =
            runCatching { rv.javaClass.getMethod("getAdapter").invoke(rv) }.getOrNull()
                ?: return JsonOut.err("列表未绑定数据（activity=${act.javaClass.simpleName}）")
        val raw =
            if (all) collectAll(rv, adapter, limit) else extractItems(adapter, rv)
                ?: return JsonOut.err(
                    "无法从适配器读取数据（${adapter.javaClass.name}）；" +
                        "集合字段=${describeCollections(adapter)}；${describeViewModel(adapter)}",
                )

        val items = flatten(raw)
        val arr = JSONArray()
        var n = 0
        for (o in items) {
            if (n >= limit) break
            arr.put(itemJson(o))
            n++
        }
        return JSONObject()
            .put("ok", true)
            .put("activity", act.javaClass.name)
            .put("adapter", adapter.javaClass.name)
            .put("count", n)
            .put("total", items.size)
            .put("diag", lastDiag)
            .put("items", arr)
            .toString()
    }

    private fun flatten(raw: List<*>): List<Any> {
        val out = ArrayList<Any>()
        for (o in raw) {
            if (o == null) continue
            val self =
                runCatching { Reflect.field(o, "uid") }.getOrNull() != null ||
                    runCatching { Reflect.field(o, "nickname") }.getOrNull() != null ||
                    runCatching { Reflect.field(o, "user") }.getOrNull() != null
            if (self) {
                out.add(o)
                continue
            }
            val inner = bestListFrom(o)
            if (inner != null) out.addAll(inner.filterNotNull()) else out.add(o)
        }
        return out
    }

    private fun bestListFrom(holder: Any): List<*>? {
        val found = ArrayList<List<*>>()
        collectLists(holder, 0, HashSet(), found)
        var best: List<*>? = null
        for (l in found) {
            val head = l.firstOrNull() ?: continue
            if (!hasIdentity(head)) continue
            if (best == null || l.size > best!!.size) best = l
        }
        return best
    }

    private fun collectLists(
        o: Any?,
        depth: Int,
        seen: MutableSet<Int>,
        out: MutableList<List<*>>,
    ) {
        if (o == null || depth > 2) return
        if (o is String || o.javaClass.isArray || o.javaClass.isPrimitive) return
        if (!seen.add(System.identityHashCode(o))) return
        var cls: Class<*>? = o.javaClass
        while (cls != null && cls != Any::class.java) {
            for (f in cls.declaredFields) {
                if (f.type.isPrimitive) continue
                val v = runCatching { f.isAccessible = true; f.get(o) }.getOrNull() ?: continue
                val l = if (v is List<*>) v else liveValue(v)
                if (l != null && l.isNotEmpty()) out.add(l) else if (v !is List<*>) collectLists(v, depth + 1, seen, out)
            }
            cls = cls.superclass
        }
    }

    private fun liveValue(v: Any?): List<*>? {
        if (v == null || !v.javaClass.name.contains("LiveData")) return null
        val raw =
            runCatching { v.javaClass.getMethod("getValue").apply { isAccessible = true }.invoke(v) }.getOrNull()
                ?: return null
        if (raw is List<*>) return raw
        if (raw is Map<*, *>) {
            var best: List<*>? = null
            for (x in raw.values) {
                if (x is List<*> && x.isNotEmpty() && (best == null || x.size > best!!.size)) best = x
            }
            return best
        }
        return null
    }

    private fun viewModelOf(adapter: Any): Any? =
        runCatching {
            adapter.javaClass.methods.firstOrNull {
                it.parameterCount == 0 && it.returnType.name.endsWith("ViewModel")
            }?.apply { isAccessible = true }?.invoke(adapter)
        }.getOrNull()

    private fun describeCollections(adapter: Any): String {
        val parts = ArrayList<String>()
        var cls: Class<*>? = adapter.javaClass
        while (cls != null && cls != Any::class.java) {
            for (f in cls.declaredFields) {
                if (!Collection::class.java.isAssignableFrom(f.type)) continue
                val size =
                    runCatching {
                        f.isAccessible = true
                        (f.get(adapter) as? Collection<*>)?.size ?: -1
                    }.getOrDefault(-1)
                parts.add("${cls.simpleName}.${f.name}:${f.type.simpleName}[$size]")
            }
            cls = cls.superclass
        }
        return if (parts.isEmpty()) "无" else parts.joinToString(", ")
    }

    private fun describeViewModel(adapter: Any): String {
        val vm = viewModelOf(adapter) ?: return "ViewModel=无"
        val parts = ArrayList<String>()
        var cls: Class<*>? = vm.javaClass
        while (cls != null && cls != Any::class.java && parts.size < 12) {
            for (f in cls.declaredFields) {
                if (f.type.isPrimitive) continue
                val desc =
                    runCatching {
                        f.isAccessible = true
                        val v = f.get(vm)
                        val l = if (v is List<*>) v else liveValue(v)
                        "${f.name}:${f.type.simpleName}=${if (l != null) "list[${l.size}]" else v?.javaClass?.simpleName ?: "null"}"
                    }.getOrNull() ?: continue
                parts.add(desc)
            }
            cls = cls.superclass
        }
        return "VM=${vm.javaClass.simpleName}(${parts.joinToString(", ")})"
    }

    private fun itemJson(raw: Any): JSONObject {
        var o = raw
        var j = pick(o)
        if (!j.has("uid") && !j.has("nickname")) {
            val inner = runCatching { Reflect.field(o, "user") }.getOrNull()
            if (inner != null) {
                o = inner
                val merged = pick(inner)
                for (k in j.keys()) if (!merged.has(k)) merged.put(k, j.get(k))
                j = merged
            }
        }
        j.put("_type", raw.javaClass.simpleName)
        runCatching { Reflect.field(raw, "timestamp") }.getOrNull()?.let { j.put("visitTime", it.toString()) }
        runCatching { Reflect.field(raw, "isNewVisitor") }.getOrNull()?.let { j.put("isNewVisitor", it) }
        return j
    }

    private fun pick(o: Any): JSONObject {
        val j = JSONObject()
        for (f in KEY_FIELDS) {
            runCatching { Reflect.field(o, f) }.getOrNull()?.let { v ->
                if (v !is List<*> && v !is Map<*, *>) j.put(f, v.toString())
            }
        }
        runCatching {
            val s = ObjectDump.shallow(o)
            for (k in s.keys()) if (!j.has(k)) j.put(k, s.get(k))
        }
        identityTags(o)?.let { if (it.length() > 0) j.put("identity_tags", it) }
        return j
    }

    private fun identityTags(o: Any): JSONArray? =
        runCatching {
            val tags = Reflect.field(o, "identityTagList") as? List<*> ?: return null
            if (tags.isEmpty()) return null
            val a = JSONArray()
            for (t in tags) {
                (Reflect.field(t!!, "b") as? String)?.let { a.put(it) }
            }
            a
        }.getOrNull()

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

    private fun findRecyclerView(
        v: View?,
        stats: IntArray,
    ): Any? {
        if (v == null) return null
        stats[0]++
        if (isRecyclerView(v)) {
            val adapter = runCatching { v.javaClass.getMethod("getAdapter").invoke(v) }.getOrNull()
            if (adapter != null) return v
            stats[1]++
        }
        if (v is ViewGroup) {
            for (i in 0 until v.childCount) {
                findRecyclerView(v.getChildAt(i), stats)?.let { return it }
            }
        }
        return null
    }

    private fun isRecyclerView(v: Any): Boolean {
        var c: Class<*>? = v.javaClass
        while (c != null) {
            if (c.name == "androidx.recyclerview.widget.RecyclerView") return true
            c = c.superclass
        }
        return false
    }

    private fun extractItems(
        adapter: Any,
        rv: Any,
    ): List<*>? {
        runCatching {
            val m = adapter.javaClass.methods.firstOrNull { it.name == "getItems" && it.parameterCount == 0 }
            if (m != null) {
                m.isAccessible = true
                val v = m.invoke(adapter)
                if (v is List<*> && v.isNotEmpty()) return v
            }
        }
        var cls: Class<*>? = adapter.javaClass
        while (cls != null && cls != Any::class.java) {
            for (name in LIST_FIELDS) {
                runCatching {
                    val f = cls!!.getDeclaredField(name).apply { isAccessible = true }
                    val v = f.get(adapter)
                    if (v is List<*> && v.isNotEmpty()) return v
                }
            }
            cls = cls.superclass
        }
        bestListFrom(adapter)?.let { return it }
        viewModelOf(adapter)?.let { vm -> bestListFrom(vm)?.let { return it } }
        itemsFromViewHolder(rv)?.let { return it }
        return null
    }

    private fun hasIdentity(o: Any): Boolean =
        runCatching { Reflect.field(o, "uid") }.getOrNull() != null ||
            runCatching { Reflect.field(o, "nickname") }.getOrNull() != null ||
            runCatching { Reflect.field(o, "user") }.getOrNull() != null

    private fun collectAll(
        rv: Any,
        adapter: Any,
        limit: Int,
    ): List<*> {
        val acc = LinkedHashMap<String, Any>()
        val diag = StringBuilder()
        var stagnant = 0
        var rounds = 0
        while (acc.size < limit && stagnant < 4 && rounds < 25) {
            rounds++
            val before = acc.size
            val got = extractItems(adapter, rv) ?: emptyList<Any>()
            got.forEach { item ->
                if (item != null) {
                    val k = itemKey(item)
                    if (k.isNotEmpty()) acc[k] = item
                }
            }
            diag.append("r$rounds:got=${got.size},acc=${acc.size},off=${scrollOffset(rv)};")
            if (acc.size == before) stagnant++ else stagnant = 0
            if (acc.size >= limit) break
            jumpToEnd(rv)
            Thread.sleep(1200)
        }
        lastDiag = diag.toString()
        return acc.values.toList()
    }

    private fun scrollOffset(rv: Any): Int =
        runCatching { rv.javaClass.getMethod("computeVerticalScrollOffset").invoke(rv) as Int }.getOrDefault(-1)

    private fun jumpToEnd(rv: Any) {
        val latch = java.util.concurrent.CountDownLatch(1)
        android.os.Handler(android.os.Looper.getMainLooper()).post {
            runCatching {
                val adapter = rv.javaClass.getMethod("getAdapter").invoke(rv)
                val n = adapter?.javaClass?.getMethod("getItemCount")?.invoke(adapter) as? Int ?: 0
                if (n > 0) {
                    rv.javaClass.getMethod("scrollToPosition", Int::class.javaPrimitiveType).invoke(rv, n - 1)
                }
                rv.javaClass
                    .getMethod("scrollBy", Int::class.javaPrimitiveType, Int::class.javaPrimitiveType)
                    .invoke(rv, 0, 900)
            }
            latch.countDown()
        }
        latch.await(2, java.util.concurrent.TimeUnit.SECONDS)
    }

    private fun scrollByOnMain(
        rv: Any,
        dy: Int,
    ) {
        val latch = java.util.concurrent.CountDownLatch(1)
        android.os.Handler(android.os.Looper.getMainLooper()).post {
            runCatching {
                rv.javaClass
                    .getMethod("scrollBy", Int::class.javaPrimitiveType, Int::class.javaPrimitiveType)
                    .invoke(rv, 0, dy)
            }
            latch.countDown()
        }
        latch.await(2, java.util.concurrent.TimeUnit.SECONDS)
    }

    private fun itemKey(item: Any): String {
        runCatching { Reflect.field(item, "uid") }.getOrNull()?.toString()?.let { if (it.isNotEmpty()) return it }
        runCatching { Reflect.field(item, "user") }.getOrNull()?.let { u ->
            runCatching { Reflect.field(u, "uid") }.getOrNull()?.toString()?.let { if (it.isNotEmpty()) return it }
        }
        return runCatching { Reflect.field(item, "nickname") }.getOrNull()?.toString().orEmpty()
    }

    private fun itemsFromViewHolder(rv: Any): List<Any>? {
        val out = ArrayList<Any>()
        val childCount =
            runCatching { rv.javaClass.getMethod("getChildCount").invoke(rv) as Int }.getOrDefault(0)
        for (i in 0 until childCount) {
            val child =
                runCatching {
                    rv.javaClass.getMethod("getChildAt", Int::class.javaPrimitiveType).invoke(rv, i) as? View
                }.getOrNull() ?: continue
            val holder =
                runCatching {
                    rv.javaClass.getMethod("getChildViewHolder", View::class.java).invoke(rv, child)
                }.getOrNull() ?: continue
            var cls: Class<*>? = holder.javaClass
            var found: Any? = null
            while (cls != null && cls != Any::class.java && found == null) {
                for (f in cls.declaredFields) {
                    if (f.type.isPrimitive) continue
                    val n = f.type.name
                    if (n.startsWith("android.") || n.startsWith("java.") || n.startsWith("kotlin.")) continue
                    val v = runCatching { f.isAccessible = true; f.get(holder) }.getOrNull() ?: continue
                    if (hasIdentity(v)) {
                        found = v
                        break
                    }
                }
                cls = cls.superclass
            }
            if (found != null) out.add(found)
        }
        return out.ifEmpty { null }
    }
}
