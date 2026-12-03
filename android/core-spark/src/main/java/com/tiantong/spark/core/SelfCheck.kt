package com.tiantong.spark.core

import android.content.Context
import com.tiantong.spark.BuildConfig
import java.io.File

object SelfCheck {

    private const val RELEASE_CERT_SHA256 = "4cb51a34bd636ae60ed2bf518be4b30db937b94cc31b6b4d1b19fd971ccf156b"

    private const val MODULE_PACKAGE_PREFIX = "io.github.tiantong007."

    @Volatile
    private var done = false

    fun runOnce(context: Context) {
        if (done) return
        done = true
        Thread({ verify(context) }, "spark-selfcheck").apply { isDaemon = true }.start()
    }

    private fun verify(context: Context) {

        if (!context.packageName.startsWith(MODULE_PACKAGE_PREFIX)) return

        val path = runCatching { context.applicationInfo.sourceDir }.getOrNull()
        if (path.isNullOrBlank()) {
            ModLog.w("自校验：拿不到 APK 路径，跳过")
            return
        }
        val file = File(path)
        if (!file.isFile || file.length() <= 0) {
            ModLog.w("自校验：APK 不存在或为空（${file.length()} B），跳过")
            return
        }
        val bytes = runCatching { file.readBytes() }.getOrNull()
        if (bytes == null) {
            ModLog.w("自校验：读不出 APK 字节，跳过")
            return
        }

        val certs = ApkFingerprint.sha256Certificates(bytes)
        val hex = certs.map { der -> der.joinToString("") { b -> "%02x".format(b) } }
        when {
            hex.isEmpty() -> ModLog.w("自校验：APK 没有 v2/v3 签名块（只签了 v1？）")
            RELEASE_CERT_SHA256 in hex -> ModLog.i("自校验：签名 OK")
            else -> ModLog.w("自校验：签名不匹配，实际 ${hex.joinToString(",")}")
        }

        val actual = ContentFingerprint.sha256(bytes)
        val expected = BuildConfig.CONTENT_SHA256
        when {
            expected.isBlank() -> ModLog.w("自校验：构建期没注入 CONTENT_SHA256")
            actual == expected -> ModLog.i("自校验：资源指纹 OK（${expected.take(8)}）")
            actual.isBlank() -> ModLog.w("自校验：APK 里找不到待校验资源")
            else ->
                ModLog.w(
                    "自校验：资源指纹不匹配（期望 ${expected.take(8)}…，实际 ${actual.take(8)}…）" +
                        "—— 内嵌文档/字体被改过，或构建期与运行时口径不一致",
                )
        }
    }
}
