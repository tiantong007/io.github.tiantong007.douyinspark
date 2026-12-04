package com.tiantong.spark.tools.features.comment.bridge

import com.tiantong.spark.tools.core.JsonOut
import com.tiantong.spark.core.HostRuntime
import com.tiantong.spark.core.ModLog
import com.tiantong.spark.core.Reflect
import com.tiantong.spark.tools.features.account.bridge.AccountToolBridge
import com.tiantong.spark.tools.features.comment.resolver.CommentResolver
import org.json.JSONArray
import org.json.JSONObject
import java.lang.reflect.Method
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit

object CommentDeleteBridge {
    private const val COMMENT_API = "com.ss.android.ugc.aweme.comment.api.CommentRealApi"

    private const val CHANNEL_ID = 0
    private const val SERVICE_ID = "0"
    private const val COMMENT_SCENE = "0"
    private const val HOTSPOT_ID = ""

    fun deleteCommentsJson(
        awemeId: String,
        cids: List<String>,
    ): String {
        if (AccountToolBridge.getCurrentUserId().isNullOrBlank()) return JsonOut.err("未登录，无法删除评论")
        if (awemeId.isBlank()) return JsonOut.err("awemeId 不能为空")
        if (cids.isEmpty()) return JsonOut.err("cids 不能为空")

        val api = CommentResolver.api() ?: return JsonOut.err("评论接口创建失败")
        val method = resolveDeleteMethod() ?: return JsonOut.err("评论删除方法未定位")

        val results = JSONArray()
        for (cid in cids) {
            results.put(deleteOne(method, api, awemeId, cid))
        }
        return JSONObject().put("ok", true).put("results", results).toString()
    }

    private fun resolveDeleteMethod(): Method? =
        HostRuntime.hostClass(COMMENT_API).methods.firstOrNull { method ->
            val fields = CommentCommon.fieldIndexes(method).keys
            "cid" in fields && "aweme_id" in fields
        }



    private fun deleteOne(
        method: Method,
        api: Any,
        awemeId: String,
        cid: String,
    ): JSONObject {
        val item = JSONObject().put("id", cid)
        return runCatching {
            val args =
                CommentCommon.buildArgs(
                    method,
                    mapOf(
                        "cid" to cid,
                        "channel_id" to CHANNEL_ID,
                        "service_id" to SERVICE_ID,
                        "comment_scene" to COMMENT_SCENE,
                        "hotspot_id" to HOTSPOT_ID,
                        "aweme_id" to awemeId,
                    ),
                )
            val observable =
                method.invoke(api, *args)
                    ?: return@runCatching item.put("ok", false).put("error", "接口返回为空")
            val response =
                CommentCommon.awaitObservable(observable, "删除评论")
                    ?: return@runCatching item.put("ok", false).put("error", "请求无响应（超时）")
            val code = (Reflect.field(response, "status_code") as? Number)?.toInt() ?: 0
            if (code != 0) {
                item.put("ok", false).put("error", Reflect.field(response, "status_msg") as? String ?: "status_code=$code")
            } else {
                item.put("ok", true)
            }
        }.getOrElse { item.put("ok", false).put("error", (it.cause ?: it).toString()) }
    }



}
