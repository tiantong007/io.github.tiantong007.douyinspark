package com.tiantong.spark.tools.features.pet

import org.json.JSONArray
import org.json.JSONObject

internal data class SparkClaimReport(
    val claimed: Int = 0,
    val skipped: Int = 0,
    val failed: Int = 0,
    val missingCache: Boolean = false,
) {
    fun summary(): String = "已领取 $claimed 项火星奖励" +
        if (skipped > 0) "，跳过 $skipped 项已领或状态变更的任务" else ""
}

internal object PetSparkRewards {
    const val ALREADY_CLAIMED = 996004

    fun daily(
        state: JSONObject,
        owner: String,
        tasks: JSONArray?,
        post: (JSONObject) -> JSONObject,
    ): SparkClaimReport {
        if (tasks == null) return SparkClaimReport(missingCache = true)
        val eligible = tasks.objects().filter {
            it.optInt("task_status") == 2 && it.optJSONObject("reward")?.optString("reward_type") == "spark" &&
                !it.isNull("task_id") && it.optString("task_id").isNotBlank()
        }.map { it.optString("task_id") }.toSet()
        if (eligible.isEmpty()) {
            PetStatePolicy.storeTasks(state, owner, tasks)
            return SparkClaimReport()
        }
        return collect(state, owner, eligible, tasks, post)
    }

    fun claim(
        state: JSONObject,
        owner: String,
        confirmed: Set<String>,
        tasks: JSONArray,
        errors: MutableList<String>,
        onClaimed: (Int) -> Unit = {},
        post: (JSONObject) -> JSONObject,
    ): String {
        val report = collect(state, owner, confirmed, tasks, post)
        if (report.failed > 0) errors += "${report.failed} 项火星奖励未确认，请打开抖音的「赚火星」后刷新核对"
        onClaimed(report.claimed)
        return report.summary()
    }

    private fun collect(
        state: JSONObject,
        owner: String,
        confirmed: Set<String>,
        tasks: JSONArray,
        post: (JSONObject) -> JSONObject,
    ): SparkClaimReport {
        val pet = requireNotNull(PetStatePolicy.pet(state, owner)) { "精灵已不在名单" }
        val full = pet.optString("conversationFullId")
        require(full.isNotBlank() && full != owner) { "会话信息不完整，请刷新精灵" }
        require(confirmed.isNotEmpty() && confirmed.none { it.isBlank() }) { "请先确认火星任务" }
        val conversation = JSONObject().put("conversation_type", 1)
            .put("conversation_id", full).put("conversation_short_id", owner)
        val byId = tasks.objects().groupBy { it.optString("task_id") }
        var claimed = 0
        var skipped = 0
        var failed = 0
        for (id in confirmed) {
            val task = byId[id]?.singleOrNull()
            if (task == null || task.optInt("task_status") != 2 ||
                task.optJSONObject("reward")?.optString("reward_type") != "spark") {
                skipped++
                continue
            }
            if (task.isNull("token") || task.optString("token").isBlank()) {
                failed++
                continue
            }
            val body = JSONObject().put("task_id", task.get("task_id")).put("token", task.get("token"))
                .put("enter_from", "pet").put("conversation_info", conversation)
            val reply = try {
                post(body)
            } catch (_: Exception) {
                failed++
                continue
            }
            when (reply.optInt("status_code", -1)) {
                0 -> {
                    claimed++
                    reply.optInt("balance_spark", -1).takeIf { it >= 0 }?.let {
                        pet.put("balanceSpark", it)
                        if (owner == PetStatePolicy.selectedShortId(state)) state.put("sparkBalance", it)
                    }
                }
                ALREADY_CLAIMED -> skipped++
                else -> { failed++; continue }
            }
            task.put("task_status", 3)
        }
        PetStatePolicy.storeTasks(state, owner, tasks)
        return SparkClaimReport(claimed, skipped, failed)
    }
}
