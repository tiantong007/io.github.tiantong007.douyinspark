package com.tiantong.spark.tools.features.pet

import com.tiantong.spark.app.config.PetDailyPlan
import org.json.JSONObject

internal data class ClaimReport(val count: Int, val errors: List<String>)

internal interface PetDailyActions {
    fun claimSpark(id: String): SparkClaimReport
    fun feedFree(targets: List<String>): String
    fun interact(id: String): Boolean
    fun behaviors(id: String): List<JSONObject>
    fun dailyBehaviors(id: String, beforeClaim: Boolean): List<JSONObject> = behaviors(id)
    fun claim(id: String, behaviors: List<Int>): ClaimReport
}

internal object PetDailyRunner {
    fun run(
        plan: PetDailyPlan,
        roster: List<String>,
        ops: PetDailyActions,
        notes: MutableList<String>,
        errors: MutableList<String>,
    ) {
        require(plan.enabled)
        val targets = plan.targets(roster)
        if (targets.isEmpty()) {
            errors += "指定精灵不在最新名单中，未执行"
            return
        }
        notes += "本次 ${targets.size} 只"
        if (!plan.all && targets.size != plan.ids.size) notes += "跳过已离开名单的 ${plan.ids.size - targets.size} 只"
        fun failed(label: String, error: Throwable) {
            errors += "$label：${PetAutomation.describe(error)}"
        }
        if ("feed" in plan.jobs) {
            runCatching { ops.feedFree(targets) }.onSuccess { notes += it }.onFailure { failed("免费喂养", it) }
        }
        if ("play" in plan.jobs) {
            var count = 0
            for (id in targets) runCatching { ops.interact(id) }
                .onSuccess { if (it) count++ }.onFailure { failed("互动", it) }
            notes += "互动 $count 只"
        }
        if (plan.jobs.any { it != "spark" }) refreshCloseness(targets, plan, ops, notes, errors)
        if ("spark" in plan.jobs) {
            val reports = targets.mapNotNull { id ->
                runCatching { ops.claimSpark(id) }.onFailure { failed("领取火星", it) }.getOrNull()
            }
            val missing = reports.count { it.missingCache }
            val none = reports.count { !it.missingCache && it.claimed + it.skipped + it.failed == 0 }
            val skipped = reports.sumOf { it.skipped }
            val failedCount = reports.sumOf { it.failed }
            notes += "领取火星 ${reports.sumOf { it.claimed }} 项"
            if (none > 0) notes += "$none 只暂无可领火星"
            if (skipped > 0) notes += "跳过 $skipped 项已领或状态变更的火星奖励"
            if (missing > 0) notes += "跳过 $missing 只缺少缓存的精灵，请在抖音打开对应的「赚火星」"
            if (failedCount > 0) errors += "$failedCount 项火星奖励未确认，请刷新核对"
        }
    }

    private fun refreshCloseness(
        targets: List<String>, plan: PetDailyPlan, ops: PetDailyActions,
        notes: MutableList<String>, errors: MutableList<String>,
    ) {
        fun failed(label: String, error: Throwable) {
            errors += "$label：${PetAutomation.describe(error)}"
        }
        val refreshed = linkedMapOf<String, List<Int>>()
        for (id in targets) runCatching { PetTaskPolicy.claimIds(ops.dailyBehaviors(id, beforeClaim = "claim" in plan.jobs), null) }
            .onSuccess { refreshed[id] = it }.onFailure { failed("刷新亲密度", it) }
        notes += "亲密度 ${refreshed.size}/${targets.size}"
        if ("claim" in plan.jobs) {
            var count = 0
            for ((id, ids) in refreshed) {
                if (ids.isEmpty()) continue
                runCatching { ops.claim(id, ids) }.onSuccess {
                    count += it.count
                    errors += it.errors
                }.onFailure { failed("领取", it) }
            }
            notes += "领取亲密度 $count 项"
        }
    }
}
