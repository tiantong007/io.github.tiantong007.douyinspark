package com.tiantong.spark.tools.features.im.bridge

import com.tiantong.spark.host.im.ImMsgBridge
import com.tiantong.spark.tools.core.TimeOut
import com.tiantong.spark.tools.core.JsonOut
import com.tiantong.spark.tools.core.ToolHostRuntime
import com.tiantong.spark.tools.core.ToolModLog
import com.tiantong.spark.tools.core.ToolReflect
import com.tiantong.spark.tools.features.account.bridge.AccountToolBridge
import org.json.JSONArray
import org.json.JSONObject

object ImMsgToolBridge {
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

    private const val SEND_TIMEOUT_SEC = 15L

    private const val MAX_PAGE_SIZE = 200

    fun revokeJson(
        conversationId: String,
        messageId: Long,
    ): String {
        if (conversationId.isBlank()) return JsonOut.err("会话 ID 为空")
        if (messageId <= 0L) return JsonOut.err("messageId 非法")
        if (AccountToolBridge.getCurrentUserId().isNullOrBlank()) return JsonOut.err("未登录")

        val message =
            ImMsgBridge.findMessageById(conversationId, messageId)
                ?: return JsonOut.err("消息不存在或不属于该会话（messageId=$messageId）")
        if (ToolReflect.getter(message, "isSelf") != true) return JsonOut.err("只能撤回本账号发出的消息")
        if (ImMsgBridge.isRecalledByExt(message)) return JsonOut.err("消息已撤回")

        return runCatching {
            val utils = ImMsgBridge.messageUtils() ?: return JsonOut.err("消息发送工具获取失败")

            val utilsClass = Class.forName(MESSAGE_UTILS, false, ToolHostRuntime.requireClassLoader())
            val messageClass = Class.forName(MESSAGE_MODEL, false, ToolHostRuntime.requireClassLoader())
            val listenerClass = Class.forName(REQUEST_LISTENER, false, ToolHostRuntime.requireClassLoader())
            val semanticNames = setOf("addMessage", "updateMessage")
            val recallMethod =
                utilsClass.methods
                    .filter {
                        it.parameterCount == 2 &&
                            it.parameterTypes[0] == messageClass &&
                            it.parameterTypes[1] == listenerClass
                    }.singleOrNull { it.name !in semanticNames }
                    ?: return JsonOut.err("撤回方法未定位")

            val listener = SendListener(listenerClass)
            recallMethod.invoke(utils, message, listener.proxy)
            listener.await()?.let { return JsonOut.err(it) }

            JSONObject()
                .put("ok", true)
                .put("conversationId", conversationId)
                .put("messageId", messageId)
                .toString()
        }.getOrElse {
            ToolModLog.e("revoke 失败", it)
            JsonOut.err("撤回异常: ${it.cause ?: it}")
        }
    }

    fun editMessageJson(
        conversationId: String,
        messageId: Long,
        newText: String,
    ): String {
        if (conversationId.isBlank()) return JsonOut.err("会话 ID 为空")
        if (messageId <= 0L) return JsonOut.err("messageId 非法")
        if (newText.isBlank()) return JsonOut.err("新文本为空")
        if (AccountToolBridge.getCurrentUserId().isNullOrBlank()) return JsonOut.err("未登录")

        val message =
            ImMsgBridge.findMessageById(conversationId, messageId)
                ?: return JsonOut.err("消息不存在或不属于该会话")
        if (ImMsgBridge.isRecalledByExt(message)) return JsonOut.err("消息已撤回，无法编辑")
        if ((ToolReflect.getter(message, "getMsgType") as? Number)?.toInt() != MSG_TYPE_TEXT) {
            return JsonOut.err("仅支持编辑文本消息")
        }

        return runCatching {

            val oldContent = ToolReflect.getter(message, "getContent")?.toString() ?: ""
            val contentClass = Class.forName(TEXT_CONTENT, false, ToolHostRuntime.requireClassLoader())
            val content =
                runCatching {
                    val gsonClass = Class.forName(GSON_UTIL, false, ToolHostRuntime.requireClassLoader())
                    val gson = gsonClass.getDeclaredField("INSTANCE").get(null)!!
                    gsonClass.methods
                        .first { it.name == "fromJson" && it.parameterCount == 2 }
                        .invoke(gson, oldContent, contentClass)
                }.getOrNull() ?: contentClass.getDeclaredConstructor().newInstance()
            contentClass.methods
                .firstOrNull { it.name == "setText" && it.parameterCount == 1 }
                ?.invoke(content, newText)

            val gsonClass = Class.forName(GSON_UTIL, false, ToolHostRuntime.requireClassLoader())
            val gson = gsonClass.getDeclaredField("INSTANCE").get(null)!!
            val newContentJson =
                gsonClass.methods
                    .first { it.name == "toJson" && it.parameterCount == 1 }
                    .invoke(gson, content) as String

            ToolReflect.fieldsOf(message.javaClass)["content"]?.set(message, newContentJson)
            ToolReflect.fieldsOf(message.javaClass)["contentObj"]?.set(message, content)

            val utils = ImMsgBridge.messageUtils() ?: return JsonOut.err("消息发送工具获取失败")

            val listenerClass = Class.forName(REQUEST_LISTENER, false, ToolHostRuntime.requireClassLoader())
            val updateMethod =
                Class
                    .forName(MESSAGE_UTILS, false, ToolHostRuntime.requireClassLoader())
                    .methods
                    .filter {
                        it.parameterCount == 2 &&
                            it.parameterTypes[0] == Class.forName(MESSAGE_MODEL, false, ToolHostRuntime.requireClassLoader()) &&
                            it.parameterTypes[1] == listenerClass
                    }.singleOrNull { it.name == "updateMessage" }
                    ?: return JsonOut.err("编辑方法未定位")

            val listener = SendListener(listenerClass)
            updateMethod.invoke(utils, message, listener.proxy)
            listener.await()?.let { return JsonOut.err(it) }

            JSONObject()
                .put("ok", true)
                .put("conversationId", conversationId)
                .put("messageId", messageId)
                .put("newText", newText)
                .toString()
        }.getOrElse {
            ToolModLog.e("editMessage 失败", it)
            JsonOut.err("编辑异常: ${it.cause ?: it}")
        }
    }

    fun markReadJson(conversationId: String): String {
        if (conversationId.isBlank()) return JsonOut.err("会话 ID 为空")
        if (AccountToolBridge.getCurrentUserId().isNullOrBlank()) return JsonOut.err("未登录")

        val listModel =
            ImToolBridge.resolveConversationListModel()
                ?: return JsonOut.err("会话列表模型获取失败（IM 未初始化）")
        return runCatching {

            val method =
                listModel.javaClass.methods.firstOrNull {
                    it.name == "markConversationRead" && it.parameterTypes.size == 1 &&
                        it.parameterTypes[0] == String::class.java
                } ?: return JsonOut.err("已读方法未找到")
            method.invoke(listModel, conversationId)
            JSONObject()
                .put("ok", true)
                .put("conversationId", conversationId)
                .toString()
        }.getOrElse {
            ToolModLog.e("markRead 失败", it)
            JsonOut.err("标记已读异常: ${it.cause ?: it}")
        }
    }

    fun unreadCountJson(): String {
        if (AccountToolBridge.getCurrentUserId().isNullOrBlank()) return JsonOut.err("未登录")

        val listModel =
            ImToolBridge.resolveConversationListModel()
                ?: return JsonOut.err("会话列表模型获取失败（IM 未初始化）")
        val conversations =
            ToolReflect.getter(listModel, "getAllConversationSync") as? List<*>
                ?: return JsonOut.err("会话列表读取失败")

        var total = 0L
        var muted = 0L
        var conversationsWithUnread = 0
        for (conv in conversations) {
            conv ?: continue
            val count =
                runCatching {
                    (ToolReflect.getter(conv, "getUnreadCount") as? Number)?.toLong() ?: 0L
                }.getOrDefault(0L)
            if (count <= 0L) continue
            total += count
            conversationsWithUnread++
            val isMuted =
                runCatching {
                    ToolReflect.getter(conv, "getMuted") as? Boolean
                }.getOrNull() ?: false
            if (isMuted) muted += count
        }

        return JSONObject()
            .put("ok", true)
            .put("totalUnread", total)
            .put("unreadExcludingMuted", total - muted)
            .put("mutedUnread", muted)
            .put("conversationsWithUnread", conversationsWithUnread)
            .toString()
    }

    private const val PHOTO_PARAM = "com.ss.android.ugc.aweme.im.service.model.PhotoParam"
    private const val IM_SERVICE_MANAGER = "com.ss.android.ugc.aweme.im.sdk.service.IMServiceManager"
    private const val CHAT_ROOM_SERVICE = "com.ss.android.ugc.aweme.im.internal.IChatRoomService"

    fun sendImageJson(
        conversationId: String,
        imagePath: String,
    ): String {
        if (conversationId.isBlank()) return JsonOut.err("会话 ID 为空")
        if (imagePath.isBlank()) return JsonOut.err("图片路径为空")
        if (AccountToolBridge.getCurrentUserId().isNullOrBlank()) return JsonOut.err("未登录")

        val file = java.io.File(imagePath)
        if (!file.isFile) return JsonOut.err("图片文件不存在: $imagePath")

        val opts =
            android.graphics.BitmapFactory
                .Options()
                .apply { inJustDecodeBounds = true }
        android.graphics.BitmapFactory.decodeFile(imagePath, opts)
        if (opts.outWidth <= 0 || opts.outHeight <= 0) return JsonOut.err("不是可解码的图片文件")

        return runCatching {

            val paramClass = Class.forName(PHOTO_PARAM, false, ToolHostRuntime.requireClassLoader())
            val param = paramClass.getDeclaredConstructor().newInstance()
            val fields = ToolReflect.fieldsOf(paramClass)
            fields["path"]?.set(param, imagePath)
            fields["mime"]?.set(param, ImMsgBridge.mimeFor(imagePath))
            fields["width"]?.set(param, opts.outWidth)
            fields["height"]?.set(param, opts.outHeight)

            val managerClass = Class.forName(IM_SERVICE_MANAGER, false, ToolHostRuntime.requireClassLoader())
            val service =
                managerClass.methods
                    .firstOrNull {
                        java.lang.reflect.Modifier
                            .isStatic(it.modifiers) &&
                            it.parameterCount == 0 && it.returnType.name == CHAT_ROOM_SERVICE
                    }?.invoke(null) ?: return JsonOut.err("聊天室服务获取失败（IM 未初始化）")

            val itf = Class.forName(CHAT_ROOM_SERVICE, false, ToolHostRuntime.requireClassLoader())
            val sendMethod =
                itf.methods.singleOrNull {
                    it.parameterCount == 5 &&
                        it.parameterTypes[0] == String::class.java &&
                        it.parameterTypes[1] == List::class.java &&
                        it.parameterTypes[2] == Boolean::class.javaPrimitiveType &&
                        it.parameterTypes[3] == Long::class.javaPrimitiveType &&
                        it.returnType == String::class.java
                } ?: return JsonOut.err("发图方法未定位")

            val before = ImMsgBridge.latestSelfImageMsgId(conversationId).first
            sendMethod.invoke(service, conversationId, listOf(param), false, System.currentTimeMillis(), null)

            var msgId = 0L
            var imageMeta: JSONObject? = null
            for (attempt in 1..20) {
                Thread.sleep(3000)
                val now = ImMsgBridge.latestSelfImageMsgId(conversationId)
                if (now.first > before && now.first > 0) {
                    msgId = now.first
                    imageMeta = now.second
                    break
                }
            }
            if (msgId <= 0L) return JsonOut.err("发送超时（10 秒内未观察到图片消息落地，可稍后用 getMessages 确认）")

            JSONObject()
                .put("ok", true)
                .put("conversationId", conversationId)
                .put("imagePath", imagePath)
                .put("width", opts.outWidth)
                .put("height", opts.outHeight)
                .put("msgId", msgId)
                .put("image", imageMeta ?: JSONObject())
                .toString()
        }.getOrElse {
            ToolModLog.e("sendImage 失败", it)
            JsonOut.err("发图异常: ${it.cause ?: it}")
        }
    }

    private const val MODIFY_MSG_PROPERTY_MSG = "com.bytedance.im.core.model.ModifyMsgPropertyMsg"
    private const val LOCAL_PROPERTY_ITEM = "com.bytedance.im.core.model.LocalPropertyItem"

    private const val PROPERTY_KEY_PREFIX = "se:"

    fun setMessageReactionJson(
        conversationId: String,
        messageId: Long,
        emoji: String,
        remove: Boolean,
    ): String {
        if (conversationId.isBlank()) return JsonOut.err("会话 ID 为空")
        if (messageId <= 0L) return JsonOut.err("messageId 非法")
        if (emoji.isBlank()) return JsonOut.err("emoji 为空")
        if (AccountToolBridge.getCurrentUserId().isNullOrBlank()) return JsonOut.err("未登录")

        val message =
            ImMsgBridge.findMessageById(conversationId, messageId)
                ?: return JsonOut.err("消息不存在或不属于该会话（messageId=$messageId）")

        val conversation =
            ImMsgBridge.resolveConversation(conversationId)
                ?: return JsonOut.err("会话不存在或未加载（conversationId=$conversationId）")

        return runCatching {

            val reqClass = Class.forName(MODIFY_MSG_PROPERTY_MSG, false, ToolHostRuntime.requireClassLoader())
            val req = reqClass.getDeclaredConstructor().newInstance()
            val reqFields = ToolReflect.fieldsOf(reqClass)
            val convClass = conversation.javaClass
            reqFields["conversationId"]?.set(req, ToolReflect.getter(conversation, "getConversationId"))
            reqFields["conversationType"]?.set(req, ToolReflect.getter(conversation, "getConversationType"))
            reqFields["conversationShortId"]?.set(req, ToolReflect.getter(conversation, "getConversationShortId"))
            reqFields["ticket"]?.set(req, ToolReflect.getter(conversation, "getTicket"))
            reqFields["inboxType"]?.set(req, ToolReflect.getter(conversation, "getInboxType"))
            reqFields["serverMessageId"]?.set(req, ToolReflect.getter(message, "getMsgId"))
            reqFields["clientMessageId"]?.set(req, ToolReflect.getter(message, "getUuid"))

            val uid = AccountToolBridge.getCurrentUserId() ?: return JsonOut.err("未登录")
            val itemClass = Class.forName(LOCAL_PROPERTY_ITEM, false, ToolHostRuntime.requireClassLoader())
            val itemFields = ToolReflect.fieldsOf(itemClass)
            val addContent =
                reqClass.methods.firstOrNull {
                    it.name == "addPropertyContent" && it.parameterCount == 1
                } ?: return JsonOut.err("属性项添加方法未找到")

            for (one in emoji.split(",").map { it.trim() }.filter { it.isNotEmpty() }) {
                val key =
                    if (one.startsWith(PROPERTY_KEY_PREFIX) || one.startsWith("e:")) {
                        one
                    } else {
                        PROPERTY_KEY_PREFIX + one
                    }
                val item = itemClass.getDeclaredConstructor().newInstance()
                itemFields["msgUuid"]?.set(item, ToolReflect.getter(message, "getUuid"))
                itemFields["conversationId"]?.set(item, conversationId)
                itemFields["key"]?.set(item, key)
                itemFields["value"]?.set(item, "")
                itemFields["idempotent_id"]?.set(item, uid)
                itemFields["uid"]?.set(item, uid.toLong())
                itemFields["status"]?.set(item, 1)
                itemFields["create_time"]?.set(item, System.currentTimeMillis())
                itemFields["deleted"]?.set(item, if (remove) 1 else 0)
                addContent.invoke(req, item)
            }

            val utils = ImMsgBridge.messageUtils() ?: return JsonOut.err("消息发送工具获取失败")

            val listenerClass = Class.forName(REQUEST_LISTENER, false, ToolHostRuntime.requireClassLoader())
            val sendMethod =
                utils.javaClass.methods.singleOrNull {
                    it.parameterCount == 2 &&
                        it.parameterTypes[0] == reqClass &&
                        it.parameterTypes[1] == listenerClass
                } ?: return JsonOut.err("表态发送方法未定位")

            val listener = SendListener(listenerClass)
            sendMethod.invoke(utils, req, listener.proxy)
            listener.await()?.let { return JsonOut.err(it) }

            JSONObject()
                .put("ok", true)
                .put("conversationId", conversationId)
                .put("messageId", messageId)
                .put("emojis", emoji.split(",").map { it.trim() }.filter { it.isNotEmpty() })
                .put("action", if (remove) "unset" else "add")
                .toString()
        }.getOrElse {
            ToolModLog.e("setMessageReaction 失败", it)
            JsonOut.err("表态异常: ${it.cause ?: it}")
        }
    }

    fun sendTypingStatusJson(
        conversationId: String,
        typing: Boolean,
        durationSec: Int,
    ): String {
        if (conversationId.isBlank()) return JsonOut.err("会话 ID 为空")
        if (AccountToolBridge.getCurrentUserId().isNullOrBlank()) return JsonOut.err("未登录")

        val conversation =
            ImMsgBridge.resolveConversation(conversationId)
                ?: return JsonOut.err("会话不存在或未加载（conversationId=$conversationId）")

        return runCatching {
            val utils = ImMsgBridge.messageUtils() ?: return JsonOut.err("消息发送工具获取失败")

            val sendEntry =
                utils.javaClass.methods.singleOrNull { m ->
                    m.parameterCount == 1 && ImMsgBridge.isTypingRequestClass(m.parameterTypes[0])
                } ?: return JsonOut.err("输入状态发送方法未找到")

            val wrapperClass = sendEntry.parameterTypes[0]
            var intIndex = 0

            fun sendOne(typingNow: Boolean) {
                val wrapper = wrapperClass.getDeclaredConstructor().newInstance()
                intIndex = 0
                for (field in ToolReflect.fieldsOf(wrapperClass).values) {
                    when (field.type) {
                        String::class.java -> {
                            field.set(wrapper, conversationId)
                        }

                        Int::class.javaPrimitiveType -> {

                            if (intIndex > 0) {
                                field.set(
                                    wrapper,
                                    when (intIndex) {
                                        1 -> ToolReflect.getter(conversation, "getInboxType")
                                        2 -> ToolReflect.getter(conversation, "getConversationType")
                                        else -> if (typingNow) 3 else 4
                                    },
                                )
                            }
                            intIndex++
                        }
                    }
                }
                if (intIndex < 4) error("输入状态请求结构异常")

                sendEntry.invoke(utils, wrapper)
            }

            sendOne(typing)

            if (typing && durationSec > 0) {

                Thread {
                    runCatching {
                        Thread.sleep(durationSec * 1000L)
                        sendOne(false)
                    }
                }.apply { isDaemon = true }.start()
            }

            JSONObject()
                .put("ok", true)
                .put("conversationId", conversationId)
                .put("typing", typing)
                .put("autoStopSec", if (typing) durationSec else 0)
                .toString()
        }.getOrElse {
            ToolModLog.e("sendTypingStatus 失败", it)
            JsonOut.err("发送输入状态异常: ${it.cause ?: it}")
        }
    }

    private class SendListener(
        type: Class<*>,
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
            if (!latch.await(SEND_TIMEOUT_SEC, java.util.concurrent.TimeUnit.SECONDS)) {
                return "发送回调超时（${SEND_TIMEOUT_SEC}s）"
            }
            return error
        }
    }


}
