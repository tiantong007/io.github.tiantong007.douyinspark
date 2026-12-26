package com.tiantong.spark.tools.features.pet

import com.tiantong.spark.app.config.model.ConversationSnapshot
import org.json.JSONArray
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class PetStatePolicyTest {
    @Test
    fun `candidate order starts with cached pet and ignores group fallback`() {
        val state =
            JSONObject()
                .put(
                    "pets",
                    JSONArray().put(JSONObject().put("conversationShortId", "friend-1")),
                )

        val candidates =
            PetStatePolicy.candidateShortIds(
                state,
                preferred = "group-1",
                hostFriendIds = listOf("friend-2", "friend-1"),
            )

        assertEquals(listOf("friend-1", "group-1", "friend-2"), candidates)
    }

    @Test
    fun `empty batch preserves existing pets and food`() {
        val state =
            JSONObject()
                .put(
                    "pets",
                    JSONArray().put(JSONObject().put("conversationShortId", "friend-1")),
                )
                .put("food", JSONObject().put("food_id", 991))

        assertFalse(PetStatePolicy.mergeBatch(state, JSONObject(), "group-1"))
        assertEquals(1, state.getJSONArray("pets").length())
        assertEquals(991, state.getJSONObject("food").getInt("food_id"))
    }

    @Test
    fun `valid batch replaces selection and clears stale full id`() {
        val state =
            JSONObject()
                .put("selectedConversationShortId", "group-1")
                .put("selectedConversationFullId", "group-full")
                .put("food", JSONObject().put("food_id", 88204))
        val batch =
            JSONObject()
                .put(
                    "pet_list",
                    JSONArray().put(
                        JSONObject()
                            .put("conversation_short_id", "friend-1")
                            .put("conversation_full_id", "friend-full")
                            .put("image_info", JSONObject().put("level_num", 16))
                            .put("friend_info", JSONObject().put("nickname", "好友")),
                    ),
                )
                .put("food", JSONObject().put("food_id", 991).put("price", 0))

        assertTrue(PetStatePolicy.mergeBatch(state, batch, "group-1"))
        assertEquals("friend-1", state.getString("selectedConversationShortId"))
        assertEquals("friend-full", state.getString("selectedConversationFullId"))
        assertEquals(88204, state.getJSONObject("food").getInt("food_id"))
    }

    @Test
    fun `pet list merge includes self pet and selects pet with full id`() {
        val state = JSONObject()
        val data =
            JSONObject()
                .put(
                    "pet_list",
                    JSONArray().put(
                        JSONObject()
                            .put("conversation_short_id", "friend-1")
                            .put("conversation_full_id", "0:1:1:2")
                            .put("flame_status", 1)
                            .put("flame_days", 12)
                            .put("image_info", JSONObject().put("level_num", 16).put("pet_elf_name", "小火人"))
                            .put("friend_info", JSONObject().put("nickname", "好友").put("avatar_url", "https://a")),
                    ),
                )
                .put(
                    "self_pet_elf_info",
                    JSONObject()
                        .put("conversation_short_id", "self-1")
                        .put("conversation_full_id", "")
                        .put("flame_status", 1)
                        .put("image_info", JSONObject().put("level_num", 15))
                        .put("friend_info", JSONObject().put("nickname", "自己")),
                )

        assertTrue(PetStatePolicy.mergePetList(state, data, ""))
        assertEquals(2, state.getJSONArray("pets").length())
        assertEquals("self-1", state.getJSONArray("pets").getJSONObject(0).getString("conversationShortId"))
        assertEquals("friend-1", state.getString("selectedConversationShortId"))
        assertEquals("0:1:1:2", state.getString("selectedConversationFullId"))
        assertEquals(12, state.getJSONArray("pets").getJSONObject(1).getInt("flameDays"))
        assertEquals(listOf("self-1", "friend-1"), PetStatePolicy.flamePetShortIds(state))
    }

    @Test
    fun `empty pet list keeps existing cache`() {
        val state =
            JSONObject().put(
                "pets",
                JSONArray().put(JSONObject().put("conversationShortId", "friend-1").put("flameStatus", 1)),
            )

        assertFalse(PetStatePolicy.mergePetList(state, JSONObject(), ""))
        assertEquals(1, state.getJSONArray("pets").length())
    }

    @Test
    fun `pet name uses remark and falls back to nickname`() {
        val snapshots =
            listOf(
                ConversationSnapshot(
                    conversationId = "full-1",
                    name = "真实昵称",
                    remark = "备注名",
                    avatar = "",
                    peerUid = "1",
                    days = 0,
                    state = 0,
                    stateText = "",
                    recoverDays = 0,
                    recoverNeedDays = 0,
                    hasSpark = false,
                    needsRenewal = false,
                    isGroup = false,
                    updatedAt = 0,
                ),
            )
        val displayNames =
            PetNamePolicy.resolve(
                snapshots,
                friendConversationIds = listOf("full-1" to "short-1"),
            )
        val data =
            JSONObject().put(
                "pet_list",
                JSONArray()
                    .put(
                        JSONObject()
                            .put("conversation_short_id", "short-1")
                            .put("conversation_full_id", "full-1")
                            .put("friend_info", JSONObject().put("nickname", "真实昵称")),
                    )
                    .put(
                        JSONObject()
                            .put("conversation_short_id", "short-2")
                            .put("conversation_full_id", "full-2")
                            .put("friend_info", JSONObject().put("nickname", "无备注昵称")),
                    ),
            )
        val state = JSONObject()

        assertTrue(PetStatePolicy.mergePetList(state, data, "", displayNames))
        assertEquals("备注名", state.getJSONArray("pets").getJSONObject(0).getString("name"))
        assertEquals("无备注昵称", state.getJSONArray("pets").getJSONObject(1).getString("name"))
    }

    @Test
    fun `flame pet ids skip pets without active flame`() {
        val state =
            JSONObject().put(
                "pets",
                JSONArray()
                    .put(JSONObject().put("conversationShortId", "a").put("flameStatus", 1))
                    .put(JSONObject().put("conversationShortId", "b").put("flameStatus", 0))
                    .put(JSONObject().put("conversationShortId", "c").put("flameStatus", 2)),
            )

        assertEquals(listOf("a", "c"), PetStatePolicy.flamePetShortIds(state))
    }

    @Test
    fun `feed products prefer free latiao and skip duoshan exclusive`() {
        val data =
            JSONObject().put(
                "food_info",
                JSONObject().put(
                    "list",
                    JSONArray()
                        .put(
                            JSONObject()
                                .put("food_id", 1042)
                                .put("price", 0)
                                .put("is_free", true)
                                .put("is_duoshan_exclusive", true)
                                .put("cfg", "{\"foodName\":\"圣诞甜甜圈\"}"),
                        )
                        .put(
                            JSONObject()
                                .put("food_id", 881041)
                                .put("price", 1)
                                .put("is_free", false)
                                .put("cfg", "{\"foodName\":\"圣诞树松饼\"}"),
                        )
                        .put(
                            JSONObject()
                                .put("food_id", 88204)
                                .put("price", 0)
                                .put("is_free", true)
                                .put("label", "每日首次免费")
                                .put("cfg", "{\"foodName\":\"辣条\"}"),
                        ),
                ),
            )

        val food = PetFoodPolicy.selectFree(data)
        assertEquals(88204, food?.optInt("food_id"))
        assertEquals("辣条", food?.let { PetFoodPolicy.foodName(it) })

        val state = JSONObject()
        assertTrue(PetStatePolicy.mergeFeedProducts(state, data))
        assertEquals(88204, state.getJSONObject("food").getInt("food_id"))
        assertEquals("辣条", state.getJSONObject("food").getString("food_name"))
    }

    @Test
    fun `no free food keeps paid food for display and skips free selection`() {
        val data =
            JSONObject().put(
                "food_info",
                JSONObject().put(
                    "list",
                    JSONArray()
                        .put(
                            JSONObject()
                                .put("food_id", 1042)
                                .put("price", 0)
                                .put("is_free", true)
                                .put("is_duoshan_exclusive", true)
                                .put("cfg", "{\"foodName\":\"圣诞甜甜圈\"}"),
                        )
                        .put(
                            JSONObject()
                                .put("food_id", 88204)
                                .put("price", 1)
                                .put("is_free", false)
                                .put("cfg", "{\"foodName\":\"辣条\"}"),
                        ),
                ),
            )

        assertEquals(null, PetFoodPolicy.selectFree(data))
        val state = JSONObject()
        assertTrue(PetStatePolicy.mergeFeedProducts(state, data))
        assertEquals(88204, state.getJSONObject("food").getInt("food_id"))
        assertEquals(1, state.getJSONObject("food").getInt("price"))
    }

    @Test
    fun `partial home response does not zero missing cache fields`() {
        val state =
            JSONObject()
                .put("closeness", 11755)
                .put("levelNum", 16)
                .put("sparkBalance", 101)

        assertFalse(PetStatePolicy.mergeHome(state, JSONObject()))
        assertEquals(11755, state.getInt("closeness"))
        assertEquals(16, state.getInt("levelNum"))
        assertEquals(101, state.getInt("sparkBalance"))
    }

    @Test
    fun `feed summary requires every unique target to succeed`() {
        val data =
            JSONObject().put(
                "rets",
                JSONArray()
                    .put(JSONObject().put("conv_id", "a").put("code", 0).put("feed_info", JSONObject()))
                    .put(JSONObject().put("conv_id", "a").put("code", 0).put("feed_info", JSONObject())),
            )

        val summary = PetFeedPolicy.summarize(listOf("a", "b"), data)

        assertEquals(1, summary.success)
        assertFalse(summary.completed)
        assertTrue(summary.error != null)
    }

    @Test
    fun `feed summary is complete only when all targets succeed`() {
        val data =
            JSONObject().put(
                "rets",
                JSONArray()
                    .put(JSONObject().put("conv_id", "a").put("code", 0).put("feed_info", JSONObject()))
                    .put(JSONObject().put("conv_id", "b").put("code", 0).put("feed_info", JSONObject())),
            )

        val summary = PetFeedPolicy.summarize(listOf("a", "b"), data)

        assertEquals(2, summary.success)
        assertTrue(summary.completed)
        assertEquals(null, summary.error)
    }
}
