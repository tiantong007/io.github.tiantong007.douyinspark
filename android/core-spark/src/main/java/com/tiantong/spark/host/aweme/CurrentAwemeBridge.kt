package com.tiantong.spark.host.aweme

import com.tiantong.spark.core.HostRuntime
import com.tiantong.spark.core.ModLog
import com.tiantong.spark.core.Reflect
import org.json.JSONObject

object CurrentAwemeBridge {
    private const val CENTER = "com.ss.android.ugc.aweme.detail.arch.DetailFeedSingletonCenter"

    fun currentAwemeJson(): String {
        val aweme =
            findCurrentAweme()
                ?: return JSONObject()
                    .put("ok", false)
                    .put("error", "当前没有打开的作品详情页（请先点开一个作品再调用）")
                    .toString()
        return runCatching { toJson(aweme) }.getOrElse {
            ModLog.e("读取当前作品失败：${it.message}")
            JSONObject().put("ok", false).put("error", "读取失败：${it.message}").toString()
        }
    }

    private fun findCurrentAweme(): Any? {
        val center = runCatching { HostRuntime.hostClass(CENTER) }.getOrNull() ?: return null
        val outer =
            runCatching { center.getField("b").get(null) as? Map<*, *> }
                .getOrNull() ?: return null
        for (inner in outer.values) {
            val map = inner as? Map<*, *> ?: continue
            map["fake_cover_aweme"]?.let { return it }
        }
        return null
    }

    private fun toJson(aweme: Any): String {
        val out =
            JSONObject()
                .put("ok", true)
                .put("aid", Reflect.field(aweme, "aid")?.toString() ?: "")
                .put("desc", Reflect.field(aweme, "desc")?.toString() ?: "")
                .put("createTime", (Reflect.field(aweme, "createTime") as? Number)?.toLong() ?: 0L)
                .put("userDigg", (Reflect.field(aweme, "userDigg") as? Number)?.toInt() ?: 0)
                .put("awemeType", (Reflect.field(aweme, "awemeType") as? Number)?.toInt() ?: 0)
                .put("shareUrl", Reflect.field(aweme, "shareUrl")?.toString() ?: "")
        (Reflect.field(aweme, "statistics") as? Any)?.let { st ->
            out.put(
                "statistics",
                JSONObject()
                    .put("diggCount", (Reflect.field(st, "diggCount") as? Number)?.toInt() ?: 0)
                    .put("commentCount", (Reflect.field(st, "commentCount") as? Number)?.toInt() ?: 0)
                    .put("playCount", (Reflect.field(st, "playCount") as? Number)?.toLong() ?: 0L)
                    .put("shareCount", (Reflect.field(st, "shareCount") as? Number)?.toInt() ?: 0),
            )
        }
        (Reflect.field(aweme, "author") as? Any)?.let { u ->
            out.put(
                "author",
                JSONObject()
                    .put("uid", Reflect.field(u, "uid")?.toString() ?: "")
                    .put("secUid", Reflect.field(u, "secUid")?.toString() ?: "")
                    .put("nickname", Reflect.field(u, "nickname")?.toString() ?: ""),
            )
        }
        return out.toString()
    }
}
