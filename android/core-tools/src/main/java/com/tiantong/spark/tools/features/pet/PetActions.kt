package com.tiantong.spark.tools.features.pet

import com.tiantong.spark.core.TimeFmt
import org.json.JSONObject

internal data class PetTaskResult(
    val interacted: Boolean,
    val fed: Boolean,
    val claimed: Int,
    val skipped: Int,
    val failed: Int,
    val reason: String,
) {
    fun message(): String = listOfNotNull(
        if (interacted) "已互动" else null,
        if (fed) "免费喂养成功" else null,
        if (claimed > 0) "已领取 $claimed 项" else null,
        if (skipped > 0) "跳过 $skipped 项" else null,
    ).joinToString("，").ifBlank { "暂无可领取亲密度" }
}

internal object PetTaskPolicy {
    fun canInteract(row: JSONObject): Boolean = row.optInt("behavior_id") == 102 &&
        !row.optBoolean("is_claimable") && row.optLong("reward_ts") <= 0L

    fun claimIds(rows: List<JSONObject>, selected: Set<Int>?): List<Int> =
        rows.filter { it.optBoolean("is_claimable") }.map { it.optInt("behavior_id") }
            .filter { it > 0 && (selected == null || it in selected) }.distinct()
}

internal class PetActions(private val repo: PetRepository, private val state: JSONObject) : PetDailyActions {
    var completed = 0
        private set

    fun home(id: String): JSONObject {
        val data = repo.fetchHome(id)
        val closeness = data.optJSONObject("closeness")
        require(closeness != null && closeness.optInt("total", -1) >= 0) { "未返回亲密度，保留上次记录" }
        PetStatePolicy.mergeHome(state, data, id)
        repo.guard.reconcileHome(id, closeness.optJSONArray("behavior_closeness").objects())
        return closeness
    }

    private fun exquisite(id: String) = PetStatePolicy.pet(state, id)?.optBoolean("exquisite") == true

    fun products(id: String): List<JSONObject> {
        val data = repo.fetchFeedProducts(id, exquisite(id))
        require(PetStatePolicy.mergeFeedProducts(state, data, id)) { "暂无可用食物" }
        return PetFoodPolicy.catalog(data)
    }

    fun checkFeedList(id: String): Int {
        val (ids, batch) = eligible(id)
        val allowed = ids.toSet()
        for (pet in state.optJSONArray("pets").objects()) {
            pet.put("feedAvailable", pet.optString("conversationShortId") in allowed)
        }
        state.put("batchFoods", org.json.JSONArray(PetFoodPolicy.catalog(batch)))
        val food = batch.optJSONObject("food")
        val offer = JSONObject()
        if (food != null) {
            for (key in listOf("food_id", "price", "closeness", "is_free")) {
                if (!food.isNull(key)) offer.put(key, food.opt(key))
            }
            offer.put("food_name", PetFoodPolicy.foodName(food))
        }
        state.put("batchOffer", offer)
        return ids.size
    }

    private fun eligible(id: String): Pair<List<String>, JSONObject> {
        val batch = repo.fetchBatchFeedInfo(id)
        val list = batch.optJSONArray("pet_list") ?: error("未取得可喂养名单，未提交")
        return PetStatePolicy.petShortIds(list) to batch
    }

    fun feedOne(id: String, request: JSONObject): String {
        home(id)
        return submitSingle(id, request, refreshHome = true)
    }

    private fun submitSingle(id: String, request: JSONObject, refreshHome: Boolean): String {
        val price = request.getInt("price")
        val food = PetFoodPolicy.validate(products(id), request.getInt("foodId"), price, request.optBoolean("confirmed"))
        return submitFood(id, food, refreshHome)
    }

    private fun submitFood(id: String, food: JSONObject, refreshHome: Boolean): String {
        val price = food.getInt("price")
        if (price > 0) {
            val balance = repo.refreshSpark(id).optInt("BalanceSpark", -1)
            if (balance >= 0) {
                if (id == PetStatePolicy.selectedShortId(state)) state.put("sparkBalance", balance)
                PetStatePolicy.pet(state, id)?.put("balanceSpark", balance)
            }
            require(balance >= price) { if (balance < 0) "余额未确认，未扣费" else "余额不足，未扣费" }
        }
        val data = repo.feedOne(id, food, exquisite(id))
        PetFeedPolicy.recordSingle(state, TimeFmt.fmt("yyyy-MM-dd"), id, data)
        completed++
        val updated = runCatching {
            if (refreshHome) home(id)
            products(id)
        }.isSuccess
        return if (updated) "喂养成功 1/1" else "喂养成功，详情未更新，请刷新"
    }

    override fun claimSpark(id: String): SparkClaimReport =
        PetSparkRewards.daily(state, id, repo.sparkTasks(id), repo::claimSpark).also { completed += it.claimed }

    override fun feedFree(targets: List<String>): String = feedBatch(targets, null)

    fun feedBatch(targets: List<String>, batch: PetBatchFeed?): String {
        val today = TimeFmt.fmt("yyyy-MM-dd")
        val fed = state.takeIf { it.optString("feedDay") == today }?.optJSONObject("feedResults")
        return PetBatchFeed.run(targets, PetStatePolicy.cachedPetShortIds(state), batch, alreadyFed = { id ->
            fed?.optBoolean(id) == true || home(id).optJSONArray("behavior_closeness").objects().any {
                it.optInt("behavior_id") == 103 && (it.optBoolean("is_claimable") || it.optLong("reward_ts") > 0)
            }
        }, products = ::products) { id, food ->
            submitFood(id, food, refreshHome = true)
        }
    }

    override fun behaviors(id: String): List<JSONObject> =
        home(id).getJSONArray("behavior_closeness").objects()

    private val unchanged = mutableMapOf<String, Pair<Long, List<JSONObject>>>()

    override fun interact(id: String): Boolean {
        unchanged.remove(id)
        val rows = behaviors(id)
        val changed = interactIfNeeded(id, rows)
        if (!changed) unchanged[id] = System.nanoTime() to rows
        return changed
    }

    override fun dailyBehaviors(id: String, beforeClaim: Boolean): List<JSONObject> {
        val cached = unchanged.remove(id)
        if (!beforeClaim && cached != null && System.nanoTime() - cached.first in 0L..1_500_000_000L) {
            return cached.second
        }
        return behaviors(id)
    }

    private fun interactIfNeeded(id: String, rows: List<JSONObject>): Boolean {
        if (rows.none(PetTaskPolicy::canInteract)) return false
        PetStatePolicy.mergeHome(state, repo.closenessInteract(id), id)
        completed++
        return true
    }

    override fun claim(id: String, behaviors: List<Int>): ClaimReport {
        val errors = mutableListOf<String>()
        var claimed = 0
        for (behavior in behaviors) {
            val previous = repo.guard.status(id, "c:$behavior")
            if (previous.isNotBlank()) {
                if (previous == com.tiantong.spark.app.config.PetReceipts.PENDING) errors += "亲密度领取待确认"
                continue
            }
            runCatching {
                val result = repo.claimCloseness(id, behavior)
                claimed++
                completed++
                PetStatePolicy.mergeHome(state, result, id)
            }.onFailure { errors += PetAutomation.describe(it) }
        }
        if (claimed > 0) runCatching { home(id) }.onFailure { errors += "已提交，请刷新核对进度" }
        return ClaimReport(claimed, errors)
    }

    fun perform(id: String, selected: Set<Int>?, allowInteraction: Boolean, freeFoodId: Int = 0): PetTaskResult {
        var rows = behaviors(id)
        val errors = mutableListOf<String>()
        var fed = false
        if (freeFoodId > 0 && selected?.contains(103) == true && rows.any {
                it.optInt("behavior_id") == 103 && !it.optBoolean("is_claimable") && it.optLong("reward_ts") <= 0
            }) {
            runCatching {
                submitSingle(id, JSONObject().put("foodId", freeFoodId).put("price", 0), refreshHome = false)
                fed = true
            }.onFailure { errors += PetAutomation.describe(it) }
        }
        var interacted = false
        if (allowInteraction && (selected == null || 102 in selected)) {
            runCatching { interacted = interactIfNeeded(id, rows) }.onFailure { errors += PetAutomation.describe(it) }
        }
        if (fed || interacted) rows = behaviors(id)
        val ids = PetTaskPolicy.claimIds(rows, selected)
        val report = claim(id, ids)
        errors += report.errors
        val skipped = selected?.count { it !in ids && !(it == 102 && interacted) && !(it == 103 && fed) } ?: 0
        return PetTaskResult(interacted, fed, report.count, skipped, errors.size, errors.firstOrNull().orEmpty())
    }
}
