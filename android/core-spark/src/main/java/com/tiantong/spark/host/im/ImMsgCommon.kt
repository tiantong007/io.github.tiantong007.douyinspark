package com.tiantong.spark.host.im

object ImMsgCommon {
    const val CHAT_ROOM_SERVICE = "com.ss.android.ugc.aweme.im.internal.IChatRoomService"
    const val CONV_LIST_API = "com.bytedance.ies.im.core.api.client.ConversationListModel"
    const val GSON_UTIL = "com.bytedance.ies.im.core.api.utils.GsonUtil"
    const val IM_SERVICE_MANAGER = "com.ss.android.ugc.aweme.im.sdk.service.IMServiceManager"
    const val LOCAL_PROPERTY_ITEM = "com.bytedance.im.core.model.LocalPropertyItem"
    const val MAX_PAGE_SIZE = 200
    const val MESSAGE_MODEL = "com.bytedance.im.core.model.Message"
    const val MESSAGE_UTILS = "com.bytedance.im.core.internal.utils.IMessageUtils"
    const val MODIFY_MSG_PROPERTY_MSG = "com.bytedance.im.core.model.ModifyMsgPropertyMsg"
    const val MSG_TYPE_IMAGE = 27
    const val MSG_TYPE_TEXT = 7
    const val MULTI_INSTANCE_HELPER = "com.bytedance.ies.im.core.sdk.MultiInstanceHelperKt"
    const val PHOTO_PARAM = "com.ss.android.ugc.aweme.im.service.model.PhotoParam"
    const val PROPERTY_KEY_PREFIX = "se:"
    const val REFERENCE_INFO = "com.bytedance.im.core.proto.ReferenceInfo"
    const val REQUEST_LISTENER = "com.bytedance.im.core.client.callback.IRequestListener"
    const val SDK_CONTEXT = "com.bytedance.im.core.mi.IMSdkContext"
    const val SDK_MANAGER = "com.bytedance.ies.im.core.sdk.SDKManager"
    const val SEND_TIMEOUT_SEC = 15L
    const val TEXT_CONTENT = "com.ss.android.ugc.aweme.im.sdk.chat.model.TextContent"

    class SendListener(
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
}
