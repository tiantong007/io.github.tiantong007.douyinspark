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

        assertFalse(PetStatePolicy.mergeHome(state, JSONObject(), "a"))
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

    @Test
    fun `zero balance is distinct from absent balance and total spark is not closeness`() {
        val state = JSONObject()
        val data = JSONObject("""{"pet_list":[
            {"conversation_short_id":"a","image_info":{"balance_spark":0,"total_spark":231,"level_num":3}},
            {"conversation_short_id":"b","image_info":{"level_num":1}}
        ]}""")
        assertTrue(PetStatePolicy.mergePetList(state, data, "a"))
        val pets = state.getJSONArray("pets")
        assertEquals(0, pets.getJSONObject(0).getInt("balanceSpark"))
        assertEquals(3, pets.getJSONObject(0).getInt("level"))
        assertFalse(pets.getJSONObject(1).has("balanceSpark"))
        assertFalse(state.has("closenessByPet"))
    }

    @Test
    fun `home details stay with their owner across selection changes and partial updates`() {
        val state = JSONObject()
        fun merge(id: String, value: Int) {
            PetStatePolicy.mergeHome(state, JSONObject().put("closeness", JSONObject().put("total", value)), id)
        }
        merge("a", 21)
        merge("b", 0)
        merge("", 302)
        PetStatePolicy.mergeHome(state, JSONObject("""{"closeness":{"level_target":50,"behavior_closeness":[]}}"""), "a")
        val details = state.getJSONObject("closenessByPet")
        assertEquals(2, details.length())
        assertEquals(21, details.getJSONObject("a").getInt("total"))
        assertEquals(50, details.getJSONObject("a").getInt("level_target"))
        assertEquals(0, details.getJSONObject("b").getInt("total"))
        assertEquals("a", state.getString("behaviorOwner"))
    }

    @Test
    fun `daily feed badges require individual replies and preserve earlier successes`() {
        val state = JSONObject()
        val result = PetFeedPolicy.summarize(listOf("a", "b", "c", "d"), JSONObject("""{"rets":[
            {"conv_id":"a","code":0,"feed_info":{}},{"conv_id":"b","code":996001},
            {"conv_id":"c","code":0},{"conv_id":"other","code":0,"feed_info":{}}
        ]}"""))
        PetFeedPolicy.record(state, "day1", result)
        val records = state.getJSONObject("feedResults")
        assertTrue(records.getBoolean("a"))
        assertFalse(records.getBoolean("b"))
        assertEquals(2, records.length())
        val retry = PetFeedPolicy.summarize(listOf("a"), JSONObject("""{"rets":[{"conv_id":"a","code":5}]}"""))
        PetFeedPolicy.record(state, "day1", retry)
        assertTrue(state.getJSONObject("feedResults").getBoolean("a"))
        PetFeedPolicy.record(state, "day2", retry)
        assertEquals("day2", state.getString("feedDay"))
        assertFalse(state.getJSONObject("feedResults").getBoolean("a"))
        assertFalse(state.getJSONObject("feedResults").has("b"))
    }

    @Test
    fun perPetDetailsAndEventsNeverChangeTheOtherOwner() {
        val state = JSONObject("""{"pets":[{"conversationShortId":"a","conversationFullId":"fA"},{"conversationShortId":"b","conversationFullId":"fB"}]}""")
        PetStatePolicy.select(state, "a")
        PetStatePolicy.mergeHome(state, JSONObject("""{"closeness":{"total":0,"behavior_closeness":[{"behavior_id":101}]}}"""), "a")
        PetStatePolicy.mergeHome(state, JSONObject("""{"closeness":{"total":42,"behavior_closeness":[{"behavior_id":102}]}}"""), "b")
        assertEquals(0, state.getInt("closeness"))
        assertEquals("a", state.getString("behaviorOwner"))
        assertEquals("b", PetStatePolicy.taskOwner(state, "fB"))
        assertEquals(null, PetStatePolicy.taskOwner(state, ""))
        assertEquals(null, PetStatePolicy.taskOwner(state, "wrong"))
        val original = JSONObject(state.toString())
        PetStatePolicy.storeTasks(state, "b", JSONArray("""[{"task_status":2,"reward":{"reward_type":"spark","reward_num":3},"title_v2":{"text":"连聊{days}天","template":{"days":"3"}},"token":"unused"}]"""))
        assertFalse(state.has("tasks"))
        PetStatePolicy.select(state, "b")
        val row = state.getJSONArray("tasks").getJSONObject(0)
        assertEquals(2, row.getInt("task_status"))
        assertEquals("连聊3天", row.getString("label"))
        assertFalse(row.has("token"))
        assertEquals("fB", state.getString("selectedConversationFullId"))
        assertEquals(1, PetStatePolicy.diff(original, state).getJSONObject("tasksByPet").length())
        assertTrue(runCatching { PetStatePolicy.select(state, "missing") }.isFailure)
    }

    @Test
    fun foodChoicesDoNotLeakAcrossOwnersOrAcceptPriceChanges() {
        val state = JSONObject().put("selectedConversationShortId", "a")
        val data = JSONObject("""{"food_info":{"list":[{"food_id":204,"price":0,"closeness":25},{"food_id":9,"price":3},{"food_id":2,"price":0,"is_duoshan_exclusive":true}]}}""")
        PetStatePolicy.mergeFeedProducts(state, data, "a")
        PetStatePolicy.mergeFeedProducts(state, JSONObject(), "b")
        val choices = state.getJSONObject("foodsByPet").getJSONArray("a").objects()
        assertEquals(3, choices.size)
        assertEquals(25, PetFoodPolicy.validate(choices, 204, 0, false).getInt("closeness"))
        assertTrue(runCatching { PetFoodPolicy.validate(choices, 9, 0, true) }.isFailure)
        assertTrue(runCatching { PetFoodPolicy.validate(choices, 9, 3, false) }.isFailure)
        assertTrue(runCatching { PetFoodPolicy.validate(choices, 2, 0, true) }.isFailure)
        assertEquals(9, PetFoodPolicy.validate(choices, 9, 3, true).getInt("food_id"))
        assertFalse(PetFoodPolicy.isFree(JSONObject("""{"price":0,"is_free":false}""")))
    }

    @Test
    fun onlySelectedAndClaimableRewardsAreSentOnce() {
        val rows = JSONArray("""[{"behavior_id":101,"is_claimable":true},{"behavior_id":102,"reward_ts":1},{"behavior_id":105,"is_claimable":true},{"behavior_id":101,"is_claimable":true}]""").objects()
        assertEquals(listOf(101, 105), PetTaskPolicy.claimIds(rows, null))
        assertEquals(listOf(105), PetTaskPolicy.claimIds(rows, setOf(105, 102)))
        assertTrue(PetTaskPolicy.claimIds(rows, emptySet()).isEmpty())
        assertFalse(PetTaskPolicy.canInteract(rows[1]))
        assertTrue(PetTaskPolicy.canInteract(JSONObject().put("behavior_id", 102)))
    }

    @Test
    fun fallbackUsesMatchingPeerOnlyAndRetainsKnownName() {
        val snap = ConversationSnapshot("full", "", "", "", "peer", 0, 0, "", 0, 0,
            hasSpark = false, needsRenewal = false, isGroup = false, updatedAt = 0)
        val friends = listOf("full" to "short")
        val nicknames = mapOf("peer" to "昵称")
        assertEquals("昵称", PetNamePolicy.resolve(listOf(snap), friends, nicknames)["short"])
        assertEquals("备注", PetNamePolicy.resolve(listOf(snap.copy(remark = "备注")), friends, nicknames)["short"])
        assertTrue(PetNamePolicy.resolve(listOf(snap.copy(isGroup = true)), friends, nicknames).isEmpty())
        val state = JSONObject("""{"pets":[{"conversationShortId":"short","name":"已有名字"}]}""")
        PetStatePolicy.mergePetList(state, JSONObject("""{"pet_list":[{"conversation_short_id":"short"}]}"""), "")
        assertEquals("已有名字", PetStatePolicy.pet(state, "short")?.getString("name"))
    }

    @Test
    fun aPageRequestIsConsumedOnlyOnceAndCannotBeReplacedByAnOldClick() {
        val requests = com.tiantong.spark.app.provider.PetPageRequest
        val first = requests.issue("a")
        val next = requests.issue("b")
        assertEquals(null, requests.take(first))
        assertEquals(null, requests.take("wrong"))
        assertEquals("b", requests.take(next))
        assertEquals(null, requests.take(next))
    }

    @Test
    fun singleFeedUsesOrdinaryFoodFieldsAndDoesNotSendBatchParameters() {
        val food = JSONObject("""{"food_id":204,"price":0,"is_free":true}""")
        val body = PetFeedPolicy.singleBody(food, true)
        assertEquals(6, body.length())
        assertEquals(204, body.getInt("food_id"))
        assertEquals(0, body.getInt("food_price"))
        assertEquals("", body.getString("same_food_id"))
        assertTrue(body.getBoolean("is_exquisite_image"))
        assertFalse(body.getBoolean("is_post_free"))
        assertFalse(body.getBoolean("skip_post_free_check"))
        assertFalse(body.has("conv_ids"))
        assertFalse(body.has("is_exquisite_image_map"))
        assertEquals(3, PetFeedPolicy.singleBody(food.put("price", 3).put("is_free", false), false).getInt("food_price"))
    }

    @Test
    fun singleFeedNeedsInfoAndRecordsOnlyTheConfirmedPet() {
        val state = JSONObject("""{"selectedConversationShortId":"a","pets":[{"conversationShortId":"a"},{"conversationShortId":"b"}]}""")
        assertTrue(runCatching { PetFeedPolicy.recordSingle(state, "today", "a", JSONObject("""{"rets":[]}""")) }.isFailure)
        assertFalse(state.has("feedDay"))
        PetFeedPolicy.recordSingle(state, "today", "a", JSONObject("""{"info":{},"balance_spark":4}"""))
        assertEquals(4, state.getInt("sparkBalance"))
        assertTrue(state.getJSONObject("feedResults").getBoolean("a"))
        assertFalse(state.getJSONObject("feedResults").has("b"))
        PetStatePolicy.mergeHome(state, JSONObject("""{"current_image":{"quality":4}}"""), "b")
        assertTrue(PetStatePolicy.pet(state, "b")!!.getBoolean("exquisite"))
        assertFalse(PetStatePolicy.pet(state, "a")!!.optBoolean("exquisite"))
    }

    @Test
    fun sparkTaskListIncludesOnlySparkRewardsAndDropsTokens() {
        val state = JSONObject().put("selectedConversationShortId", "a")
        PetStatePolicy.storeTasks(state, "a", JSONArray("""[
            {"task_id":"1","task_status":2,"current_times":1,"total_times":1,"reward":{"reward_type":"spark","reward_num":5},"token":"unused","title_v2":{"text":"每日任务{suffix}"}},
            {"task_id":"2","reward":{"reward_type":"props_freeze","reward_num":1}},
            {"task_id":"3"}
        ]"""))
        val rows = state.getJSONArray("tasks")
        assertEquals(1, rows.length())
        assertEquals(5, rows.getJSONObject(0).getInt("sparkReward"))
        assertEquals("每日任务", rows.getJSONObject(0).getString("label"))
        assertFalse(rows.getJSONObject(0).has("token"))
    }

    @Test
    fun duoshanOnlySnowPuddingCannotBeSelectedEvenWhenFree() {
        val data = JSONObject("""{"food_info":{"list":[{"food_id":1043,"cfg":"{\"foodName\":\"雪人布丁\"}","price":0,"closeness":20,"is_free":true,"is_duoshan_exclusive":true}]}}""")
        val menu = PetFoodPolicy.catalog(data)
        assertEquals("雪人布丁", menu.single().getString("food_name"))
        assertEquals(20, menu.single().getInt("closeness"))
        assertEquals(null, PetFoodPolicy.selectFree(data))
        assertTrue(runCatching { PetFoodPolicy.validate(menu, 1043, 0, true) }.isFailure)
    }
}
