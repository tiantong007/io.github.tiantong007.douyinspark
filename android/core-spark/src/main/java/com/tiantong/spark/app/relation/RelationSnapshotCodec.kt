package com.tiantong.spark.app.relation

import org.json.JSONArray
import org.json.JSONObject

object RelationSnapshotCodec {
    fun encode(snapshot: RelationSnapshot): String = toJson(snapshot).toString()

    fun decode(text: String): RelationSnapshot? =
        runCatching { parse(JSONObject(text)) }.getOrNull()

    fun encodeList(list: List<RelationSnapshot>): String {
        val arr = JSONArray()
        list.forEach { arr.put(toJson(it)) }
        return JSONObject().put("snapshots", arr).toString()
    }

    fun decodeList(text: String): List<RelationSnapshot> =
        runCatching {
            val root = JSONObject(text)
            val arr = root.optJSONArray("snapshots") ?: JSONArray()
            (0 until arr.length()).mapNotNull { i -> parse(arr.optJSONObject(i)) }
        }.getOrElse { emptyList() }

    private fun toJson(s: RelationSnapshot): JSONObject =
        JSONObject().apply {
            put("date", s.date)
            put("complete", s.complete)
            put("collectedAt", s.collectedAt)
            put("following", users(s.following))
            put("followers", users(s.followers))
        }

    private fun users(list: List<RelationUser>): JSONArray {
        val arr = JSONArray()
        list.forEach { u ->
            arr.put(
                JSONObject().apply {
                    put("uid", u.uid)
                    put("secUid", u.secUid)
                    put("nickname", u.nickname)
                    put("uniqueId", u.uniqueId)
                    put("followStatus", u.followStatus)
                    put("followerStatus", u.followerStatus)
                },
            )
        }
        return arr
    }

    private fun parse(o: JSONObject?): RelationSnapshot? {
        o ?: return null
        val date = o.optString("date")
        if (date.isBlank()) return null
        return RelationSnapshot(
            date = date,
            complete = o.optBoolean("complete"),
            following = parseUsers(o.optJSONArray("following")),
            followers = parseUsers(o.optJSONArray("followers")),
            collectedAt = o.optString("collectedAt"),
        )
    }

    private fun parseUsers(arr: JSONArray?): List<RelationUser> {
        arr ?: return emptyList()
        return (0 until arr.length()).mapNotNull { i ->
            val u = arr.optJSONObject(i) ?: return@mapNotNull null
            RelationUser(
                uid = u.optString("uid"),
                secUid = u.optString("secUid"),
                nickname = u.optString("nickname"),
                uniqueId = u.optString("uniqueId"),
                followStatus = u.optInt("followStatus"),
                followerStatus = u.optInt("followerStatus"),
            )
        }
    }
}
