package com.tiantong.spark.tools.features.pet.bridge

import android.content.Context
import android.net.Uri
import com.tiantong.spark.core.HostRuntime
import com.tiantong.spark.tools.features.pet.PetHostCapture
import org.json.JSONObject
import java.lang.reflect.Method
import java.lang.reflect.Proxy

internal class PetHostHttpException(
    val status: Int,
    val responseText: String?,
    underlying: Throwable?,
) : RuntimeException("精灵接口 HTTP $status: ${responseText?.take(300).orEmpty()}", underlying)

internal object PetHostApi {
    private const val SUPPORTED_HOST_VERSION = 410701L
    private const val DEPEND_WAIT_TIMEOUT_MS = 5_000L
    private const val DEPEND_WAIT_INTERVAL_MS = 100L

    private val REQUEST_CLASS = "X.0SL7".also { "obfuscated-ok: 宿主 XBridge 请求对象，按 410701 适配" }
    private val METHOD_CLASS = "X.0SLD".also { "obfuscated-ok: 宿主 XBridge 请求方法枚举，按 410701 适配" }
    private val CALLER_CLASS = "X.0SL6".also { "obfuscated-ok: 宿主 XBridge 同步网络入口，按 410701 适配" }
    private val DEPEND_HOLDER_CLASS = "X.0ShE".also { "obfuscated-ok: 宿主 XBridge 依赖容器，按 410701 适配" }
    private val REFRESH_CLASS = "X.1L5d".also { "obfuscated-ok: 宿主成就刷新入口，按 410701 适配" }

    private val REQUEST_URL_FIELD = "LIZ".also { "obfuscated-ok: 请求对象 URL 字段，按 410701 适配" }
    private val ADD_COMMON_PARAMS = "LIZJ".also { "obfuscated-ok: 请求对象是否追加公共参数，按 410001 适配" }
    private val BODY_FIELD = "LJ".also { "obfuscated-ok: 请求对象 byte[] body，按 410001 适配" }
    private val CONTENT_TYPE_FIELD = "LJFF".also { "obfuscated-ok: 请求对象 Content-Type，按 410001 适配" }
    private val EXECUTE_METHOD = "LJFF".also { "obfuscated-ok: 宿主同步网络调用方法，按 410001 适配" }
    private val DEPEND_HOLDER_INSTANCE = "LJIJ".also { "obfuscated-ok: XBridge 依赖容器单例字段，按 410001 适配" }
    private val NETWORK_DEPEND_FIELD = "LJIIIIZZ".also { "obfuscated-ok: 容器里的 IHostNetworkDepend 字段，按 410001 适配" }
    private val RESPONSE_STATUS = "LIZIZ".also { "obfuscated-ok: 响应对象 HTTP 状态 Ref，按 410001 适配" }
    private val RESPONSE_BODY = "LIZJ".also { "obfuscated-ok: 响应对象 body Ref，按 410001 适配" }
    private val RESPONSE_ERROR_BODY = "LIZLLL".also { "obfuscated-ok: 响应对象 error body Ref，按 410001 适配" }
    private val RESPONSE_EXCEPTION = "LJ".also { "obfuscated-ok: 响应对象异常 Ref，按 410001 适配" }
    private val EVENT_NAME_FIELD = "v".also { "obfuscated-ok: Event 事件名字段，按 410701 适配" }
    private val EVENT_PARAMS_FIELD = "A".also { "obfuscated-ok: Event XReadableMap 参数字段，按 410701 适配" }

    private const val NETWORK_DEPEND_CLASS =
        "com.bytedance.ies.xbridge.base.runtime.depend.IHostNetworkDepend"
    private const val EVENT_CENTER_CLASS = "com.bytedance.ies.xbridge.event.EventCenter"
    private const val EVENT_CLASS = "com.bytedance.ies.xbridge.event.Event"
    private const val FUNCTION1_CLASS = "kotlin.jvm.functions.Function1"

    data class HttpResponse(
        val status: Int,
        val body: String,
        val errorBody: String?,
        val exception: Throwable?,
    )

    private data class NetworkCall(
        val requestClass: Class<*>,
        val methodClass: Class<*>,
        val holderClass: Class<*>,
        val dependClass: Class<*>,
        val execute: Method,
    )

    @Volatile
    private var cachedNetworkCall: NetworkCall? = null

    fun networkCallMethod(): Method = networkCall().execute

    fun requestUrl(request: Any?): String? {
        if (request == null) return null
        requireHostVersion()
        return request.javaClass.getField(REQUEST_URL_FIELD).get(request) as? String
    }

    fun responseStatus(response: Any): Int {
        requireHostVersion()
        return intRef(response.javaClass.getField(RESPONSE_STATUS).get(response))
    }

    fun responseBody(response: Any): String? {
        requireHostVersion()
        return objectRef(response.javaClass.getField(RESPONSE_BODY).get(response)) as? String
    }

    fun postJson(
        context: Context,
        url: String,
        query: LinkedHashMap<String, String>,
        body: JSONObject,
    ): HttpResponse {
        val call = networkCall()
        val requestClass = call.requestClass
        val methodClass = call.methodClass

        val request = requestClass.getConstructor(String::class.java).newInstance(appendQuery(url, query))
        requestClass.getField(ADD_COMMON_PARAMS).setBoolean(request, true)
        requestClass.getField(BODY_FIELD).set(request, body.toString().toByteArray(Charsets.UTF_8))
        requestClass.getField(CONTENT_TYPE_FIELD).set(request, "application/json")

        val post = methodClass.getField("POST").get(null)
            ?: throw IllegalStateException("宿主请求方法 POST 为空")
        val depend = awaitNetworkDepend(call.holderClass, call.dependClass)
        val response =
            try {
                PetHostCapture.enterInternal()
                call.execute.invoke(null, post, request, depend)
            } finally {
                PetHostCapture.exitInternal()
            } ?: throw IllegalStateException("宿主网络调用返回空响应")

        val status = responseStatus(response)
        val bodyText = responseBody(response)
        val errorValue = objectRef(response.javaClass.getField(RESPONSE_ERROR_BODY).get(response))
        val exceptionValue = objectRef(response.javaClass.getField(RESPONSE_EXCEPTION).get(response))
        val errorText = errorValue as? String
        val exception = exceptionValue as? Throwable

        if (status !in 200..299) {
            throw PetHostHttpException(status, errorText ?: bodyText, exception)
        }
        if (bodyText.isNullOrBlank()) {
            throw PetHostHttpException(status, errorText ?: "响应体为空", exception)
        }
        return HttpResponse(status, bodyText, errorText, exception)
    }

    fun refreshAchieve(context: Context, fullConversationId: String) {
        if (fullConversationId.isBlank()) {
            throw IllegalArgumentException("刷新任务需要完整会话 ID")
        }
        requireHostVersion()
        val loader = HostRuntime.requireClassLoader()
        val refreshClass = Class.forName(REFRESH_CLASS, false, loader)
        val function1 = loader.loadClass(FUNCTION1_CLASS)
        val method =
            refreshClass.methods.firstOrNull {
                it.parameterCount == 3 &&
                    it.parameterTypes[0] == String::class.java &&
                    it.parameterTypes[1] == Boolean::class.javaPrimitiveType &&
                    it.parameterTypes[2] == function1
            } ?: throw NoSuchMethodException(
                "宿主成就刷新入口缺少 (String, boolean, Function1) 方法",
            )
        val callbackType = method.parameterTypes[2]
        val callback =
            Proxy.newProxyInstance(function1.classLoader ?: loader, arrayOf(callbackType)) { proxy, callbackMethod, args ->
                when (callbackMethod.name) {
                    "invoke" -> Unit
                    "toString" -> "PetRefreshCallback"
                    "hashCode" -> System.identityHashCode(proxy)
                    "equals" -> proxy === args?.firstOrNull()
                    else -> null
                }
            }
        method.invoke(null, fullConversationId, false, callback)
    }

    fun enqueueEventMethod(): Method {
        requireHostVersion()
        val loader = HostRuntime.requireClassLoader()
        val eventClass = Class.forName(EVENT_CLASS, false, loader)
        val centerClass = Class.forName(EVENT_CENTER_CLASS, false, loader)
        return centerClass.getDeclaredMethod("enqueueEvent", eventClass)
    }

    fun eventName(event: Any): String {
        requireHostVersion()
        val field = event.javaClass.getDeclaredField(EVENT_NAME_FIELD)
        field.isAccessible = true
        return field.get(event) as? String
            ?: throw IllegalStateException("宿主事件名为空")
    }

    fun eventParams(event: Any): Map<*, *> {
        requireHostVersion()
        val fromGetter =
            runCatching {
                event.javaClass.getMethod("getMapParams").invoke(event) as? Map<*, *>
            }.getOrNull()
        if (!fromGetter.isNullOrEmpty()) return fromGetter

        val field = event.javaClass.getDeclaredField(EVENT_PARAMS_FIELD)
        field.isAccessible = true
        val readable = field.get(event)
            ?: throw IllegalStateException("宿主事件参数为空")
        val toMap =
            readable.javaClass.methods.firstOrNull { it.name == "toMap" && it.parameterCount == 0 }
                ?: throw IllegalStateException("宿主事件参数缺少 toMap")
        return toMap.invoke(readable) as? Map<*, *>
            ?: throw IllegalStateException("宿主事件参数 toMap 返回空")
    }

    private fun appendQuery(url: String, query: Map<String, String>): String {
        if (query.isEmpty()) return url
        val builder = Uri.parse(url).buildUpon()
        for ((key, value) in query) {
            builder.appendQueryParameter(key, value)
        }
        return builder.build().toString()
    }

    private fun networkCall(): NetworkCall {
        requireHostVersion()
        cachedNetworkCall?.let { return it }
        val loader = HostRuntime.requireClassLoader()
        val requestClass = Class.forName(REQUEST_CLASS, false, loader)
        val methodClass = Class.forName(METHOD_CLASS, false, loader)
        val callerClass = Class.forName(CALLER_CLASS, false, loader)
        val holderClass = Class.forName(DEPEND_HOLDER_CLASS, false, loader)
        val dependClass = Class.forName(NETWORK_DEPEND_CLASS, false, loader)
        val execute =
            callerClass.getMethod(EXECUTE_METHOD, methodClass, requestClass, dependClass)
        return NetworkCall(requestClass, methodClass, holderClass, dependClass, execute)
            .also { cachedNetworkCall = it }
    }

    private fun requireHostVersion() {
        val actual = HostRuntime.versionCode
        if (actual != SUPPORTED_HOST_VERSION) {
            throw IllegalStateException(
                "精灵宿主接口仅适配宿主 $SUPPORTED_HOST_VERSION，当前为 $actual",
            )
        }
    }

    private fun awaitNetworkDepend(holderClass: Class<*>, dependClass: Class<*>): Any {
        val deadline = System.currentTimeMillis() + DEPEND_WAIT_TIMEOUT_MS
        while (true) {
            val holder = holderClass.getField(DEPEND_HOLDER_INSTANCE).get(null)
            val depend =
                if (holder == null) {
                    null
                } else {
                    holderClass.getField(NETWORK_DEPEND_FIELD).get(holder)
                }
            if (holder != null && depend != null && dependClass.isInstance(depend)) {
                return depend
            }
            if (System.currentTimeMillis() >= deadline) {
                throw IllegalStateException("宿主网络依赖未就绪（等待 ${DEPEND_WAIT_TIMEOUT_MS}ms）")
            }
            try {
                Thread.sleep(DEPEND_WAIT_INTERVAL_MS)
            } catch (e: InterruptedException) {
                Thread.currentThread().interrupt()
                throw IllegalStateException("等待宿主网络依赖时被中断", e)
            }
        }
    }

    private fun intRef(ref: Any?): Int {
        val value = ref ?: throw IllegalStateException("响应状态引用为空")
        return value.javaClass.getField("element").getInt(value)
    }

    private fun objectRef(ref: Any?): Any? {
        val value = ref ?: return null
        return value.javaClass.getField("element").get(value)
    }
}
