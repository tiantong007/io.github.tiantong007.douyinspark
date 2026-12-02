package com.tiantong.spark.app.script.autojs

import android.os.Handler
import android.os.Looper
import org.mozilla.javascript.BaseFunction
import org.mozilla.javascript.Context as RhinoContext
import org.mozilla.javascript.Function
import org.mozilla.javascript.NativeObject
import org.mozilla.javascript.Scriptable
import org.mozilla.javascript.ScriptableObject
import org.mozilla.javascript.Undefined

/**
 * dy.js 的 Rhino 运行时。
 *
 * 设计原则：**dy.js 主体一行不改**。Auto.js 的全局名字（`auto` / `click` / `swipe` /
 * `sleep` / `files` / `threads` / `device` / `engines` / `ui` / `floaty`）全部在这里注入，
 * 同名覆盖即可。
 *
 * 与 [com.tiantong.spark.app.script.SparkScriptEngine] 的区别：
 * - 那个是**模板渲染沙箱**：2 秒超时 + 禁掉全部 Java 类，只给 ctx/builtin/io；
 * - 这个是**长跑脚本运行时**：无超时、允许 Java、可碰文件/线程/无障碍。
 * 两者不共用，避免把沙箱的约束带进脚本。
 */
object AutoJsRuntime {

    const val SOURCE_NAME = "dy.js"

    /** 所有运行中的脚本线程，供 `engines.stopAll()` 用。 */
    private val active = java.util.Collections.synchronizedList(mutableListOf<Thread>())

    private val main = Handler(Looper.getMainLooper())

    /** 当前脚本源名，`engines.myEngine().source` 用。 */
    @Volatile
    private var currentSource: String = SOURCE_NAME

    /**
     * 启动一段脚本。返回线程；调用方可用 [stopAll] 统一停。
     */
    fun run(
        api: AutoJsApi,
        script: String,
        sourceName: String = SOURCE_NAME,
        onLog: (String) -> Unit = {},
    ): Thread {
        currentSource = sourceName
        api.logSink = onLog
        api.service = SparkAccessibilityService.INSTANCE
        val t = Thread({
            val cx = RhinoContext.enter()
            try {
                cx.optimizationLevel = -1
                cx.languageVersion = RhinoContext.VERSION_1_8
                val scope = newScope(cx, api)
                cx.evaluateString(scope, script, sourceName, 1, null)
            } catch (e: Throwable) {
                onLog("[脚本异常] " + (e.message ?: e.javaClass.simpleName))
            } finally {
                RhinoContext.exit()
            }
        }, "spark-dy")
        active.add(t)
        t.start()
        return t
    }

    /**
     * 从 APK assets 里加载脚本运行。
     *
     * UI 侧一行调用即可：
     * ```
     * AutoJsRuntime.runAsset(context, api, "scripts/dy.js") { log -> appendLog(log) }
     * ```
     */
    fun runAsset(
        context: android.content.Context,
        api: AutoJsApi,
        assetName: String,
        onLog: (String) -> Unit = {},
    ): Thread {
        val script = runCatching {
            context.assets.open(assetName).bufferedReader().use { it.readText() }
        }.getOrNull()
        if (script.isNullOrEmpty()) {
            onLog("[脚本加载失败] assets/$assetName")
            return Thread.currentThread()
        }
        return run(api, script, assetName, onLog)
    }

    fun stopAll() {
        synchronized(active) {
            active.forEach { it.interrupt() }
            active.clear()
        }
    }

    // ------------------------------------------------------------------ 作用域

    fun newScope(cx: RhinoContext, api: AutoJsApi): ScriptableObject {
        val scope = cx.initStandardObjects()

        // ---- 基础函数 ----
        putFn(cx, scope, "sleep") { a -> api.sleep(num(a, 0).toLong()); Undefined.instance }
        putFn(cx, scope, "toast") { a -> api.toast(str(a, 0)); Undefined.instance }
        putFn(cx, scope, "toastLog") { a -> api.log(str(a, 0)); api.toast(str(a, 0)); Undefined.instance }
        putFn(cx, scope, "log") { a -> api.log(str(a, 0)); Undefined.instance }
        putFn(cx, scope, "back") { _ -> api.back() }
        putFn(cx, scope, "home") { _ -> api.home() }
        putFn(cx, scope, "recents") { _ -> api.recents() }
        putFn(cx, scope, "currentPackage") { _ -> api.currentPackage() }
        putFn(cx, scope, "shell") { a -> api.shell(str(a, 0)) }
        putFn(cx, scope, "random") { a ->
            val lo = if (a.size > 1) num(a, 0).toLong() else 0L
            val hi = if (a.size > 1) num(a, 1).toLong() else num(a, 0).toLong()
            if (hi <= lo) lo else lo + (Math.random() * (hi - lo)).toLong()
        }

        // ---- click：数字=坐标，字符串=文本 ----
        putFn(cx, scope, "click") { a ->
            if (a.isEmpty()) false
            else if (a[0] is Number) api.clickXY(num(a, 0).toInt(), num(a, 1).toInt())
            else api.clickText(str(a, 0))
        }
        putFn(cx, scope, "longClick") { a ->
            if (a[0] is Number) api.longClickXY(num(a, 0).toInt(), num(a, 1).toInt())
            else api.clickText(str(a, 0))
        }
        putFn(cx, scope, "swipe") { a ->
            api.swipe(
                num(a, 0).toInt(), num(a, 1).toInt(),
                num(a, 2).toInt(), num(a, 3).toInt(),
                if (a.size > 4) num(a, 4).toLong() else 300L,
            )
        }

        // ---- files ----
        val files = cx.newObject(scope) as ScriptableObject
        putFn(cx, files, "exists") { a -> api.fileExists(str(a, 0)) }
        putFn(cx, files, "read") { a -> api.fileRead(str(a, 0)) }
        putFn(cx, files, "write") { a -> api.fileWrite(str(a, 0), str(a, 1)) }
        putFn(cx, files, "append") { a -> api.fileAppend(str(a, 0), str(a, 1)) }
        putFn(cx, files, "remove") { a -> api.fileRemove(str(a, 0)) }
        putFn(cx, files, "listDir") { a -> cx.newArray(scope, api.fileListDir(str(a, 0))) }
        putFn(cx, files, "ensureDir") { a -> api.fileEnsureDir(str(a, 0)) }
        putFn(cx, files, "join") { a ->
            val parts = (0 until a.size).map { str(a, it) }
            parts.joinToString("/").replace("//", "/")
        }
        putFn(cx, files, "getName") { a -> str(a, 0).substringAfterLast('/') }
        putFn(cx, files, "getParent") { a -> str(a, 0).substringBeforeLast('/', "") }
        scope.put("files", scope, files)

        // ---- threads ----
        val threads = cx.newObject(scope) as ScriptableObject
        putFn(cx, threads, "start") { a ->
            val fn = a.getOrNull(0) as? Function
            if (fn == null) Undefined.instance else {
                val t = Thread({
                    val c2 = RhinoContext.enter()
                    try {
                        c2.optimizationLevel = -1
                        fn.call(c2, scope, scope, emptyArray())
                    } catch (_: Throwable) {
                    } finally {
                        RhinoContext.exit()
                    }
                }, "spark-dy-worker")
                t.start()
                RhinoContext.javaToJS(t, scope)
            }
        }
        putFn(cx, threads, "lock") { a -> Undefined.instance }
        putFn(cx, threads, "currentThread") { _ -> RhinoContext.javaToJS(Thread.currentThread(), scope) }
        scope.put("threads", scope, threads)

        // ---- device（动态属性） ----
        val device = object : ScriptableObject() {
            override fun getClassName(): String = "Object"

            override fun get(name: String, start: Scriptable): Any? = when (name) {
                "width" -> api.deviceWidth()
                "height" -> api.deviceHeight()
                "sdkInt" -> api.apiLevel()
                "brand" -> android.os.Build.BRAND
                "model" -> android.os.Build.MODEL
                "setBrightness" -> fnOf(cx, scope) { a -> api.setBrightness(num(a, 0).toInt()) }
                "getBrightness" -> fnOf(cx, scope) { _ -> api.getBrightness() }
                "setBrightnessMode" -> fnOf(cx, scope) { a -> api.setBrightnessMode(num(a, 0).toInt()) }
                "getBrightnessMode" -> fnOf(cx, scope) { _ -> api.getBrightnessMode() }
                "setMusicVolume" -> fnOf(cx, scope) { a -> api.setMusicVolume(num(a, 0).toInt()) }
                "getMusicVolume" -> fnOf(cx, scope) { _ -> api.getMusicVolume() }
                "keepScreenOn" -> fnOf(cx, scope) { a -> api.keepScreenOn(if (a.isEmpty()) true else bool(a, 0)) }
                else -> super.get(name, start)
            }
        }
        scope.put("device", scope, device)

        // ---- auto（root/service 动态） ----
        val auto = object : ScriptableObject() {
            override fun getClassName(): String = "Object"

            override fun get(name: String, start: Scriptable): Any? = when (name) {
                "root" -> api.rootNode()?.let { RhinoContext.javaToJS(AutoJsNode(it), start) } ?: null
                "service" -> api.service?.let { RhinoContext.javaToJS(it, start) } ?: null
                "waitFor" -> fnOf(cx, scope) { _ -> waitForService(api); Undefined.instance }
                "setMode" -> fnOf(cx, scope) { _ -> Undefined.instance }
                "getMode" -> fnOf(cx, scope) { _ -> "normal" }
                else -> super.get(name, start)
            }
        }
        scope.put("auto", scope, auto)

        // ---- engines ----
        val engines = cx.newObject(scope) as ScriptableObject
        putFn(cx, engines, "myEngine") { _ ->
            val o = cx.newObject(scope) as ScriptableObject
            o.put("source", o, currentSource)
            o.put("id", o, Thread.currentThread().id)
            o
        }
        putFn(cx, engines, "all") { _ ->
            val o = cx.newObject(scope) as ScriptableObject
            o.put("source", o, currentSource)
            cx.newArray(scope, arrayOf(o))
        }
        putFn(cx, engines, "stopAll") { _ -> stopAll(); Undefined.instance }
        scope.put("engines", scope, engines)

        // ---- ui ----
        val ui = cx.newObject(scope) as ScriptableObject
        putFn(cx, ui, "run") { a -> postToMain(cx, scope, a.getOrNull(0) as? Function); Undefined.instance }
        putFn(cx, ui, "post") { a -> postToMain(cx, scope, a.getOrNull(0) as? Function); Undefined.instance }
        scope.put("ui", scope, ui)

        // ---- floaty（先降级为无 UI 占位，保证脚本不崩） ----
        val floaty = cx.newObject(scope) as ScriptableObject
        putFn(cx, floaty, "window") { a -> FloatyStub(cx, scope) }
        putFn(cx, floaty, "rawWindow") { a -> FloatyStub(cx, scope) }
        putFn(cx, floaty, "closeAll") { _ -> Undefined.instance }
        scope.put("floaty", scope, floaty)

        return scope
    }

    // ------------------------------------------------------------------ 工具

    private fun waitForService(api: AutoJsApi) {
        var waited = 0L
        while (api.service == null && waited < 30_000L) {
            Thread.sleep(100L)
            waited += 100L
            api.service = SparkAccessibilityService.INSTANCE
        }
    }

    private fun postToMain(cx: RhinoContext, scope: Scriptable, fn: Function?) {
        if (fn == null) return
        main.post {
            val c2 = RhinoContext.enter()
            try {
                c2.optimizationLevel = -1
                fn.call(c2, scope, scope, emptyArray())
            } catch (_: Throwable) {
            } finally {
                RhinoContext.exit()
            }
        }
    }

    private fun putFn(
        cx: RhinoContext,
        target: ScriptableObject,
        name: String,
        body: (Array<Any?>) -> Any?,
    ) {
        target.put(name, target, fnOf(cx, target, body))
    }

    private fun fnOf(
        cx: RhinoContext,
        scope: Scriptable,
        body: (Array<Any?>) -> Any?,
    ): BaseFunction = object : BaseFunction() {
        override fun call(c: RhinoContext, s: Scriptable, thisObj: Scriptable, args: Array<Any?>): Any? =
            body(args)
    }

    private fun str(a: Array<Any?>, i: Int): String =
        if (i < a.size) RhinoContext.toString(a[i]) else ""

    private fun num(a: Array<Any?>, i: Int): Double =
        if (i < a.size) RhinoContext.toNumber(a[i]) else 0.0

    private fun bool(a: Array<Any?>, i: Int): Boolean =
        if (i < a.size) RhinoContext.toBoolean(a[i]) else false

    /** `floaty.window()` 的降级实现：保留链式 API，不真的加窗。 */
    private class FloatyStub(cx: RhinoContext, scope: Scriptable) : ScriptableObject() {
        override fun getClassName(): String = "Object"

        override fun get(name: String, start: Scriptable): Any? = when (name) {
            "setPosition", "setSize", "setTouchable", "close", "exit",
            "setAdjustEnabled", "setOnTouchListener", "requestFocus",
            -> object : BaseFunction() {
                override fun call(c: RhinoContext, s: Scriptable, t: Scriptable, a: Array<Any?>): Any? = this@FloatyStub
            }
            else -> super.get(name, start)
        }
    }
}
