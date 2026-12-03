package com.tiantong.spark.tools.features.comment.bridge

import com.tiantong.spark.tools.core.DexKitSupport
import com.tiantong.spark.tools.core.ToolHostRuntime
import com.tiantong.spark.tools.core.ToolModLog
import com.tiantong.spark.tools.core.ToolReflect
import com.tiantong.spark.tools.features.comment.resolver.CommentResolver
import com.tiantong.spark.tools.features.video.resolver.VideoResolver
import org.json.JSONArray
import org.json.JSONObject
import java.lang.reflect.Modifier
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

object CommentBridge {
    private const val COMMENT_ITEM_LIST = "com.ss.android.ugc.aweme.comment.model.CommentItemList"
    private const val PAGE_NET_REQUEST = "com.ss.android.ugc.aweme.comment.data.list.CommentListPageNetRequest"

    private val COMMENT_FIELDS =
        listOf(
            "cid",
            "text",
            "diggCount",
            "createTime",
            "ipLabel",
            "replyCommentTotal",
            "isAuthorDigged",
            "replyId",
            "replyToReplyId",
            "replyToUserId",
            "replyToUserName",
            "rootCommentId",
        )

    fun getCommentsJson(
        awemeId: String,
        cursor: Long,
        count: Int,
        keyword: String = "",
    ): String {
        if (awemeId.isBlank()) return errorJson("视频 ID 为空")

        val commentItemList =
            fetchCommentListNetwork(awemeId, cursor, count)
                ?: return errorJson("评论列表获取失败")

        return runCatching { extractCommentList(commentItemList, keyword) }
            .getOrElse { errorJson("评论数据解析失败: $it") }
    }

    fun getCommentRepliesJson(
        awemeId: String,
        commentId: String,
        cursor: Long,
        count: Int,
        keyword: String = "",
    ): String {
        if (awemeId.isBlank()) return errorJson("视频 ID 为空")
        if (commentId.isBlank()) return errorJson("评论 ID 为空")

        val commentItemList =
            fetchReplyListNetwork(awemeId, commentId, cursor, count)
                ?: return errorJson("回复列表获取失败")

        return runCatching { extractCommentList(commentItemList, keyword) }
            .getOrElse { errorJson("回复数据解析失败: $it") }
    }

    private fun fetchCommentListNetwork(
        awemeId: String,
        cursor: Long,
        count: Int,
    ): Any? =
        runCatching {
            val pageReqCls = Class.forName(PAGE_NET_REQUEST, false, ToolHostRuntime.requireClassLoader())
            val pageReq = pageReqCls.getDeclaredConstructor().newInstance()

            val fetchMethod =
                pageReqCls.declaredMethods.firstOrNull { m ->
                    m.parameterTypes.size == 4 &&
                        m.parameterTypes[1] == Long::class.javaPrimitiveType &&
                        m.parameterTypes[2] == Int::class.javaPrimitiveType &&
                        m.parameterTypes[3] == Boolean::class.javaPrimitiveType &&
                        m.returnType.name.contains("Observable")
                } ?: run {
                    ToolModLog.e("一级评论：执行方法未定位（4 参返回 Observable）")
                    return null
                }

            val context =
                buildRequestContext(fetchMethod.parameterTypes[0], awemeId)
                    ?: run {
                        ToolModLog.e("一级评论：请求上下文构造失败")
                        return null
                    }

            val observable = fetchMethod.invoke(pageReq, context, cursor, count, false) ?: return null
            val baseResponse = blockAndGet(observable) ?: return null
            ToolReflect.field(baseResponse, "data")
        }.getOrElse {
            ToolModLog.e("一级评论网络请求异常", it)
            null
        }

    private fun buildRequestContext(
        contextType: Class<*>,
        awemeId: String,
    ): Any? {
        val bagCtor =
            contextType.declaredConstructors.firstOrNull { it.parameterTypes.size == 1 }
                ?: return null
        val bag = bagCtor.parameterTypes[0].getDeclaredConstructor().newInstance()
        setAllStringFields(bag, awemeId)
        return bagCtor.newInstance(bag)
    }

    private fun fetchReplyListNetwork(
        awemeId: String,
        commentId: String,
        cursor: Long,
        count: Int,
    ): Any? =
        runCatching {
            val fetcher =
                CommentResolver.resolveReplyFetcher()
                    ?: return null.also { ToolModLog.e("子评论：拉取方法未定位") }

            val paramType = fetcher.parameterTypes.first()
            val params = paramType.getDeclaredConstructor().newInstance()

            var commentIdSet = false
            var cursorSet = false
            var countSet = false
            var contextField: java.lang.reflect.Field? = null
            for (field in ToolReflect.fieldsOf(paramType).values) {
                when {
                    !commentIdSet && field.type == String::class.java -> {
                        field.set(params, commentId)
                        commentIdSet = true
                    }

                    !cursorSet && field.type == java.lang.Long::class.java -> {
                        field.set(params, java.lang.Long.valueOf(cursor))
                        cursorSet = true
                    }

                    !countSet && field.type == java.lang.Integer::class.java -> {
                        field.set(params, java.lang.Integer.valueOf(count))
                        countSet = true
                    }

                    contextField == null && ToolReflect.fieldsOf(field.type).values.any { it.type.name == DexKitSupport.FEED_AWEME } -> {
                        contextField = field
                    }
                }
            }
            if (!commentIdSet || !cursorSet || !countSet) {
                ToolModLog.e("子评论：参数字段定位不全 id=$commentIdSet cursor=$cursorSet count=$countSet")
                return null
            }

            if (contextField != null) {
                val wrapper = contextField.type.getDeclaredConstructor().newInstance()
                val awemeField =
                    ToolReflect
                        .fieldsOf(wrapper.javaClass)
                        .values
                        .first { it.type.name == DexKitSupport.FEED_AWEME }
                val aweme = fetchAweme(awemeId)
                if (aweme != null) {
                    awemeField.set(wrapper, aweme)
                    contextField.set(params, wrapper)
                } else {
                    ToolModLog.w("子评论：视频对象获取失败，缺视频上下文继续尝试")
                }
            }

            val fetcherInstance =
                if (Modifier.isStatic(fetcher.modifiers)) {
                    null
                } else {
                    fetcher.declaringClass.getDeclaredConstructor().newInstance()
                }
            val raw =
                invokeSuspend(fetcher, fetcherInstance, listOf(params))
                    ?: return null.also { ToolModLog.e("子评论：挂起调用无结果") }

            if (raw.javaClass.name != COMMENT_ITEM_LIST) {
                ToolModLog.e("子评论：结果类型异常（${raw.javaClass.name}）")
                return null
            }
            raw
        }.getOrElse {
            ToolModLog.e("子评论网络请求异常", it)
            null
        }

    private val awemeContextCache =
        java.util.Collections.synchronizedMap(
            object : LinkedHashMap<String, Any>(16, 0.75f, true) {
                override fun removeEldestEntry(eldest: Map.Entry<String, Any>): Boolean = size > 32
            },
        )

    private fun fetchAweme(awemeId: String): Any? {
        awemeContextCache[awemeId]?.let { return it }
        val method = VideoResolver.resolveDetailMethod() ?: return null
        val aweme = runCatching { method.invoke(null, awemeId, "") }.getOrNull() ?: return null
        awemeContextCache[awemeId] = aweme
        return aweme
    }

    private fun invokeSuspend(
        method: java.lang.reflect.Method,
        instance: Any?,
        args: List<Any?>,
    ): Any? {
        val classLoader = method.declaringClass.classLoader
        val continuationType = method.parameterTypes.last()

        val hostEmptyContext =
            runCatching {
                classLoader
                    ?.loadClass("kotlin.coroutines.EmptyCoroutineContext")
                    ?.getField("INSTANCE")
                    ?.get(null)
            }.getOrNull()

        var outcome: Any? = null
        val latch = java.util.concurrent.CountDownLatch(1)

        val continuation =
            java.lang.reflect.Proxy.newProxyInstance(
                continuationType.classLoader,
                arrayOf(continuationType),
            ) { _, m, a ->
                when (m.name) {
                    "resumeWith" -> {
                        outcome = a[0]
                        latch.countDown()
                        null
                    }

                    "getContext" -> {
                        hostEmptyContext
                    }

                    else -> {
                        null
                    }
                }
            }

        val direct =
            runCatching { method.invoke(instance, *args.toTypedArray(), continuation) }
                .getOrElse {
                    ToolModLog.e("子评论：挂起方法调用异常", it.cause ?: it)
                    return null
                }
        val suspended = direct is Enum<*> && direct.name == "COROUTINE_SUSPENDED"
        if (!suspended) return direct

        if (!latch.await(30, java.util.concurrent.TimeUnit.SECONDS)) {
            ToolModLog.e("子评论：挂起调用超时")
            return null
        }
        return outcome
    }

    private fun setAllStringFields(
        target: Any,
        value: String,
    ) {
        var current: Class<*>? = target.javaClass
        while (current != null && current != Any::class.java) {
            for (field in current.declaredFields) {
                if (Modifier.isStatic(field.modifiers)) continue
                if (field.type == String::class.java) {
                    field.isAccessible = true
                    runCatching { field.set(target, value) }
                }
            }
            current = current.superclass
        }
    }

    private fun blockAndGet(observable: Any): Any? {
        val latch = java.util.concurrent.CountDownLatch(1)
        val result = arrayOfNulls<Any>(1)

        val subscribeMethod =
            observable.javaClass.methods.firstOrNull { m ->
                m.name == "subscribe" && m.parameterTypes.size == 2
            } ?: observable.javaClass.methods.firstOrNull { m ->
                m.name == "subscribe" && m.parameterTypes.size == 1
            } ?: return null

        val consumerClass =
            Class.forName(
                "io.reactivex.functions.Consumer",
                false,
                observable.javaClass.classLoader,
            )
        val onNext =
            java.lang.reflect.Proxy.newProxyInstance(
                consumerClass.classLoader,
                arrayOf(consumerClass),
            ) { _, _, args ->
                result[0] = args[0]
                latch.countDown()
                null
            }
        val onError =
            java.lang.reflect.Proxy.newProxyInstance(
                consumerClass.classLoader,
                arrayOf(consumerClass),
            ) { _, _, args ->
                ToolModLog.e("Observable error: ${args[0]}")
                latch.countDown()
                null
            }

        if (subscribeMethod.parameterTypes.size == 2) {
            subscribeMethod.invoke(observable, onNext, onError)
        } else {
            subscribeMethod.invoke(observable, onNext)
        }

        latch.await(30, java.util.concurrent.TimeUnit.SECONDS)
        return result[0]
    }

    private fun extractCommentList(
        commentItemList: Any,
        keyword: String,
    ): String {
        val json = JSONObject()
        json.put("ok", true)

        ToolReflect.field(commentItemList, "cursor")?.let { json.put("nextCursor", it.toString().toLongOrNull() ?: it) }
        ToolReflect.field(commentItemList, "hasMore")?.let { json.put("hasMore", it) }

        val items = ToolReflect.field(commentItemList, "items") as? List<*>
        val arr = JSONArray()
        items?.forEach { item ->
            item
                ?.let { runCatching { extractComment(it) }.getOrNull() }
                ?.let { json ->
                    if (keyword.isEmpty() || json.optString("text").contains(keyword, ignoreCase = true)) {
                        arr.put(json)
                    }
                }
        }
        json.put("comments", arr)
        return json.toString()
    }

    private fun extractComment(comment: Any): JSONObject {
        val json = JSONObject()
        for (name in COMMENT_FIELDS) {
            when (val value = ToolReflect.field(comment, name)) {
                null -> {
                    Unit
                }

                is String -> {
                    if (value.isNotEmpty()) json.put(name, value)
                }

                is Number -> {
                    if (name == "createTime") {
                        json.put(name, formatTime(value.toLong()))
                    } else {
                        json.put(name, value)
                    }
                }

                is Boolean -> {
                    json.put(name, value)
                }
            }
        }

        extractImageUrls(ToolReflect.field(comment, "imageList"))?.let { json.put("imageList", it) }
        ToolReflect.field(comment, "emoji")?.let { emoji ->
            firstUrlModelUrls(emoji)?.let { json.put("emoji", it) }
        }

        ToolReflect.field(comment, "commentUser")?.let { author ->
            for (name in listOf("nickname", "uid", "secUid")) {
                (ToolReflect.field(author, name) as? String)?.takeIf { it.isNotEmpty() }?.let { json.put(name, it) }
            }
        }

        extractMentionedUsers(comment)?.let { json.put("mentionedUsers", it) }

        extractTextExtras(comment)?.let { json.put("textExtras", it) }

        extractObjectFields(comment)?.let { json.put("objectFields", it) }

        (ToolReflect.field(comment, "replyComments") as? List<*>)?.takeIf { it.isNotEmpty() }?.let { replies ->
            val arr = JSONArray()
            for (reply in replies) reply?.let { arr.put(extractComment(it)) }
            json.put("replyComments", arr)
        }
        return json
    }

    private fun extractImageUrls(images: Any?): JSONArray? {
        val list = images as? List<*> ?: return null
        val arr = JSONArray()
        for (image in list) {
            image ?: continue
            firstUrlModelUrls(image)?.let { arr.put(it) }
        }
        return arr.takeIf { it.length() > 0 }
    }

    private fun firstUrlModelUrls(holder: Any): JSONArray? {
        for (field in ToolReflect.fieldsOf(holder.javaClass).values) {
            if (!field.type.name.endsWith("UrlModel")) continue
            val media = runCatching { field.get(holder) }.getOrNull() ?: continue
            val urls = ToolReflect.field(media, "urlList") as? List<*> ?: continue
            if (urls.isEmpty()) continue
            val arr = JSONArray()
            for (url in urls) arr.put(url.toString())
            return arr
        }
        return null
    }

    private fun extractMentionedUsers(comment: Any): JSONArray? {
        val extras = ToolReflect.field(comment, "textExtra") as? List<*> ?: return null
        val arr = JSONArray()
        for (extra in extras) {
            extra ?: continue
            if ((ToolReflect.field(extra, "type") as? Number)?.toInt() != 0) continue
            val item = JSONObject()
            for (name in listOf("userId", "secUid", "userUniqueId", "nickname")) {
                (ToolReflect.field(extra, name) as? String)?.takeIf { it.isNotEmpty() }?.let { item.put(name, it) }
            }
            if (item.length() > 0) arr.put(item)
        }
        return arr.takeIf { it.length() > 0 }
    }

    private fun extractTextExtras(comment: Any): JSONArray? {
        val extras = ToolReflect.field(comment, "textExtra") as? List<*> ?: return null
        val arr = JSONArray()
        for (extra in extras) {
            extra ?: continue
            val item = JSONObject()
            for ((name, _, value) in ToolReflect.valuesOf(extra)) {
                when (value) {
                    is Number -> item.put(name, value)
                    is String -> if (value.isNotEmpty()) item.put(name, value)
                }
            }
            if (item.length() > 0) arr.put(item)
        }
        return arr.takeIf { it.length() > 0 }
    }

    private fun extractObjectFields(comment: Any): JSONObject? {
        val out = JSONObject()
        for ((name, _, value) in ToolReflect.valuesOf(comment)) {
            if (value == null || value is String || value is Number || value is Boolean) continue
            if (value is Collection<*> || value is Map<*, *>) continue
            val entry = JSONObject().put("class", value.javaClass.name)
            for ((subName, _, subValue) in ToolReflect.valuesOf(value)) {
                if (subValue is String && subValue.isNotEmpty() && subValue.length <= 120) {
                    entry.put(subName, subValue)
                }
            }
            out.put(name, entry)
        }
        return out.takeIf { it.length() > 0 }
    }

    private fun formatTime(seconds: Long): String =
        SimpleDateFormat("yyyy-MM-dd HH:mm:ss", Locale.getDefault()).format(Date(seconds * 1000))

    private fun errorJson(message: String): String = JSONObject().put("ok", false).put("error", message).toString()
}
