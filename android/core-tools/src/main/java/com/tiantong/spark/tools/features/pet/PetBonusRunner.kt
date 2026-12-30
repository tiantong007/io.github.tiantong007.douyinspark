package com.tiantong.spark.tools.features.pet

import com.tiantong.spark.app.config.PetBonusTrigger
import com.tiantong.spark.app.config.PetDailyPlan
import com.tiantong.spark.app.config.PetRewardProgress
import com.tiantong.spark.app.config.PetRewardStatus
import com.tiantong.spark.app.config.rewards
import org.json.JSONObject

internal object PetBonusRunner {
    fun run(
        plan: PetDailyPlan, trigger: PetBonusTrigger, ids: List<String>, ops: PetDailyActions,
        state: JSONObject, day: String, notes: MutableList<String>, errors: MutableList<String>,
        checkActive: () -> Unit,
    ) {
        val rewards = requireNotNull(plan.rewards())
        val targets = rewards.targets(ids)
        require(targets.isNotEmpty()) { "所选精灵已不在名单中" }
        var checked = 0
        var claim = 0
        var spark = 0
        var waiting = 0
        var unknown = 0
        var pending = 0
        var missing = 0
        for (id in targets) {
            val jobs = if (trigger == PetBonusTrigger.LAST) {
                PetRewardProgress.read(state, id, day).remaining(rewards.jobs)
            } else rewards.jobs
            if (jobs.isEmpty()) continue
            checkActive()
            checked++
            if ("claim" in jobs) runCatching {
                val eligible = PetTaskPolicy.claimIds(ops.dailyBehaviors(id, true), null)
                if (eligible.isNotEmpty()) {
                    checkActive()
                    val result = ops.claim(id, eligible)
                    claim += result.count
                    errors += result.errors
                }
            }.onFailure { errors += "亲密度：" + PetAutomation.describe(it) }
            checkActive()
            if ("spark" in jobs) runCatching {
                val result = ops.claimSpark(id)
                spark += result.claimed
                if (result.missingCache) missing++
                if (result.failed > 0) errors += "火星领取待确认"
            }.onFailure { errors += "火星：" + PetAutomation.describe(it) }
            val progress = PetRewardProgress.read(state, id, day)
            val statuses = jobs.map { if (it == "claim") progress.closeness else progress.spark }
            if (PetRewardStatus.WAITING in statuses) waiting++
            if (PetRewardStatus.UNKNOWN in statuses) unknown++
            if (PetRewardStatus.PENDING in statuses) pending++
        }
        notes += "检查 $checked 只"
        if ("claim" in rewards.jobs) notes += "领取亲密度 $claim 项"
        if ("spark" in rewards.jobs) notes += "领取火星 $spark 项"
        if (waiting > 0) notes += if (trigger == PetBonusTrigger.LAST) "$waiting 只尚未达成互发" else "$waiting 只等待互发"
        if (missing > 0) notes += "$missing 只缺少火星缓存，请打开对应的「赚火星」"
        if (unknown > 0) notes += "$unknown 只任务状态待确认"
        if (pending > 0) notes += "$pending 只领取待确认"
    }
}
