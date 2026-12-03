package com.tiantong.spark.tools.features.devtool.resolver

import io.github.libxposed.api.XposedInterface
import com.tiantong.spark.tools.core.ToolHostRuntime
import java.lang.reflect.Constructor
import java.lang.reflect.Method

internal object InvokerSupport {
    fun invoke(
        receiver: Any?,
        method: Method,
        args: Array<Any?>,
        special: Boolean = false,
        chainFull: Boolean = false,
    ): Any? {
        val invoker = ToolHostRuntime.requireModule().getInvoker(method).setType(typeOf(chainFull))
        return if (special) {
            invoker.invokeSpecial(receiver ?: throw IllegalStateException("非虚调用需要实例（静态方法不支持）"), *args)
        } else {
            invoker.invoke(receiver, *args)
        }
    }

    fun newInstance(
        constructor: Constructor<*>,
        args: Array<Any?>,
    ): Any =
        ToolHostRuntime
            .requireModule()
            .getInvoker(constructor)
            .setType(XposedInterface.Invoker.Type.ORIGIN)
            .newInstance(*args)

    private fun typeOf(chainFull: Boolean): XposedInterface.Invoker.Type =
        if (chainFull) {
            XposedInterface.Invoker.Type.Chain.FULL
        } else {
            XposedInterface.Invoker.Type.ORIGIN
        }
}
