package com.tiantong.spark.tools.features.search.bridge

import com.tiantong.spark.tools.core.ToolReflect
import com.tiantong.spark.tools.features.search.resolver.SearchResolver
import org.json.JSONObject

object SearchBridge {

    private const val SEARCH_ITEM_PATH = "/aweme/v2/search/general/single/"

    private const val USER_SEARCH_PATH = "/aweme/v1/discover/search/"

    private const val USER_SEARCH_TYPE = "1"

    private const val AWEME_INFO = "aweme_info"

    fun searchJson(
        keyword: String,
        cursor: Int,
        count: Int,
        type: Int?,
        query: String = "",
    ): String {
        if (keyword.isBlank()) return errorJson("关键词为空")

        val api =
            SearchResolver.resolveApiProvider()
                ?: return errorJson("搜索 API 未定位")
        val genericCall =
            SearchResolver.resolveGenericCall()
                ?: return errorJson("搜索请求方法未定位")

        val params = LinkedHashMap<String, String>()
        params["keyword"] = keyword
        params["cursor"] = cursor.toString()
        params["count"] = count.toString()
        params["search_source"] = "normal_search"
        params["init_search_source"] = "normal_search"
        params["search_scene"] = "douyin_search"
        params["nice_search_type"] = "general"
        params["filter_selected"] = """{"sort_type":"0","publish_time":"0","filter_duration":""}"""
        params["need_filter_settings"] = "1"
        params["enable_history"] = "1"
        params["hot_search"] = "0"
        params["dynamic_tab_combine"] = "1"
        params["start_session"] = "1"
        params["is_pull_refresh"] = "0"
        params["query_correct_type"] = "1"
        params["client_history_need_store"] = "1"
        params["search_request_id"] = newRequestId()

        val call =
            genericCall.invoke(api, SEARCH_ITEM_PATH, params)
                ?: return errorJson("请求对象创建失败")

        val response =
            runCatching { ToolReflect.invokeOrThrow(call, "execute") }
                .getOrElse { return errorJson("请求执行失败: ${it.message ?: it}") }
        val body =
            readBodyText(response)
                ?: return errorJson("响应体为空")
        return parseResponse(body, cursor, type, query)
    }

    fun searchUsersJson(
        keyword: String,
        cursor: Int,
        count: Int,
    ): String {
        if (keyword.isBlank()) return errorJson("关键词为空")

        val api =
            SearchResolver.resolveApiProvider()
                ?: return errorJson("搜索 API 未定位")
        val genericCall =
            SearchResolver.resolveGenericCall()
                ?: return errorJson("搜索请求方法未定位")

        val params = LinkedHashMap<String, String>()
        params["keyword"] = keyword
        params["type"] = USER_SEARCH_TYPE
        params["cursor"] = cursor.toString()
        params["count"] = count.toString()
        params["search_source"] = "normal_search"
        params["init_search_source"] = "normal_search"
        params["search_scene"] = "douyin_search"
        params["search_request_id"] = newRequestId()

        val call =
            genericCall.invoke(api, USER_SEARCH_PATH, params)
                ?: return errorJson("请求对象创建失败")
        val response =
            runCatching { ToolReflect.invokeOrThrow(call, "execute") }
                .getOrElse { return errorJson("请求执行失败: ${it.message ?: it}") }
        val body =
            readBodyText(response)
                ?: return errorJson("响应体为空")
        return parseUserResponse(body, cursor)
    }

    private fun parseUserResponse(
        bodyText: String,
        cursor: Int,
    ): String {
        val root = JSONObject(bodyText)
        val out = JSONObject()
        out.put("ok", true)
        out.put("nextCursor", root.optInt("cursor", cursor))
        out.put("hasMore", root.optInt("has_more", 0) == 1)

        val users = org.json.JSONArray()
        val list = root.optJSONArray("user_list") ?: org.json.JSONArray()
        for (i in 0 until list.length()) {
            val card = list.optJSONObject(i) ?: continue
            val rawData = card.optJSONObject("dynamic_patch")?.optString("raw_data") ?: continue
            val userInfo =
                runCatching { JSONObject(rawData).optJSONObject("user_info") }.getOrNull() ?: continue
            users.put(extractUserSummary(userInfo))
        }
        out.put("users", users)
        return out.toString()
    }

    private fun extractUserSummary(user: JSONObject): JSONObject {
        val out = JSONObject()
        val keys = user.keys()
        while (keys.hasNext()) {
            val key = keys.next()
            if (user.isNull(key)) continue
            val value = user.opt(key)
            if (value is String && value.isEmpty()) continue
            if (value is org.json.JSONArray && value.length() == 0) continue
            if (value is JSONObject && value.length() == 0) continue
            out.put(key, value)
        }
        return out
    }

    private fun newRequestId(): String {
        val time = java.text.SimpleDateFormat("yyyyMMddHHmmss", java.util.Locale.US).format(java.util.Date())
        val random =
            java.util.UUID
                .randomUUID()
                .toString()
                .replace("-", "")
                .uppercase()
                .take(16)
        return time + random
    }

    private fun readBodyText(response: Any): String? = ToolReflect.field(response, "body")?.toString()

    private fun parseResponse(
        bodyText: String,
        cursor: Int,
        filterType: Int?,
        query: String,
    ): String {
        val root = JSONObject(bodyText)
        val out = JSONObject()
        out.put("ok", true)
        out.put("nextCursor", root.optInt("cursor", cursor))
        out.put("hasMore", root.optInt("has_more", 0) == 1)

        val results = org.json.JSONArray()
        val cards = root.optJSONArray("business_data") ?: org.json.JSONArray()
        for (i in 0 until cards.length()) {
            val card = cards.optJSONObject(i) ?: continue
            val data = card.optJSONObject("data") ?: continue
            val type = data.optInt("type")
            if (filterType != null && type != filterType) continue
            val aweme = data.optJSONObject(AWEME_INFO)
            if (aweme != null) {
                results.put(extractVideoSummary(aweme, type))
            } else {

                val item = JSONObject()
                item.put("type", type)
                item.put("raw", data)
                results.put(item)
            }
        }
        out.put("results", results)
        return out.toString()
    }

    private fun extractVideoSummary(
        aweme: JSONObject,
        type: Int,
    ): JSONObject {
        val out = JSONObject()
        out.put("type", type)
        out.put("awemeId", aweme.optString("aweme_id"))
        out.put("awemeType", aweme.optInt("aweme_type"))
        out.put("desc", aweme.optString("desc"))
        aweme.optJSONObject("author")?.let { author ->
            out.put("authorUid", author.optString("uid"))
            out.put("authorNickname", author.optString("nickname"))
            out.put("authorSecUid", author.optString("sec_uid"))
        }
        aweme.optJSONObject("statistics")?.let { stats ->
            val s = JSONObject()
            for (name in listOf("digg_count", "comment_count", "share_count", "play_count", "collect_count")) {
                s.put(name, stats.optLong(name))
            }
            out.put("statistics", s)
        }
        aweme.optJSONObject("video")?.let { video ->
            video.optJSONObject("cover")?.let { cover ->
                firstUrl(cover)?.let { out.put("cover", it) }
            }
            video.optJSONObject("play_addr")?.let { play ->
                firstUrl(play)?.let { out.put("playUrl", it) }
            }
        }

        aweme.optJSONArray("images")?.let { images ->
            val arr = org.json.JSONArray()
            for (i in 0 until images.length()) {
                images.optJSONObject(i)?.let { img ->
                    firstUrl(img.optJSONObject("url_list") ?: img)?.let { arr.put(it) }
                }
            }
            if (arr.length() > 0) out.put("images", arr)
        }
        out.put("createTime", formatTime(aweme.optLong("create_time") / 1000))
        return out
    }

    private fun firstUrl(urlModel: JSONObject): String? {
        val list = urlModel.optJSONArray("url_list") ?: return null
        return list.optString(0).takeIf { it.isNotEmpty() }
    }

    private fun formatTime(seconds: Long): String =
        java.text
            .SimpleDateFormat("yyyy-MM-dd HH:mm:ss", java.util.Locale.getDefault())
            .format(java.util.Date(seconds * 1000))

    private fun errorJson(message: String): String = JSONObject().put("ok", false).put("error", message).toString()
}
