package com.tiantong.spark.app.script.autojs

import android.content.Context
import android.content.Intent
import android.graphics.Path
import android.media.AudioManager
import android.os.Build
import android.os.Handler
import android.os.Looper
import android.os.PowerManager
import android.provider.Settings
import android.view.accessibility.AccessibilityNodeInfo
import android.widget.Toast
import java.io.BufferedReader
import java.io.File
import java.io.FileOutputStream
import java.io.InputStreamReader

/**
 * Auto.js 能力的 Java 侧实现。
 *
 * 只做「薄封装」：dy.js 里 108 处 AutoJs 调用最终都落到这里的方法上，
 * 由 [AutoJsRuntime] 包成 Rhino 全局函数。
 *
 * 所有方法都必须**不抛异常**：脚本层是 try/catch 兜底的，但桥自己抛会让
 * Rhino 的调用栈变脏、日志对不上行号，所以统一吞掉并返回安全默认值。
 */
class AutoJsApi(private val appContext: Context) {

    /** 无障碍服务实例；未开启时为 null。 */
    @Volatile
    var service: SparkAccessibilityService? = null

    private val main = Handler(Looper.getMainLooper())

    /** 脚本日志出口，宿主（UI 日志面板）接管。 */
    @Volatile
    var logSink: ((String) -> Unit)? = null

    // ---------------------------------------------------------------- 基础

    fun sleep(ms: Long) {
        try {
            if (ms > 0) Thread.sleep(ms)
        } catch (_: InterruptedException) {
            Thread.currentThread().interrupt()
        }
    }

    fun toast(msg: String?) {
        val text = msg ?: return
        main.post {
            runCatching { Toast.makeText(appContext, text, Toast.LENGTH_SHORT).show() }
        }
    }

    fun log(msg: String?) {
        val text = msg ?: return
        logSink?.invoke(text)
    }

    fun back(): Boolean =
        service?.performGlobalAction(android.accessibilityservice.AccessibilityService.GLOBAL_ACTION_BACK) ?: false

    fun home(): Boolean =
        service?.performGlobalAction(android.accessibilityservice.AccessibilityService.GLOBAL_ACTION_HOME) ?: false

    fun recents(): Boolean =
        service?.performGlobalAction(android.accessibilityservice.AccessibilityService.GLOBAL_ACTION_RECENTS) ?: false

    fun currentPackage(): String =
        runCatching { service?.rootInActiveWindow?.packageName?.toString() ?: "" }.getOrDefault("")

    /** 当前活动窗口根节点；服务未连接时返回 null。 */
    fun rootNode(): AccessibilityNodeInfo? =
        runCatching { service?.rootInActiveWindow }.getOrNull()

    // ---------------------------------------------------------------- 手势

    /**
     * 点击。坐标点用无障碍手势；文本点击由 [clickText] 单独走节点查找。
     */
    fun clickXY(x: Int, y: Int): Boolean {
        val svc = service ?: return false
        val path = Path().apply { moveTo(x.toFloat(), y.toFloat()) }
        return dispatch(svc, path, 60L)
    }

    fun longClickXY(x: Int, y: Int): Boolean {
        val svc = service ?: return false
        val path = Path().apply { moveTo(x.toFloat(), y.toFloat()) }
        return dispatch(svc, path, 600L)
    }

    fun swipe(x1: Int, y1: Int, x2: Int, y2: Int, durationMs: Long): Boolean {
        val svc = service ?: return false
        val path = Path().apply {
            moveTo(x1.toFloat(), y1.toFloat())
            lineTo(x2.toFloat(), y2.toFloat())
        }
        return dispatch(svc, path, durationMs.coerceIn(50L, 3000L))
    }

    private fun dispatch(svc: SparkAccessibilityService, path: Path, duration: Long): Boolean =
        runCatching {
            val stroke = android.accessibilityservice.GestureDescription.StrokeDescription(path, 0L, duration)
            val gesture = android.accessibilityservice.GestureDescription.Builder().addStroke(stroke).build()
            svc.dispatchGesture(gesture, null, null)
        }.getOrDefault(false)

    /** 文本点击：深度优先找第一个 text/desc 命中的可点击祖先。 */
    fun clickText(text: String): Boolean {
        val node = findText(text, 0) ?: return false
        var cur: AccessibilityNodeInfo? = node
        while (cur != null) {
            if (cur.isClickable) return runCatching { cur.performAction(AccessibilityNodeInfo.ACTION_CLICK) }.getOrDefault(false)
            cur = cur.parent
        }
        return false
    }

    /** 按 id / text / desc 组合查找，先精确后包含。 */
    fun findText(text: String, maxDepth: Int): AccessibilityNodeInfo? {
        val root = rootNode() ?: return null
        return search(root, text, if (maxDepth <= 0) 64 else maxDepth, 0)
    }

    private fun search(node: AccessibilityNodeInfo?, target: String, maxDepth: Int, depth: Int): AccessibilityNodeInfo? {
        if (node == null || depth > maxDepth) return null
        val t = node.text?.toString().orEmpty()
        val d = node.contentDescription?.toString().orEmpty()
        if (t == target || d == target) return node
        for (i in 0 until node.childCount) {
            val hit = search(node.getChild(i), target, maxDepth, depth + 1)
            if (hit != null) return hit
        }
        return null
    }

    // ---------------------------------------------------------------- shell

    fun shell(cmd: String): String = runCatching {
        val p = Runtime.getRuntime().exec(arrayOf("sh", "-c", cmd))
        val out = StringBuilder()
        BufferedReader(InputStreamReader(p.inputStream)).use { r ->
            r.lineSequence().forEach { out.append(it).append('\n') }
        }
        p.waitFor()
        out.toString().trimEnd()
    }.getOrDefault("")

    // ---------------------------------------------------------------- 文件

    /**
     * 路径重定向。
     *
     * dy.js 里写死了 `/sdcard/脚本/...`（`dy.js:203` 等），但模块没有存储权限，
     * Android 10+ 也写不进公共目录。这里统一映射到 App 私有外部目录
     *（`/sdcard/Android/data/<包名>/files/`）：无需任何权限，电脑仍可 `adb pull`。
     *
     * 例：`/sdcard/脚本/数据/profiles.jsonl`
     *  → `/sdcard/Android/data/io.github.tiantong007.douyinspark/files/脚本/数据/profiles.jsonl`
     */
    private fun real(path: String): String =
        if (path.startsWith("/sdcard/")) {
            File(appContext.getExternalFilesDir(null), path.removePrefix("/sdcard/")).absolutePath
        } else {
            path
        }

    fun fileExists(path: String): Boolean = runCatching { File(real(path)).exists() }.getOrDefault(false)

    fun fileRead(path: String): String = runCatching { File(real(path)).readText() }.getOrDefault("")

    fun fileWrite(path: String, text: String): Boolean = runCatching {
        val f = File(real(path))
        f.parentFile?.mkdirs()
        f.writeText(text)
        true
    }.getOrDefault(false)

    fun fileAppend(path: String, text: String): Boolean = runCatching {
        val f = File(real(path))
        f.parentFile?.mkdirs()
        FileOutputStream(f, true).use { it.write(text.toByteArray()) }
        true
    }.getOrDefault(false)

    fun fileRemove(path: String): Boolean = runCatching { File(real(path)).delete() }.getOrDefault(false)

    fun fileListDir(path: String): Array<String> =
        runCatching { File(real(path)).list() ?: emptyArray() }.getOrDefault(emptyArray())

    fun fileEnsureDir(path: String): Boolean = runCatching { File(real(path)).mkdirs() || File(real(path)).isDirectory }.getOrDefault(false)

    // ---------------------------------------------------------------- device

    fun deviceWidth(): Int = appContext.resources.displayMetrics.widthPixels

    fun deviceHeight(): Int = appContext.resources.displayMetrics.heightPixels

    fun setBrightness(value: Int): Boolean = runCatching {
        Settings.System.putInt(appContext.contentResolver, Settings.System.SCREEN_BRIGHTNESS, value.coerceIn(0, 255))
    }.getOrDefault(false)

    fun getBrightness(): Int = runCatching {
        Settings.System.getInt(appContext.contentResolver, Settings.System.SCREEN_BRIGHTNESS)
    }.getOrDefault(128)

    fun setBrightnessMode(mode: Int): Boolean = runCatching {
        Settings.System.putInt(appContext.contentResolver, Settings.System.SCREEN_BRIGHTNESS_MODE, mode)
    }.getOrDefault(false)

    fun getBrightnessMode(): Int = runCatching {
        Settings.System.getInt(appContext.contentResolver, Settings.System.SCREEN_BRIGHTNESS_MODE)
    }.getOrDefault(0)

    private val audio: AudioManager by lazy { appContext.getSystemService(Context.AUDIO_SERVICE) as AudioManager }

    fun setMusicVolume(v: Int): Boolean = runCatching {
        audio.setStreamVolume(AudioManager.STREAM_MUSIC, v.coerceIn(0, audio.getStreamMaxVolume(AudioManager.STREAM_MUSIC)), 0)
        true
    }.getOrDefault(false)

    fun getMusicVolume(): Int = runCatching { audio.getStreamVolume(AudioManager.STREAM_MUSIC) }.getOrDefault(0)

    fun keepScreenOn(enable: Boolean): Boolean = runCatching {
        val pm = appContext.getSystemService(Context.POWER_SERVICE) as PowerManager
        if (enable) {
            val wl = pm.newWakeLock(PowerManager.SCREEN_DIM_WAKE_LOCK, "spark:script")
            wl.acquire(30 * 60 * 1000L)
        }
        true
    }.getOrDefault(false)

    // ---------------------------------------------------------------- 其它

    fun startApp(pkg: String): Boolean = runCatching {
        val it = appContext.packageManager.getLaunchIntentForPackage(pkg) ?: return false
        it.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        appContext.startActivity(it)
        true
    }.getOrDefault(false)

    fun apiLevel(): Int = Build.VERSION.SDK_INT
}
