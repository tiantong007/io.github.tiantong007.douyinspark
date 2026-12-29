package com.tiantong.spark.tools.features.pet

import org.json.JSONObject

internal data class PetBatchFeed(val owners: List<String>, val foodId: Int, val price: Int) {
    companion object {
        fun parse(request: JSONObject): PetBatchFeed {
            val list = request.getJSONArray("owners")
            val owners = (0 until list.length()).map { list.getString(it) }.distinct()
            val id = request.getInt("foodId")
            val price = request.getInt("price")
            require(owners.isNotEmpty() && owners.none { it.isBlank() } && id > 0 && price >= 0) { "请重新选择食物和精灵" }
            require(price == 0 || (request.optBoolean("confirmed") &&
                request.optLong("maxCost", -1) == price.toLong() * owners.size)) { "请重新确认火星总额" }
            return PetBatchFeed(owners, id, price)
        }

        fun run(
            targets: List<String>,
            roster: List<String>,
            batch: PetBatchFeed?,
            alreadyFed: (String) -> Boolean,
            products: (String) -> List<JSONObject>,
            submit: (String, JSONObject) -> Unit,
        ): String {
            var success = 0
            var paidOnly = 0
            var unavailable = 0
            var failed = 0
            var firstError = ""
            val ids = batch?.owners ?: targets.distinct()
            val free = batch == null || batch.price == 0
            for (id in ids) {
                if (id !in roster) { unavailable++; continue }
                try {
                    if (alreadyFed(id)) { unavailable++; continue }
                    val menu = products(id).filterNot { it.optBoolean("is_duoshan_exclusive") }
                    val food = if (batch == null) menu.firstOrNull(PetFoodPolicy::isFree)
                        else menu.singleOrNull { it.optInt("food_id") == batch.foodId }
                    if (free && (food == null || !PetFoodPolicy.isFree(food))) {
                        if ((food?.optInt("price") ?: 0) > 0 ||
                            (food == null && menu.none(PetFoodPolicy::isFree) && menu.any { it.optInt("price") > 0 })) paidOnly++
                        else unavailable++
                        continue
                    }
                    if (food == null || food.optInt("price", -1) != (batch?.price ?: 0)) {
                        unavailable++
                        continue
                    }
                    submit(id, PetFoodPolicy.validate(menu, food.getInt("food_id"), batch?.price ?: 0, !free))
                    success++
                } catch (e: Exception) {
                    failed++
                    if (firstError.isEmpty()) firstError = PetAutomation.describe(e)
                    if (!free) break
                }
            }
            val result = buildString {
                append("喂养成功 $success/${ids.size}")
                if (!free) append("，已确认花费 ${success.toLong() * requireNotNull(batch).price} 火星")
                if (paidOnly > 0) append("，已跳过 $paidOnly 只需付费的精灵")
                if (unavailable > 0) append("，另跳过 $unavailable 只（已喂养、食物或名单变更）")
                if (failed > 0) append("，$failed 只未确认：$firstError")
                if (!free && failed > 0) append("，已停止，请核对余额")
            }
            check(failed == 0) { result }
            return result
        }
    }
}
