package com.tiantong.spark.tools.features.pet

import org.json.JSONArray
import org.json.JSONObject
import org.junit.Assert.*
import org.junit.Test

class PetBatchFeedTest {
    private fun food(id: Int, price: Int) = JSONObject().put("food_id", id).put("price", price)
    private val roster = listOf("free", "paid", "fed", "other", "new")
    private fun request(price: Int) = JSONObject().put("foodId", 88204).put("price", price)
        .put("owners", JSONArray(listOf("free", "paid", "fed", "other", "removed", "free")))

    @Test fun selectedFreeNeverFallsBackOrFeedsAnUnconfirmedPet() {
        val calls = mutableListOf<String>()
        val batch = PetBatchFeed.parse(request(0))
        val result = PetBatchFeed.run(roster, roster, batch, { it == "fed" }, {
            when (it) {
                "free" -> listOf(food(2, 0), food(88204, 0))
                "paid" -> listOf(food(88204, 1))
                "other" -> listOf(food(2, 0))
                else -> error("wrong scope")
            }
        }) { id, choice -> calls += id + choice.getInt("food_id") }
        assertEquals(listOf("free88204"), calls)
        assertTrue(result.contains("1/5"))
        assertTrue(result.contains("跳过 1 只需付费"))
    }

    @Test fun paidRequiresExactLimitAndStopsIfUncertain() {
        val req = request(3).put("maxCost", 15)
        assertTrue(runCatching { PetBatchFeed.parse(req) }.isFailure)
        req.put("confirmed", true).put("maxCost", 18)
        assertTrue(runCatching { PetBatchFeed.parse(req) }.isFailure)
        val batch = PetBatchFeed.parse(req.put("maxCost", 15))
        val calls = mutableListOf<String>()
        val failure = runCatching {
            PetBatchFeed.run(roster, roster, batch, { false }, { listOf(food(88204, if (it == "free") 4 else 3)) }) { id, _ ->
                calls += id
                if (id == "fed") error("未确认")
            }
        }.exceptionOrNull()
        assertEquals(listOf("paid", "fed"), calls)
        assertTrue(failure?.message.orEmpty().contains("已确认花费 3 火星"))
        assertTrue(failure?.message.orEmpty().contains("已停止"))
    }

    @Test fun automaticNeverUsesPaidExclusiveOrAmbiguousZeroPrice() {
        val calls = mutableListOf<String>()
        PetBatchFeed.run(roster, roster, null, { it == "fed" }, {
            listOf(food(1, 4), food(2, 0).put("is_duoshan_exclusive", true),
                food(3, 0).put("is_free", false)) + if (it == "free") listOf(food(4, 0)) else emptyList()
        }) { id, choice -> calls += id + choice.getInt("food_id") }
        assertEquals(listOf("free4"), calls)
    }
}
