package com.tiantong.spark.app.alarm

import com.tiantong.spark.core.ModLog

private val ACTIVITY_RE = Regex("([A-Za-z0-9_.]+)/[A-Za-z0-9_.]+")

internal object RootShell {
    private const val TIMEOUT_MS = 8_000L

    @Volatile
    private var rootCheckedAt = 0L

    @Volatile
    private var rootAvailable = false

    fun hasRoot(): Boolean {
        val now = android.os.SystemClock.elapsedRealtime()
        if (rootCheckedAt > 0 && now - rootCheckedAt < 60_000L) return rootAvailable
        rootAvailable = exec("id")?.contains("uid=0") == true ||
            exec("id", magiskMount = true)?.contains("uid=0") == true
        rootCheckedAt = now
        return rootAvailable
    }

    fun launchPackage(pkg: String): Boolean {
        val command = LauncherCommand.forPackage(pkg) ?: return false
        if (!hasRoot()) return false
        val before = rotation()
        val success = LauncherCommand.succeeded(exec(command))
        val after = rotation()
        if (!success) ModLog.w("桌面入口启动失败或超时")
        when {
            before == null || after == null -> ModLog.w("无法核对启动前后的旋转开关")
            before != after -> ModLog.w("启动期间自动旋转变化 $before → $after，保留系统当前值")
        }
        return success
    }

    private fun rotation(): Int? =
        exec("/system/bin/settings --user current get system accelerometer_rotation")
            ?.trim()?.toIntOrNull()?.takeIf { it == 0 || it == 1 }

    fun amKill(pkg: String): Boolean {
        if (!hasRoot()) return false
        exec("/system/bin/am force-stop $pkg")

        val remain = exec("ps -A -o NAME | grep -c '^$pkg\$'")?.trim()?.toIntOrNull()
        return remain == 0
    }

    fun foregroundPackage(): String? {
        if (!hasRoot()) return null
        val out =
            exec("/system/bin/dumpsys activity activities | grep -E 'topResumedActivity|mResumedActivity'")
                ?: return null
        return ACTIVITY_RE.find(out)?.groupValues?.getOrNull(1)
    }

    fun appopsGet(pkg: String, op: Int): String? {
        if (!hasRoot()) return null
        return exec("/system/bin/appops get $pkg $op")
    }

    private fun exec(command: String, magiskMount: Boolean = false): String? =
        runCatching {
            val args =
                if (magiskMount) {
                    listOf("/system/bin/su", "-M", "-c", command)
                } else {
                    listOf("/system/bin/su", "-c", command)
                }
            val process =
                ProcessBuilder(args)
                    .redirectErrorStream(true)
                    .start()
            val output = StringBuilder()
            val reader = process.inputStream.bufferedReader()
            val finished =
                Thread {
                    runCatching { reader.forEachLine { output.appendLine(it) } }
                }.apply { isDaemon = true }.also { it.start() }
                    .let { thread ->
                        thread.join(TIMEOUT_MS)
                        !thread.isAlive
                    }
            if (!finished) {
                runCatching { process.destroyForcibly() }
                return null
            }
            if (!process.waitFor(TIMEOUT_MS, java.util.concurrent.TimeUnit.MILLISECONDS)) {
                process.destroyForcibly()
                return null
            }
            output.toString()
        }.getOrNull()
}

internal object LauncherCommand {
    private val packageName = Regex("""[A-Za-z][A-Za-z0-9_]*(?:\.[A-Za-z][A-Za-z0-9_]*)*""")

    fun forPackage(pkg: String): String? {
        if (!packageName.matches(pkg)) return null

        return "/system/bin/am start -W --user current -a android.intent.action.MAIN " +
            "-c android.intent.category.LAUNCHER -f 0x10200000 -p $pkg"
    }

    fun succeeded(output: String?): Boolean =
        output?.lineSequence()?.any { it.trim().equals("Status: ok", ignoreCase = true) } == true
}
