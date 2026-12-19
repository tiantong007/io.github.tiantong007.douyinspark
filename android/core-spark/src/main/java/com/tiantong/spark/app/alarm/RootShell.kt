package com.tiantong.spark.app.alarm

private val ACTIVITY_RE = Regex("([A-Za-z0-9_.]+)/[A-Za-z0-9_.]+")

internal object RootShell {
    private const val TIMEOUT_MS = 8_000L

    @Volatile
    private var rootChecked = false

    @Volatile
    private var rootAvailable = false

    fun hasRoot(): Boolean {
        if (rootChecked) return rootAvailable
        rootAvailable = exec("id")?.contains("uid=0") == true ||
            exec("id", magiskMount = true)?.contains("uid=0") == true
        rootChecked = true
        return rootAvailable
    }

    fun monkeyLaunch(pkg: String): DailyAlarm.LaunchMethod? {
        if (!hasRoot()) return null
        val out = monkeyInject(pkg) ?: return null
        return if (out.contains("Events injected")) DailyAlarm.LaunchMethod.MONKEY else null
    }

    private fun monkeyInject(pkg: String): String? {
        val lock = readRotationLock()
        return try {
            exec("/system/bin/monkey -p $pkg -c android.intent.category.LAUNCHER 1")
        } finally {
            restoreRotationLock(lock)
        }
    }

    private data class RotationLock(val accelerometer: Int?, val user: Int?)

    private fun readRotationLock(): RotationLock =
        RotationLock(
            exec("/system/bin/settings get system accelerometer_rotation")?.trim()?.toIntOrNull(),
            exec("/system/bin/settings get system user_rotation")?.trim()?.toIntOrNull(),
        )

    private fun restoreRotationLock(lock: RotationLock) {
        lock.accelerometer?.let { exec("/system/bin/settings put system accelerometer_rotation $it") }
        lock.user?.let { exec("/system/bin/settings put system user_rotation $it") }
    }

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

    fun screenAwake(): Boolean {
        if (!hasRoot()) return true
        val out = exec("/system/bin/dumpsys power | grep -E 'mWakefulness='") ?: return true
        return out.contains("Awake")
    }

    fun launchPackage(pkg: String): Boolean {
        if (!hasRoot()) return false
        val out = monkeyInject(pkg) ?: return false
        return out.contains("Events injected")
    }

    const val HOST_FILES_DIR = "/data/data/com.ss.android.ugc.aweme/files"

    fun appopsGet(pkg: String, op: Int): String? {
        if (!hasRoot()) return null
        return exec("/system/bin/appops get $pkg $op")
    }

    fun readText(path: String): String? {
        if (!hasRoot()) return null
        return exec("/system/bin/cat $path")
    }

    fun modifiedAt(path: String): Long {
        if (!hasRoot()) return 0L

        val out = exec("/system/bin/stat -c %Y $path")?.trim() ?: return 0L
        return out.toLongOrNull()?.times(1000L) ?: 0L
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
            runCatching { process.waitFor() }
            output.toString()
        }.getOrNull()
}
