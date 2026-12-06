package com.tiantong.spark.app.media

import org.json.JSONArray
import org.json.JSONObject

object MediaRecordCodec {
    fun decode(text: String): MediaRecord? = runCatching { parse(JSONObject(text)) }.getOrNull()

    fun encodeList(list: List<MediaRecord>): String {
        val arr = JSONArray()
        list.forEach { arr.put(toJson(it)) }
        return JSONObject().put("records", arr).toString()
    }

    fun decodeList(text: String): List<MediaRecord> =
        runCatching {
            val root = JSONObject(text)
            val arr = root.optJSONArray("records") ?: JSONArray()
            (0 until arr.length()).mapNotNull { i -> parse(arr.optJSONObject(i)) }
        }.getOrElse { emptyList() }

    private fun toJson(r: MediaRecord): JSONObject =
        JSONObject().apply {
            put("id", r.id)
            put("capturedAt", r.capturedAt)
            put("aid", r.aid)
            put("desc", r.desc)
            put("authorName", r.authorName)
            put("payload", r.payload)
        }

    private fun parse(o: JSONObject?): MediaRecord? {
        o ?: return null
        val id = o.optString("id")
        if (id.isBlank()) return null
        return MediaRecord(
            id = id,
            capturedAt = o.optString("capturedAt"),
            aid = o.optString("aid"),
            desc = o.optString("desc"),
            authorName = o.optString("authorName"),
            payload = o.optString("payload"),
        )
    }
}
