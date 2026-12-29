package com.tiantong.spark.tools.features.pet

import android.content.Context
import com.tiantong.spark.tools.features.pet.bridge.PetApiException
import com.tiantong.spark.tools.features.pet.bridge.PetHostApi
import com.tiantong.spark.tools.features.pet.bridge.PetHostNetwork
import org.json.JSONArray
import org.json.JSONObject

internal class PetRepository(private val context: Context) {

    fun fetchPetList(conversationShortId: String): JSONObject =
        post(
            "/ttgame/social_pet/pet/get_list_by_uid",
            conversationShortId,
            JSONObject()
                .put("limit", 20)
                .put("offset", 0)
                .put("sort_field_list", JSONArray(listOf(1, 2, 3, 4)))
                .put("with_flame_days", true)
                .put("with_flame_status", true)
                .put("source", "template_video"),
        )

    fun fetchFeedProducts(conversationShortId: String, exquisite: Boolean): JSONObject =
        post(
            "/ttgame/social_pet/feed/get",
            conversationShortId,
            JSONObject().put("is_exquisite_image", exquisite),
        )

    fun feedOne(conversationShortId: String, food: JSONObject, exquisite: Boolean): JSONObject =
        post("/ttgame/social_pet/feed", conversationShortId, PetFeedPolicy.singleBody(food, exquisite))

    fun fetchHome(conversationShortId: String): JSONObject =
        post(
            "/ttgame/social_pet/home/info",
            conversationShortId,
            JSONObject()
                .put("source", "Home")
                .put("module_list", JSONArray(listOf(2, 3, 5, 7))),
        )

    fun fetchBatchFeedInfo(conversationShortId: String): JSONObject =
        post(
            "/ttgame/social_pet/feed/GetBatchFeedInfo",
            conversationShortId,
            JSONObject().put("is_exquisite_image", false),
        )

    fun closenessInteract(conversationShortId: String): JSONObject =
        post("/ttgame/social_pet/closeness/interact", conversationShortId, JSONObject())

    fun claimCloseness(conversationShortId: String, behaviorId: Int): JSONObject =
        post(
            "/ttgame/social_pet/closeness/claim",
            conversationShortId,
            JSONObject().put("behavior_id", behaviorId),
        )

    fun refreshSpark(conversationShortId: String): JSONObject =
        post("/ttgame/social_pet/reward/spark_refresh", conversationShortId, JSONObject())

    fun sparkTasks(shortId: String): JSONArray? = PetHostApi.sparkTasks(shortId)

    fun claimSpark(body: JSONObject): JSONObject {
        val version = "1.0.0.1297"
        val response = PetHostApi.postJson(
            context, "https://api.amemv.com/aweme/im/growth/pet/task/reward",
            linkedMapOf("scm_version" to version, "scm_version_v2" to version), body,
        )
        return JSONObject(response.body)
    }

    private fun post(
        path: String,
        conversationShortId: String,
        body: JSONObject,
    ): JSONObject {
        val root = PetHostNetwork.postJson(context, path, conversationShortId, body)
        if (!root.has("code")) {
            throw PetApiException(-1, "响应缺少 code")
        }
        val code = root.optInt("code", Int.MIN_VALUE)
        if (code != 0) {
            throw PetApiException(code, root.optString("message"), root.optString("log_id"))
        }
        return root.optJSONObject("data")
            ?: throw PetApiException(code, "响应缺少 data", root.optString("log_id"))
    }
}
