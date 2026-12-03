package com.tiantong.spark.host.im

import com.tiantong.spark.core.HostRuntime
import com.tiantong.spark.core.ModLog
import com.tiantong.spark.core.Reflect
import com.tiantong.spark.host.account.AccountBridge
import org.json.JSONArray
import org.json.JSONObject

object ImMsgBridge {
    private const val SDK_MANAGER = "com.bytedance.ies.im.core.sdk.SDKManager"
    private const val SDK_CONTEXT = "com.bytedance.im.core.mi.IMSdkContext"

    private const val CONV_LIST_API = "com.bytedance.ies.im.core.api.client.ConversationListModel"
    private const val TEXT_CONTENT = "com.ss.android.ugc.aweme.im.sdk.chat.model.TextContent"
    private const val GSON_UTIL = "com.bytedance.ies.im.core.api.utils.GsonUtil"
    private const val MULTI_INSTANCE_HELPER = "com.bytedance.ies.im.core.sdk.MultiInstanceHelperKt"
    private const val MESSAGE_UTILS = "com.bytedance.im.core.internal.utils.IMessageUtils"
    private const val MESSAGE_MODEL = "com.bytedance.im.core.model.Message"
    private const val REQUEST_LISTENER = "com.bytedance.im.core.client.callback.IRequestListener"

    private const val REFERENCE_INFO = "com.bytedance.im.core.proto.ReferenceInfo"

    private const val MSG_TYPE_TEXT = 7

    private const val MSG_TYPE_IMAGE = 27

    private const val MSG_TYPE_EMOJI = 5

    private const val EMOJI_CONTENT =
        "com.ss.android.ugc.aweme.im.sdk.chat.model.StickerEmojiContent"

    private const val SEND_TIMEOUT_SEC = 15L

    private const val MAX_PAGE_SIZE = 200

    fun getMessagesJson(
        conversationId: String,
        cursor: Long?,
        limit: Int,
        msgTypes: List<Int> = emptyList(),
        sender: String = "",
        keyword: String = "",
    ): String {
        if (conversationId.isBlank()) return errorJson("会话 ID 为空")
        if (AccountBridge.getCurrentUserId().isNullOrBlank()) return errorJson("未登录")

        val pageSize = limit.coerceIn(1, MAX_PAGE_SIZE)
        val dao = resolveMsgDao() ?: return errorJson("消息数据层获取失败（IM 未初始化）")
        val daoClass = dao.javaClass

        val messages: List<*> =
            runCatching {
                if (cursor == null || cursor <= 0L) {
                    daoClass.methods
                        .firstOrNull {
                            it.name == "initMessageList" && it.parameterTypes.size == 2 &&
                                it.parameterTypes[0] == String::class.java
                        }?.invoke(dao, conversationId, pageSize) as? List<*>
                } else {
                    daoClass.methods
                        .firstOrNull {
                            it.name == "queryOlderMessageList" && it.parameterTypes.size == 4
                        }?.invoke(dao, conversationId, cursor, 0L, pageSize) as? List<*>
                }
            }.getOrElse {
                ModLog.e("getMessages 查询失败", it)
                null
            } ?: return errorJson("消息查询失败（DAO 方法未定位）")

        val ordered = messages.filterNotNull().reversed()
        val arr = JSONArray()
        for (msg in ordered) {
            runCatching { extractMessage(msg) }
                .getOrNull()
                ?.let { json ->
                    if (matchesMessage(json, msgTypes, sender, keyword)) arr.put(json)
                }
        }

        val out = JSONObject().put("ok", true).put("conversationId", conversationId)
        if (cursor != null && cursor > 0) out.put("cursor", cursor)
        out.put("count", arr.length())

        val hasMore = ordered.size >= pageSize
        out.put("hasMore", hasMore)
        ordered.firstOrNull()?.let { oldest ->
            (Reflect.getter(oldest, "getOrderIndex") as? Number)?.let {
                if (hasMore) out.put("nextCursor", it.toLong())
            }
        }
        out.put("messages", arr)
        return out.toString()
    }

    private fun matchesMessage(
        json: JSONObject,
        msgTypes: List<Int>,
        sender: String,
        keyword: String,
    ): Boolean {
        if (msgTypes.isNotEmpty() && json.optInt("msgType") !in msgTypes) return false
        if (sender.isNotEmpty() && json.optString("sender") != sender) return false
        if (keyword.isNotEmpty() && !json.optString("text").contains(keyword, ignoreCase = true)) return false
        return true
    }

    private fun resolveMsgDao(): Any? {
        val sdkClient = imSdkClient() ?: return null

        val context = clientContext(sdkClient) ?: return null
        val daoService = Reflect.getter(context, "getIIMSdkDaoService") ?: return null
        return Reflect.getter(daoService, "getIMMsgDaoDelegate")
    }

    fun sendTextJson(
        conversationId: String,
        text: String,
        quoteMessageId: Long,
        quoteNickname: String,
        timeoutSec: Int = SEND_TIMEOUT_SEC.toInt(),
    ): String {
        if (conversationId.isBlank()) return errorJson("会话 ID 为空")
        if (text.isBlank()) return errorJson("消息内容为空")
        if (AccountBridge.getCurrentUserId().isNullOrBlank()) return errorJson("未登录")

        val conversation =
            resolveConversation(conversationId)
                ?: return errorJson("会话不存在或未加载（conversationId=$conversationId）")

        return runCatching {
            var referenceInfoToAttach: Any? = null

            val contentClass = Class.forName(TEXT_CONTENT, false, HostRuntime.requireClassLoader())
            val content = contentClass.getDeclaredConstructor().newInstance()
            val setText =
                contentClass.methods.firstOrNull { it.name == "setText" && it.parameterCount == 1 }
                    ?: return errorJson("文本 setter 未找到")
            setText.invoke(content, text)

            if (quoteMessageId > 0) {
                val quoted =
                    findMessageById(conversationId, quoteMessageId)
                        ?: return errorJson("被引用消息不存在（messageId=$quoteMessageId）")
                val quotedContent = Reflect.getter(quoted, "getContent")?.toString() ?: ""
                val senderUid = (Reflect.getter(quoted, "getSender") as? Number)?.toLong() ?: 0L

                val nickname = quoteNickname
                val hintJson =
                    JSONObject()
                        .put("content", runCatching { JSONObject(quotedContent).optString("text") }.getOrDefault(""))
                        .put("is_edit", false)
                        .put("itemId", "")
                        .put("nickname", nickname)
                        .put("refmsg_content", quotedContent)

                val refInfoClass = Class.forName(REFERENCE_INFO, false, HostRuntime.requireClassLoader())
                val builderClass = refInfoClass.declaredClasses.first { it.simpleName == "Builder" }
                val refBuilder = builderClass.getDeclaredConstructor().newInstance()
                builderClass.methods
                    .first { it.name == "referenced_message_id" && it.parameterCount == 1 }
                    .invoke(refBuilder, java.lang.Long.valueOf(quoteMessageId))
                builderClass.methods
                    .first { it.name == "hint" && it.parameterCount == 1 }
                    .invoke(refBuilder, hintJson.toString())
                builderClass.methods
                    .first { it.name == "ref_message_type" && it.parameterCount == 1 }
                    .invoke(refBuilder, java.lang.Long.valueOf(MSG_TYPE_TEXT.toLong()))
                referenceInfoToAttach =
                    builderClass.methods
                        .first { it.name == "build" && it.parameterCount == 0 }
                        .invoke(refBuilder)
            }

            val gsonClass = Class.forName(GSON_UTIL, false, HostRuntime.requireClassLoader())
            val gson = gsonClass.getDeclaredField("INSTANCE").get(null)!!
            val toJson =
                gsonClass.methods.firstOrNull {
                    it.name == "toJson" && it.parameterCount == 1
                } ?: return errorJson("消息序列化方法未找到")
            val contentJson = toJson.invoke(gson, content) as String

            val builder = createMessageBuilder() ?: return errorJson("消息构造器获取失败")
            val buildMethods = builder.javaClass.methods
            buildMethods
                .first { it.name == "conversation" && it.parameterCount == 1 }
                .invoke(builder, conversation)
            buildMethods
                .first { it.name == "msgType" && it.parameterCount == 1 }
                .invoke(builder, MSG_TYPE_TEXT)
            buildMethods
                .first { it.name == "content" && it.parameterCount == 1 }
                .invoke(builder, contentJson)
            val message =
                buildMethods
                    .first { it.name == "build" && it.parameterCount == 0 }
                    .invoke(builder) ?: return errorJson("消息构造失败")

            Reflect.fieldsOf(message.javaClass)["contentObj"]?.set(message, content)
            Reflect.fieldsOf(message.javaClass)["contentUpdateFrom"]?.set(message, "message_builder")

            referenceInfoToAttach?.let {
                Reflect.fieldsOf(message.javaClass)["referenceInfo"]?.set(message, it)
            }

            val now = System.currentTimeMillis()

            @Suppress("UNCHECKED_CAST")
            val ext = Reflect.getter(message, "getExt") as? MutableMap<String, String>
            ext?.put("old_client_message_id", now.toString())
            ext?.put("im_client_send_msg_time", now.toString())
            ext?.put("a:ntp_ready", "0")

            val utils = messageUtils() ?: return errorJson("消息发送工具获取失败")

            val listener = SendListener(
                Class.forName(REQUEST_LISTENER, false, HostRuntime.requireClassLoader()),
                timeoutSec.coerceIn(3, 120).toLong(),
            )
            val sendMethod =
                utils.javaClass.methods.firstOrNull {
                    it.name == "sendMessage" && it.parameterCount == 3
                } ?: return errorJson("发送方法未找到")
            sendMethod.invoke(utils, message, HashMap<String, String>(), listener.proxy)

            listener.await()?.let { return errorJson(it) }

            val sent = listener.sentMessage ?: message
            val msgId = (Reflect.getter(sent, "getMsgId") as? Number)?.toLong() ?: 0L
            JSONObject()
                .put("ok", true)
                .put("conversationId", conversationId)
                .put("uuid", Reflect.getter(message, "getUuid")?.toString() ?: "")
                .put("msgId", msgId)
                .put("text", text)
                .toString()
        }.getOrElse {
            ModLog.e("sendText 失败", it)
            errorJson("发送异常: ${it.cause ?: it}")
        }
    }

    fun sendEmojiJson(
        conversationId: String,
        contentJson: String,
        timeoutSec: Int = SEND_TIMEOUT_SEC.toInt(),
    ): String {
        if (conversationId.isBlank()) return errorJson("会话 ID 为空")
        if (contentJson.isBlank()) return errorJson("表情内容为空")
        if (AccountBridge.getCurrentUserId().isNullOrBlank()) return errorJson("未登录")

        val conversation =
            resolveConversation(conversationId)
                ?: return errorJson("会话不存在或未加载（conversationId=$conversationId）")

        return runCatching {

            val contentObj =
                runCatching {
                    val contentClass = Class.forName(EMOJI_CONTENT, false, HostRuntime.requireClassLoader())
                    val gsonClass = Class.forName(GSON_UTIL, false, HostRuntime.requireClassLoader())
                    val gson = gsonClass.getDeclaredField("INSTANCE").get(null)!!
                    gsonClass.methods
                        .first {
                            it.name == "fromJson" && it.parameterCount == 2 &&
                                it.parameterTypes[0] == String::class.java
                        }.invoke(gson, contentJson, contentClass)
                }.getOrNull()

            val builder = createMessageBuilder() ?: return errorJson("消息构造器获取失败")
            val buildMethods = builder.javaClass.methods
            buildMethods.first { it.name == "conversation" && it.parameterCount == 1 }.invoke(builder, conversation)
            buildMethods.first { it.name == "msgType" && it.parameterCount == 1 }.invoke(builder, MSG_TYPE_EMOJI)
            buildMethods.first { it.name == "content" && it.parameterCount == 1 }.invoke(builder, contentJson)
            val message =
                buildMethods.first { it.name == "build" && it.parameterCount == 0 }.invoke(builder)
                    ?: return errorJson("消息构造失败")

            if (contentObj != null) {
                Reflect.fieldsOf(message.javaClass)["contentObj"]?.set(message, contentObj)
                Reflect.fieldsOf(message.javaClass)["contentUpdateFrom"]?.set(message, "message_builder")
            }

            val now = System.currentTimeMillis()

            @Suppress("UNCHECKED_CAST")
            val ext = Reflect.getter(message, "getExt") as? MutableMap<String, String>
            ext?.put("old_client_message_id", now.toString())
            ext?.put("im_client_send_msg_time", now.toString())
            ext?.put("a:ntp_ready", "0")

            val utils = messageUtils() ?: return errorJson("消息发送工具获取失败")
            val listener = SendListener(
                Class.forName(REQUEST_LISTENER, false, HostRuntime.requireClassLoader()),
                timeoutSec.coerceIn(3, 120).toLong(),
            )
            val sendMethod =
                utils.javaClass.methods.firstOrNull { it.name == "sendMessage" && it.parameterCount == 3 }
                    ?: return errorJson("发送方法未找到")
            sendMethod.invoke(utils, message, HashMap<String, String>(), listener.proxy)
            listener.await()?.let { return errorJson(it) }

            val sent = listener.sentMessage ?: message
            val msgId = (Reflect.getter(sent, "getMsgId") as? Number)?.toLong() ?: 0L
            JSONObject()
                .put("ok", true)
                .put("conversationId", conversationId)
                .put("msgId", msgId)
                .put("emoji", true)
                .toString()
        }.getOrElse {
            ModLog.e("sendEmoji 失败", it)
            errorJson("发送异常: ${it.cause ?: it}")
        }
    }

    private const val PHOTO_PARAM = "com.ss.android.ugc.aweme.im.service.model.PhotoParam"
    private const val IM_SERVICE_MANAGER = "com.ss.android.ugc.aweme.im.sdk.service.IMServiceManager"
    private const val CHAT_ROOM_SERVICE = "com.ss.android.ugc.aweme.im.internal.IChatRoomService"

    private fun mimeFor(path: String): String =
        when (path.substringAfterLast('.', "").lowercase()) {
            "png" -> "image/png"
            "gif" -> "image/gif"
            "webp" -> "image/webp"
            else -> "image/jpeg"
        }

    private const val MODIFY_MSG_PROPERTY_MSG = "com.bytedance.im.core.model.ModifyMsgPropertyMsg"
    private const val LOCAL_PROPERTY_ITEM = "com.bytedance.im.core.model.LocalPropertyItem"

    private const val PROPERTY_KEY_PREFIX = "se:"

    private fun resolveConversation(conversationId: String): Any? {
        val apiClass = Class.forName(CONV_LIST_API, false, HostRuntime.requireClassLoader())
        val companion = apiClass.getDeclaredField("Companion").get(null)!!
        val inst = Reflect.getter(companion, "inst") ?: return null
        return Reflect.method(inst.javaClass, "getConversation", 1)?.invoke(inst, conversationId)
    }

    private fun createMessageBuilder(): Any? {
        val client = imSdkClient() ?: return null
        val beanService = Reflect.getter(client, "getBeanCreateService") ?: return null
        return Reflect.getter(beanService, "createMessageBuilder")
    }

    private fun isTypingRequestClass(type: Class<*>): Boolean {
        if (runCatching { type.getDeclaredConstructor() }.isFailure) return false
        val fields = Reflect.fieldsOf(type).values
        val intCount = fields.count { it.type == Int::class.javaPrimitiveType }
        val stringCount = fields.count { it.type == String::class.java }
        val otherCount =
            fields.count {
                it.type != Int::class.javaPrimitiveType && it.type != String::class.java &&
                    java.io.Serializable::class.java.isAssignableFrom(it.type)
            }
        return intCount == 4 && stringCount == 1 && otherCount == 1
    }

    private fun messageUtils(): Any? =
        Class
            .forName(MULTI_INSTANCE_HELPER, false, HostRuntime.requireClassLoader())
            .methods
            .firstOrNull {
                java.lang.reflect.Modifier
                    .isStatic(it.modifiers) &&
                    it.parameterCount == 0 && it.returnType.name == MESSAGE_UTILS
            }?.invoke(null)

    private class SendListener(
        type: Class<*>,
        private val timeoutSec: Long,
    ) {
        private val latch = java.util.concurrent.CountDownLatch(1)

        @Volatile
        var error: String? = null
            private set

        @Volatile
        var sentMessage: Any? = null
            private set

        val proxy: Any =
            java.lang.reflect.Proxy.newProxyInstance(
                type.classLoader,
                arrayOf(type),
            ) { _, m, args ->
                when (m.name) {
                    "onSuccess" -> sentMessage = args?.firstOrNull()

                    "onFailure" -> error = "IM 返回失败"

                    else -> return@newProxyInstance null
                }

                latch.countDown()
                null
            }

        fun await(): String? {
            if (!latch.await(timeoutSec, java.util.concurrent.TimeUnit.SECONDS)) {
                return "发送回调超时（${timeoutSec}s）"
            }
            return error
        }
    }

    private fun findMessageById(
        conversationId: String,
        messageId: Long,
    ): Any? {
        val dao = resolveMsgDao() ?: return null
        return runCatching {
            @Suppress("UNCHECKED_CAST")
            val msgs =
                dao.javaClass.methods
                    .firstOrNull {
                        it.name == "getMsgByServerIdList" && it.parameterCount == 1
                    }?.invoke(dao, listOf(messageId)) as? List<*>
            msgs?.firstOrNull { msg ->
                msg != null && Reflect.getter(msg, "getConversationId")?.toString() == conversationId
            }
        }.getOrNull()
    }

    private fun imSdkClient(): Any? {
        val sdkClass = Class.forName(SDK_MANAGER, false, HostRuntime.requireClassLoader())
        val instance = sdkClass.getDeclaredField("INSTANCE").get(null)!!
        return Reflect.getter(instance, "getImSdkClient")
    }

    private fun clientContext(client: Any): Any? =
        client.javaClass.methods
            .firstOrNull {
                it.parameterCount == 0 && it.returnType.name == SDK_CONTEXT
            }?.invoke(client)

    private fun isRecalledByExt(msg: Any): Boolean {
        val extMap =
            (Reflect.getter(msg, "getExt") as? Map<*, *>)
                ?.mapKeys { it.key?.toString() ?: "" } ?: return false
        return extMap["s:is_recalled"] == "true" || extMap["s:recalled"] == "true"
    }

    private fun extractMessage(msg: Any): JSONObject {
        val json = JSONObject()
        json.put("uuid", Reflect.getter(msg, "getUuid")?.toString() ?: "")
        (Reflect.getter(msg, "getMsgId") as? Number)?.let { json.put("msgId", it.toLong()) }
        json.put("msgType", (Reflect.getter(msg, "getMsgType") as? Number)?.toInt() ?: 0)
        (Reflect.getter(msg, "getCreatedAt") as? Number)?.takeIf { it.toLong() > 0 }?.let {
            json.put("createdAt", it.toLong())
            json.put("time", formatTime(it.toLong() / 1000))
        }
        (Reflect.getter(msg, "getSender") as? Number)?.let { json.put("sender", it.toLong()) }
        (Reflect.getter(msg, "isSelf") as? Boolean)?.let { json.put("isSelf", it) }
        (Reflect.getter(msg, "getMsgStatus") as? Number)?.let { json.put("msgStatus", it.toInt()) }
        (Reflect.getter(msg, "getReadStatus") as? Number)?.let { json.put("readStatus", it.toInt()) }
        if (isRecalledByExt(msg)) {
            json.put("recalled", true)
        }
        (Reflect.getter(msg, "getOrderIndex") as? Number)?.let { json.put("orderIndex", it.toLong()) }

        Reflect.field(msg, "referenceInfo")?.let { ref ->
            (Reflect.field(ref, "referenced_message_id") as? Long)?.takeIf { it > 0 }?.let {
                json.put("quoteMessageId", it)
            }
            (Reflect.field(ref, "hint") as? String)?.let { h ->
                runCatching { JSONObject(h).optString("content") }
                    .getOrNull()
                    ?.takeIf { it.isNotEmpty() }
                    ?.let { json.put("quoteContent", it) }
            }
        }

        val content = Reflect.getter(msg, "getContent")?.toString() ?: ""
        if (content.isNotEmpty()) {
            val parsed = runCatching { JSONObject(content) }.getOrNull()
            if (parsed != null) {
                json.put("contentType", parsed.optInt("type", 0))

                val quoteId = parsed.optLong("quote_message_id", 0L)
                if (quoteId > 0) json.put("quoteMessageId", quoteId)

                val msgType = json.optInt("msgType")
                when (msgType) {

                    7 -> {
                        parsed.optString("text").takeIf { it.isNotEmpty() }?.let { json.put("text", it) }
                    }

                    MSG_TYPE_IMAGE -> {
                        parsed.optJSONObject("resource_url")?.let { res ->
                            val meta = JSONObject()
                            for (k in listOf("md5", "oid", "skey", "width", "height", "data_size")) {
                                if (res.has(k)) meta.put(k, res.opt(k))
                            }
                            json.put("image", meta)
                        }
                        parsed.optString("inline_pic").takeIf { it.isNotEmpty() }?.let {
                            json.put("inlinePicBase64", it.take(64) + "…（${it.length} 字符）")
                        }
                        json.put("isLongPic", parsed.optBoolean("is_long_pic", false))
                    }

                    5 -> {
                        json.put("stickerId", parsed.optString("id"))
                        for (k in listOf("width", "height", "display_name", "emoji_source")) {
                            val v = parsed.opt(k)
                            if (v != null && v.toString().isNotEmpty()) json.put(k, v)
                        }
                    }

                    8, 105, 110 -> {
                        parsed.optString("aweme_title").takeIf { it.isNotEmpty() }?.let { json.put("title", it) }
                        parsed.optString("content_name").takeIf { it.isNotEmpty() }?.let { json.put("contentName", it) }
                        parsed.optString("comment").takeIf { it.isNotEmpty() }?.let { json.put("comment", it) }

                        for (resKey in listOf("cover_url", "image_url", "resource_url")) {
                            parsed.optJSONObject(resKey)?.let { res ->
                                val url =
                                    res.optJSONArray("url_list")?.optString(0)
                                        ?: res.optJSONObject("url_list")?.optString("url")
                                url?.takeIf { it.isNotEmpty() }?.let { json.put("cover", it) }
                            }
                        }
                        parsed.optString("schema")?.let { if (it.isNotEmpty()) json.put("schema", it) }
                    }

                    else -> {
                        val extra = JSONObject()
                        for (key in parsed.keys()) {
                            val v = parsed.opt(key)
                            if (v != null && v !is JSONObject && v !is org.json.JSONArray) {
                                extra.put(key, v)
                            }
                        }
                        if (extra.length() > 0) json.put("contentData", extra)
                    }
                }
            } else {
                json.put("text", content)
            }
        }
        return json
    }

    private fun formatTime(seconds: Long): String =
        java.text
            .SimpleDateFormat("yyyy-MM-dd HH:mm:ss", java.util.Locale.getDefault())
            .format(java.util.Date(seconds * 1000))

    private fun latestSelfImageMsgId(conversationId: String): Pair<Long, JSONObject?> {
        return runCatching {
            val list = JSONObject(getMessagesJson(conversationId, null, 20))
            val messages = list.optJSONArray("messages") ?: return@runCatching 0L to null
            for (i in messages.length() - 1 downTo 0) {
                val m = messages.optJSONObject(i) ?: continue
                if (m.optInt("msgType") == MSG_TYPE_IMAGE && m.optBoolean("isSelf")) {
                    return@runCatching m.optLong("msgId") to m.optJSONObject("image")
                }
            }
            0L to null
        }.getOrDefault(0L to null)
    }

    private fun errorJson(message: String): String = JSONObject().put("ok", false).put("error", message).toString()
}
