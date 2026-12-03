package com.tiantong.spark.tools.features.im.bridge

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

    fun getMessagesJson(
        conversationId: String,
        cursor: Long?,
        limit: Int,
        msgTypes: List<Int> = emptyList(),
        sender: String = "",
        keyword: String = "",
    ): String {
        if (conversationId.isBlank()) return errorJson("会话 ID 为空")
        if (AccountToolBridge.getCurrentUserId().isNullOrBlank()) return errorJson("未登录")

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
                ToolModLog.e("getMessages 查询失败", it)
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
            (ToolReflect.getter(oldest, "getOrderIndex") as? Number)?.let {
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

    fun revokeJson(
        conversationId: String,
        messageId: Long,
    ): String {
        if (conversationId.isBlank()) return errorJson("会话 ID 为空")
        if (messageId <= 0L) return errorJson("messageId 非法")
        if (AccountToolBridge.getCurrentUserId().isNullOrBlank()) return errorJson("未登录")

        val message =
            findMessageById(conversationId, messageId)
                ?: return errorJson("消息不存在或不属于该会话（messageId=$messageId）")
        if (ToolReflect.getter(message, "isSelf") != true) return errorJson("只能撤回本账号发出的消息")
        if (isRecalledByExt(message)) return errorJson("消息已撤回")

        return runCatching {
            val utils = messageUtils() ?: return errorJson("消息发送工具获取失败")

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
                    ?: return errorJson("撤回方法未定位")

            val listener = SendListener(listenerClass)
            recallMethod.invoke(utils, message, listener.proxy)
            listener.await()?.let { return errorJson(it) }

            JSONObject()
                .put("ok", true)
                .put("conversationId", conversationId)
                .put("messageId", messageId)
                .toString()
        }.getOrElse {
            ToolModLog.e("revoke 失败", it)
            errorJson("撤回异常: ${it.cause ?: it}")
        }
    }

    fun editMessageJson(
        conversationId: String,
        messageId: Long,
        newText: String,
    ): String {
        if (conversationId.isBlank()) return errorJson("会话 ID 为空")
        if (messageId <= 0L) return errorJson("messageId 非法")
        if (newText.isBlank()) return errorJson("新文本为空")
        if (AccountToolBridge.getCurrentUserId().isNullOrBlank()) return errorJson("未登录")

        val message =
            findMessageById(conversationId, messageId)
                ?: return errorJson("消息不存在或不属于该会话")
        if (isRecalledByExt(message)) return errorJson("消息已撤回，无法编辑")
        if ((ToolReflect.getter(message, "getMsgType") as? Number)?.toInt() != MSG_TYPE_TEXT) {
            return errorJson("仅支持编辑文本消息")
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

            val utils = messageUtils() ?: return errorJson("消息发送工具获取失败")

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
                    ?: return errorJson("编辑方法未定位")

            val listener = SendListener(listenerClass)
            updateMethod.invoke(utils, message, listener.proxy)
            listener.await()?.let { return errorJson(it) }

            JSONObject()
                .put("ok", true)
                .put("conversationId", conversationId)
                .put("messageId", messageId)
                .put("newText", newText)
                .toString()
        }.getOrElse {
            ToolModLog.e("editMessage 失败", it)
            errorJson("编辑异常: ${it.cause ?: it}")
        }
    }

    fun markReadJson(conversationId: String): String {
        if (conversationId.isBlank()) return errorJson("会话 ID 为空")
        if (AccountToolBridge.getCurrentUserId().isNullOrBlank()) return errorJson("未登录")

        val listModel =
            ImToolBridge.resolveConversationListModel()
                ?: return errorJson("会话列表模型获取失败（IM 未初始化）")
        return runCatching {

            val method =
                listModel.javaClass.methods.firstOrNull {
                    it.name == "markConversationRead" && it.parameterTypes.size == 1 &&
                        it.parameterTypes[0] == String::class.java
                } ?: return errorJson("已读方法未找到")
            method.invoke(listModel, conversationId)
            JSONObject()
                .put("ok", true)
                .put("conversationId", conversationId)
                .toString()
        }.getOrElse {
            ToolModLog.e("markRead 失败", it)
            errorJson("标记已读异常: ${it.cause ?: it}")
        }
    }

    fun unreadCountJson(): String {
        if (AccountToolBridge.getCurrentUserId().isNullOrBlank()) return errorJson("未登录")

        val listModel =
            ImToolBridge.resolveConversationListModel()
                ?: return errorJson("会话列表模型获取失败（IM 未初始化）")
        val conversations =
            ToolReflect.getter(listModel, "getAllConversationSync") as? List<*>
                ?: return errorJson("会话列表读取失败")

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

    private fun resolveMsgDao(): Any? {
        val sdkClient = imSdkClient() ?: return null

        val context = clientContext(sdkClient) ?: return null
        val daoService = ToolReflect.getter(context, "getIIMSdkDaoService") ?: return null
        return ToolReflect.getter(daoService, "getIMMsgDaoDelegate")
    }

    fun sendTextJson(
        conversationId: String,
        text: String,
        quoteMessageId: Long,
        quoteNickname: String,
    ): String {
        if (conversationId.isBlank()) return errorJson("会话 ID 为空")
        if (text.isBlank()) return errorJson("消息内容为空")
        if (AccountToolBridge.getCurrentUserId().isNullOrBlank()) return errorJson("未登录")

        val conversation =
            resolveConversation(conversationId)
                ?: return errorJson("会话不存在或未加载（conversationId=$conversationId）")

        return runCatching {
            var referenceInfoToAttach: Any? = null

            val contentClass = Class.forName(TEXT_CONTENT, false, ToolHostRuntime.requireClassLoader())
            val content = contentClass.getDeclaredConstructor().newInstance()
            val setText =
                contentClass.methods.firstOrNull { it.name == "setText" && it.parameterCount == 1 }
                    ?: return errorJson("文本 setter 未找到")
            setText.invoke(content, text)

            if (quoteMessageId > 0) {
                val quoted =
                    findMessageById(conversationId, quoteMessageId)
                        ?: return errorJson("被引用消息不存在（messageId=$quoteMessageId）")
                val quotedContent = ToolReflect.getter(quoted, "getContent")?.toString() ?: ""
                val senderUid = (ToolReflect.getter(quoted, "getSender") as? Number)?.toLong() ?: 0L
                val nickname =
                    quoteNickname.ifBlank {

                        runCatching { ImUserToolBridge.resolve(senderUid.toString()) }.getOrNull()?.let {
                            it.optString("remarkName").ifBlank { it.optString("nickname") }
                        } ?: ""
                    }
                val hintJson =
                    JSONObject()
                        .put("content", runCatching { JSONObject(quotedContent).optString("text") }.getOrDefault(""))
                        .put("is_edit", false)
                        .put("itemId", "")
                        .put("nickname", nickname)
                        .put("refmsg_content", quotedContent)

                val refInfoClass = Class.forName(REFERENCE_INFO, false, ToolHostRuntime.requireClassLoader())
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

            val gsonClass = Class.forName(GSON_UTIL, false, ToolHostRuntime.requireClassLoader())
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

            ToolReflect.fieldsOf(message.javaClass)["contentObj"]?.set(message, content)
            ToolReflect.fieldsOf(message.javaClass)["contentUpdateFrom"]?.set(message, "message_builder")

            referenceInfoToAttach?.let {
                ToolReflect.fieldsOf(message.javaClass)["referenceInfo"]?.set(message, it)
            }

            val now = System.currentTimeMillis()

            @Suppress("UNCHECKED_CAST")
            val ext = ToolReflect.getter(message, "getExt") as? MutableMap<String, String>
            ext?.put("old_client_message_id", now.toString())
            ext?.put("im_client_send_msg_time", now.toString())
            ext?.put("a:ntp_ready", "0")

            val utils = messageUtils() ?: return errorJson("消息发送工具获取失败")

            val listener = SendListener(Class.forName(REQUEST_LISTENER, false, ToolHostRuntime.requireClassLoader()))
            val sendMethod =
                utils.javaClass.methods.firstOrNull {
                    it.name == "sendMessage" && it.parameterCount == 3
                } ?: return errorJson("发送方法未找到")
            sendMethod.invoke(utils, message, HashMap<String, String>(), listener.proxy)

            listener.await()?.let { return errorJson(it) }

            val sent = listener.sentMessage ?: message
            val msgId = (ToolReflect.getter(sent, "getMsgId") as? Number)?.toLong() ?: 0L
            JSONObject()
                .put("ok", true)
                .put("conversationId", conversationId)
                .put("uuid", ToolReflect.getter(message, "getUuid")?.toString() ?: "")
                .put("msgId", msgId)
                .put("text", text)
                .toString()
        }.getOrElse {
            ToolModLog.e("sendText 失败", it)
            errorJson("发送异常: ${it.cause ?: it}")
        }
    }

    private const val PHOTO_PARAM = "com.ss.android.ugc.aweme.im.service.model.PhotoParam"
    private const val IM_SERVICE_MANAGER = "com.ss.android.ugc.aweme.im.sdk.service.IMServiceManager"
    private const val CHAT_ROOM_SERVICE = "com.ss.android.ugc.aweme.im.internal.IChatRoomService"

    fun sendImageJson(
        conversationId: String,
        imagePath: String,
    ): String {
        if (conversationId.isBlank()) return errorJson("会话 ID 为空")
        if (imagePath.isBlank()) return errorJson("图片路径为空")
        if (AccountToolBridge.getCurrentUserId().isNullOrBlank()) return errorJson("未登录")

        val file = java.io.File(imagePath)
        if (!file.isFile) return errorJson("图片文件不存在: $imagePath")

        val opts =
            android.graphics.BitmapFactory
                .Options()
                .apply { inJustDecodeBounds = true }
        android.graphics.BitmapFactory.decodeFile(imagePath, opts)
        if (opts.outWidth <= 0 || opts.outHeight <= 0) return errorJson("不是可解码的图片文件")

        return runCatching {

            val paramClass = Class.forName(PHOTO_PARAM, false, ToolHostRuntime.requireClassLoader())
            val param = paramClass.getDeclaredConstructor().newInstance()
            val fields = ToolReflect.fieldsOf(paramClass)
            fields["path"]?.set(param, imagePath)
            fields["mime"]?.set(param, mimeFor(imagePath))
            fields["width"]?.set(param, opts.outWidth)
            fields["height"]?.set(param, opts.outHeight)

            val managerClass = Class.forName(IM_SERVICE_MANAGER, false, ToolHostRuntime.requireClassLoader())
            val service =
                managerClass.methods
                    .firstOrNull {
                        java.lang.reflect.Modifier
                            .isStatic(it.modifiers) &&
                            it.parameterCount == 0 && it.returnType.name == CHAT_ROOM_SERVICE
                    }?.invoke(null) ?: return errorJson("聊天室服务获取失败（IM 未初始化）")

            val itf = Class.forName(CHAT_ROOM_SERVICE, false, ToolHostRuntime.requireClassLoader())
            val sendMethod =
                itf.methods.singleOrNull {
                    it.parameterCount == 5 &&
                        it.parameterTypes[0] == String::class.java &&
                        it.parameterTypes[1] == List::class.java &&
                        it.parameterTypes[2] == Boolean::class.javaPrimitiveType &&
                        it.parameterTypes[3] == Long::class.javaPrimitiveType &&
                        it.returnType == String::class.java
                } ?: return errorJson("发图方法未定位")

            val before = latestSelfImageMsgId(conversationId).first
            sendMethod.invoke(service, conversationId, listOf(param), false, System.currentTimeMillis(), null)

            var msgId = 0L
            var imageMeta: JSONObject? = null
            for (attempt in 1..20) {
                Thread.sleep(3000)
                val now = latestSelfImageMsgId(conversationId)
                if (now.first > before && now.first > 0) {
                    msgId = now.first
                    imageMeta = now.second
                    break
                }
            }
            if (msgId <= 0L) return errorJson("发送超时（10 秒内未观察到图片消息落地，可稍后用 getMessages 确认）")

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
            errorJson("发图异常: ${it.cause ?: it}")
        }
    }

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

    fun setMessageReactionJson(
        conversationId: String,
        messageId: Long,
        emoji: String,
        remove: Boolean,
    ): String {
        if (conversationId.isBlank()) return errorJson("会话 ID 为空")
        if (messageId <= 0L) return errorJson("messageId 非法")
        if (emoji.isBlank()) return errorJson("emoji 为空")
        if (AccountToolBridge.getCurrentUserId().isNullOrBlank()) return errorJson("未登录")

        val message =
            findMessageById(conversationId, messageId)
                ?: return errorJson("消息不存在或不属于该会话（messageId=$messageId）")

        val conversation =
            resolveConversation(conversationId)
                ?: return errorJson("会话不存在或未加载（conversationId=$conversationId）")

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

            val uid = AccountToolBridge.getCurrentUserId() ?: return errorJson("未登录")
            val itemClass = Class.forName(LOCAL_PROPERTY_ITEM, false, ToolHostRuntime.requireClassLoader())
            val itemFields = ToolReflect.fieldsOf(itemClass)
            val addContent =
                reqClass.methods.firstOrNull {
                    it.name == "addPropertyContent" && it.parameterCount == 1
                } ?: return errorJson("属性项添加方法未找到")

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

            val utils = messageUtils() ?: return errorJson("消息发送工具获取失败")

            val listenerClass = Class.forName(REQUEST_LISTENER, false, ToolHostRuntime.requireClassLoader())
            val sendMethod =
                utils.javaClass.methods.singleOrNull {
                    it.parameterCount == 2 &&
                        it.parameterTypes[0] == reqClass &&
                        it.parameterTypes[1] == listenerClass
                } ?: return errorJson("表态发送方法未定位")

            val listener = SendListener(listenerClass)
            sendMethod.invoke(utils, req, listener.proxy)
            listener.await()?.let { return errorJson(it) }

            JSONObject()
                .put("ok", true)
                .put("conversationId", conversationId)
                .put("messageId", messageId)
                .put("emojis", emoji.split(",").map { it.trim() }.filter { it.isNotEmpty() })
                .put("action", if (remove) "unset" else "add")
                .toString()
        }.getOrElse {
            ToolModLog.e("setMessageReaction 失败", it)
            errorJson("表态异常: ${it.cause ?: it}")
        }
    }

    fun sendTypingStatusJson(
        conversationId: String,
        typing: Boolean,
        durationSec: Int,
    ): String {
        if (conversationId.isBlank()) return errorJson("会话 ID 为空")
        if (AccountToolBridge.getCurrentUserId().isNullOrBlank()) return errorJson("未登录")

        val conversation =
            resolveConversation(conversationId)
                ?: return errorJson("会话不存在或未加载（conversationId=$conversationId）")

        return runCatching {
            val utils = messageUtils() ?: return errorJson("消息发送工具获取失败")

            val sendEntry =
                utils.javaClass.methods.singleOrNull { m ->
                    m.parameterCount == 1 && isTypingRequestClass(m.parameterTypes[0])
                } ?: return errorJson("输入状态发送方法未找到")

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
            errorJson("发送输入状态异常: ${it.cause ?: it}")
        }
    }

    private fun resolveConversation(conversationId: String): Any? {
        val apiClass = Class.forName(CONV_LIST_API, false, ToolHostRuntime.requireClassLoader())
        val companion = apiClass.getDeclaredField("Companion").get(null)!!
        val inst = ToolReflect.getter(companion, "inst") ?: return null
        return ToolReflect.method(inst.javaClass, "getConversation", 1)?.invoke(inst, conversationId)
    }

    private fun createMessageBuilder(): Any? {
        val client = imSdkClient() ?: return null
        val beanService = ToolReflect.getter(client, "getBeanCreateService") ?: return null
        return ToolReflect.getter(beanService, "createMessageBuilder")
    }

    private fun isTypingRequestClass(type: Class<*>): Boolean {
        if (runCatching { type.getDeclaredConstructor() }.isFailure) return false
        val fields = ToolReflect.fieldsOf(type).values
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
            .forName(MULTI_INSTANCE_HELPER, false, ToolHostRuntime.requireClassLoader())
            .methods
            .firstOrNull {
                java.lang.reflect.Modifier
                    .isStatic(it.modifiers) &&
                    it.parameterCount == 0 && it.returnType.name == MESSAGE_UTILS
            }?.invoke(null)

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
                msg != null && ToolReflect.getter(msg, "getConversationId")?.toString() == conversationId
            }
        }.getOrNull()
    }

    private fun imSdkClient(): Any? {
        val sdkClass = Class.forName(SDK_MANAGER, false, ToolHostRuntime.requireClassLoader())
        val instance = sdkClass.getDeclaredField("INSTANCE").get(null)!!
        return ToolReflect.getter(instance, "getImSdkClient")
    }

    private fun clientContext(client: Any): Any? =
        client.javaClass.methods
            .firstOrNull {
                it.parameterCount == 0 && it.returnType.name == SDK_CONTEXT
            }?.invoke(client)

    private fun isRecalledByExt(msg: Any): Boolean {
        val extMap =
            (ToolReflect.getter(msg, "getExt") as? Map<*, *>)
                ?.mapKeys { it.key?.toString() ?: "" } ?: return false
        return extMap["s:is_recalled"] == "true" || extMap["s:recalled"] == "true"
    }

    private fun extractMessage(msg: Any): JSONObject {
        val json = JSONObject()
        json.put("uuid", ToolReflect.getter(msg, "getUuid")?.toString() ?: "")
        (ToolReflect.getter(msg, "getMsgId") as? Number)?.let { json.put("msgId", it.toLong()) }
        json.put("msgType", (ToolReflect.getter(msg, "getMsgType") as? Number)?.toInt() ?: 0)
        (ToolReflect.getter(msg, "getCreatedAt") as? Number)?.takeIf { it.toLong() > 0 }?.let {
            json.put("createdAt", it.toLong())
            json.put("time", formatTime(it.toLong() / 1000))
        }
        (ToolReflect.getter(msg, "getSender") as? Number)?.let { json.put("sender", it.toLong()) }
        (ToolReflect.getter(msg, "isSelf") as? Boolean)?.let { json.put("isSelf", it) }
        (ToolReflect.getter(msg, "getMsgStatus") as? Number)?.let { json.put("msgStatus", it.toInt()) }
        (ToolReflect.getter(msg, "getReadStatus") as? Number)?.let { json.put("readStatus", it.toInt()) }
        if (isRecalledByExt(msg)) {
            json.put("recalled", true)
        }
        (ToolReflect.getter(msg, "getOrderIndex") as? Number)?.let { json.put("orderIndex", it.toLong()) }

        ToolReflect.field(msg, "referenceInfo")?.let { ref ->
            (ToolReflect.field(ref, "referenced_message_id") as? Long)?.takeIf { it > 0 }?.let {
                json.put("quoteMessageId", it)
            }
            (ToolReflect.field(ref, "hint") as? String)?.let { h ->
                runCatching { JSONObject(h).optString("content") }
                    .getOrNull()
                    ?.takeIf { it.isNotEmpty() }
                    ?.let { json.put("quoteContent", it) }
            }
        }

        val content = ToolReflect.getter(msg, "getContent")?.toString() ?: ""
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
