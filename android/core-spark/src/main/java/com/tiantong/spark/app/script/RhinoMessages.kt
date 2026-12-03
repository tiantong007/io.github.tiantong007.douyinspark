package com.tiantong.spark.app.script

import com.tiantong.spark.core.ModLog
import org.mozilla.javascript.ScriptRuntime
import java.text.MessageFormat
import java.util.Locale
import java.util.Properties

internal object RhinoMessages {

    private const val BASE = "org/mozilla/javascript/resources/Messages"

    private const val FIELD_NAME = "messageProvider"

    @Volatile
    private var installed = false

    fun install() {
        if (installed) return
        runCatching {
            val props = Properties()
            RhinoMessages::class.java.classLoader
                ?.getResourceAsStream("$BASE.properties")
                ?.use { props.load(it) }
            val field = ScriptRuntime::class.java.getField(FIELD_NAME)
            field.isAccessible = true
            field.set(null, Provider(props))
            installed = true
            ModLog.i("Rhino 错误文案已接管（${props.size} 条）")
        }.onFailure {
            ModLog.w("Rhino 错误文案接管失败（脚本报错信息可能仍是资源包提示）", it)
        }
    }

    private class Provider(private val props: Properties) : ScriptRuntime.MessageProvider {
        override fun getMessage(id: String?, args: Array<out Any?>?): String {
            val key = id.orEmpty()
            val pattern = props.getProperty(key) ?: return fallback(key, args)
            val values = args ?: emptyArray()
            return runCatching {
                MessageFormat(pattern, Locale.ROOT).format(values)
            }.getOrElse { pattern }
        }

        private fun fallback(
            key: String,
            args: Array<out Any?>?,
        ): String {
            if (args.isNullOrEmpty()) return key
            return key + args.joinToString(prefix = "(", postfix = ")", separator = ", ") { it?.toString() ?: "null" }
        }
    }
}
