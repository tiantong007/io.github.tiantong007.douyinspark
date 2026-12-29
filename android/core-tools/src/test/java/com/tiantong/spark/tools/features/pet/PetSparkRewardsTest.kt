package com.tiantong.spark.tools.features.pet

import org.json.JSONArray
import org.json.JSONObject
import org.junit.Assert.*
import org.junit.Test

class PetSparkRewardsTest {
    private val state = JSONObject("""{"pets":[{"conversationShortId":"1","conversationFullId":"full"}]}""")
        .also { PetStatePolicy.select(it, "1") }
    private fun task(id: String, status: Int = 2, type: String = "spark") =
        JSONObject().put("task_id", id).put("task_status", status).put("token", "temporary")
            .put("reward", JSONObject().put("reward_type", type).put("reward_num", 3))

    @Test fun intersectionOnlyAndReceiptsNeverPersistTaskTokens() {
        val items = JSONArray(listOf(task("a"), task("b", 1), task("c", 3), task("d", type = "other"), task("e")))
        val calls = mutableListOf<String>()
        val errors = mutableListOf<String>()
        val result = PetSparkRewards.claim(state, "1", setOf("a","b","c","d","gone"), items, errors) {
            val info = it.getJSONObject("conversation_info")
            assertEquals("full", info.getString("conversation_id"))
            assertEquals("1", info.getString("conversation_short_id"))
            assertEquals(1, info.getInt("conversation_type"))
            assertEquals("pet", it.getString("enter_from"))
            assertEquals("temporary", it.getString("token"))
            calls += it.getString("task_id")
            JSONObject().put("status_code", 0).put("balance_spark", 17)
        }
        assertTrue(result.contains("已领取 1 项"))
        assertTrue(errors.isEmpty())
        assertEquals(listOf("a"), calls)
        assertEquals(17, state.getInt("sparkBalance"))
        assertEquals(3, state.getJSONArray("tasks").getJSONObject(0).getInt("task_status"))
        assertFalse(state.toString().contains("temporary"))
    }

    @Test fun dailyUsesOnlyUniqueClaimableSparkRewardsFromThisPetsCurrentCache() {
        assertTrue(PetSparkRewards.daily(state, "1", null) { error("unexpected") }.missingCache)
        val tasks = JSONArray(listOf(task("a"), task("b", 1), task("c", 3), task("d", type = "other"),
            task("bad"), task("bad"), task(""), task("null").put("task_id", JSONObject.NULL)))
        val calls = mutableListOf<String>()
        val report = PetSparkRewards.daily(state, "1", tasks) {
            calls += it.getString("task_id")
            JSONObject().put("status_code", 0)
        }
        assertEquals(listOf("a"), calls)
        assertEquals(SparkClaimReport(1, 1), report)
        assertFalse(state.toString().contains("temporary"))
        assertEquals(SparkClaimReport(), PetSparkRewards.daily(state, "1", JSONArray(listOf(task("a", 3)))) { error("unexpected") })
    }

    @Test fun numericTaskIdsAreMatchedWithoutChangingTheirWireType() {
        val items = JSONArray().put(task("a").put("task_id", 123))
        val report = PetSparkRewards.daily(state, "1", items) {
            assertEquals(123, it.get("task_id"))
            JSONObject().put("status_code", 0)
        }
        assertEquals(SparkClaimReport(1), report)
    }

    @Test fun staleAndMissingResponsesAreNotCreditedOrRetried() {
        val items = JSONArray(listOf(task("a"), task("b"), task("c"), task("d").apply { remove("token") }))
        val errors = mutableListOf<String>()
        var calls = 0
        val result = PetSparkRewards.claim(state, "1", linkedSetOf("a", "b", "c", "d"), items, errors) {
            calls++
            when (it.getString("task_id")) {
                "a" -> JSONObject().put("status_code", 996004)
                "b" -> JSONObject().put("code", 0)
                else -> error("temporary")
            }
        }
        assertEquals(3, calls)
        assertTrue(result.contains("已领取 0 项"))
        assertTrue(errors.single().startsWith("3 项"))
        assertFalse(errors.toString().contains("temporary"))
        assertEquals(listOf(3,2,2,2), state.getJSONArray("tasks").objects().map { it.getInt("task_status") })
    }
}
