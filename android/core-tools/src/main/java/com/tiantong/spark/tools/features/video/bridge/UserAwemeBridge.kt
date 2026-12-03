package com.tiantong.spark.tools.features.video.bridge

import com.tiantong.spark.tools.core.ApiPrefix
import com.tiantong.spark.tools.core.ToolHostRuntime
import com.tiantong.spark.tools.core.ToolReflect
import com.tiantong.spark.tools.features.account.bridge.AccountToolBridge
import org.json.JSONArray
import org.json.JSONObject

object UserAwemeBridge {
    private const val API_CLASS = "com.ss.android.ugc.aweme.app.api.Api"
    private const val FEED_ITEM_LIST = "com.ss.android.ugc.aweme.feed.model.FeedItemList"

    private const val POST_PATH = "/aweme/v1/aweme/post/"
    private const val FAVORITE_PATH = "/aweme/v1/aweme/favorite/"
    private const val COLLECTION_PATH = "/aweme/v1/aweme/listcollection/"

    fun getUserAwemesJson(
        uidOrSecUid: String,
        cursor: Long,
        count: Int,
        keyword: String = "",
    ): String {
        if (AccountToolBridge.getCurrentUserId().isNullOrBlank()) return errorJson("未登录")
        if (uidOrSecUid.isBlank()) return errorJson("参数为空")
        val url =
            buildListUrl(POST_PATH, uidOrSecUid, cursor, count) +
                "&publish_video_strategy_type=2&is_other=1&need_time_list=0&page_from=2&location_permission=0"
        return feedListJson(url, keyword)
    }

    fun getLikedAwemesJson(
        uidOrSecUid: String,
        cursor: Long,
        count: Int,
    ): String = listJson(FAVORITE_PATH, uidOrSecUid, cursor, count)

    fun getCollectedAwemesJson(
        uidOrSecUid: String,
        cursor: Long,
        count: Int,
    ): String = listJson(COLLECTION_PATH, uidOrSecUid, cursor, count)

    private fun listJson(
        path: String,
        uidOrSecUid: String,
        cursor: Long,
        count: Int,
    ): String {
        if (AccountToolBridge.getCurrentUserId().isNullOrBlank()) return errorJson("未登录")
        if (uidOrSecUid.isBlank()) return errorJson("参数为空")
        return feedListJson(buildListUrl(path, uidOrSecUid, cursor, count), "")
    }

    private fun buildListUrl(
        path: String,
        uidOrSecUid: String,
        cursor: Long,
        count: Int,
    ): String =
        buildString {
            append(profilePrefix())
            append(path)
            append("?")
            if (uidOrSecUid.startsWith("MS4wLj")) {
                append("sec_user_id=").append(uidOrSecUid)
            } else {
                append("user_id=").append(uidOrSecUid)
            }
            append("&max_cursor=").append(cursor)
            append("&count=").append(count)
            append("&source=0")
        }

    private fun feedListJson(
        url: String,
        keyword: String,
    ): String {

        val apiClass = Class.forName(API_CLASS, false, ToolHostRuntime.requireClassLoader())
        val requestMethod =
            apiClass.declaredMethods.firstOrNull { method ->
                java.lang.reflect.Modifier
                    .isStatic(method.modifiers) &&
                    method.parameterCount == 4 &&
                    method.parameterTypes[0] == String::class.java &&
                    method.parameterTypes[1] == Class::class.java &&
                    method.parameterTypes[2] == String::class.java &&
                    method.parameterTypes[3].isInterface.not() &&
                    method.parameterTypes[3].declaredConstructors.any { it.parameterCount == 0 }
            } ?: return errorJson("请求入口未定位")

        val callbackType = requestMethod.parameterTypes[3]
        val callback = callbackType.getDeclaredConstructor().newInstance()

        val feedItemList =
            requestMethod.invoke(null, url, ToolHostRuntime.requireClassLoader().loadClass(FEED_ITEM_LIST), null, callback)
                ?: return errorJson("请求无结果")

        val items =
            ToolReflect.getter(feedItemList, "getItems") as? List<*>
                ?: return errorJson("响应无作品列表")
        val result = JSONArray()
        for (item in items) {
            item ?: continue
            val summary = extractSummary(item)
            if (keyword.isEmpty() || summary.optString("desc").contains(keyword, ignoreCase = true)) {
                result.put(summary)
            }
        }
        return JSONObject()
            .put("ok", true)
            .put("nextCursor", ToolReflect.getter(feedItemList, "getCursor")?.toString() ?: "0")
            .put("hasMore", ToolReflect.getter(feedItemList, "getHasMore") == true)
            .put("awemes", result)
            .toString()
    }

    private fun profilePrefix(): String = ApiPrefix.get()

    private fun extractSummary(aweme: Any): JSONObject {
        val out = JSONObject()
        out.put("awemeId", ToolReflect.getter(aweme, "getAid")?.toString() ?: "")
        (ToolReflect.field(aweme, "desc") as? String)?.let { if (it.isNotEmpty()) out.put("desc", it) }
        (ToolReflect.field(aweme, "createTime") as? Number)?.let {
            out.put(
                "createTime",
                java.text
                    .SimpleDateFormat("yyyy-MM-dd HH:mm:ss", java.util.Locale.getDefault())
                    .format(java.util.Date(it.toLong() * 1000)),
            )
        }
        (ToolReflect.field(aweme, "statistics"))?.let { stats ->
            val parsed = VideoBridge.parseStatistics(stats)
            if (parsed.length() > 0) out.put("statistics", parsed)
        }
        return out
    }

    private fun errorJson(message: String): String = JSONObject().put("ok", false).put("error", message).toString()
}
