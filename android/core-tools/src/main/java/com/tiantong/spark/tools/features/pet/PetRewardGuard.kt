package com.tiantong.spark.tools.features.pet

import android.content.Context
import com.tiantong.spark.app.config.ConfigClient
import com.tiantong.spark.app.config.PetReceipts
import com.tiantong.spark.app.config.SparkConfig
import com.tiantong.spark.host.account.AccountBridge
import org.json.JSONObject

internal class PetRewardGuard(
    private val context: Context,
    private val cfg: SparkConfig,
    private val state: JSONObject,
    private val day: String,
    private val automaticBonus: Boolean,
    private val alive: () -> Boolean,
) {
    fun checkActive() {
        check(PetReceipts.today() == day && alive()) { "本次补领已结束" }
        check(cfg.roster.owner.isNotBlank() && AccountBridge.getCurrentUserId() == cfg.roster.owner) { "账号已切换，请刷新" }
        if (automaticBonus) {
            val latest = ConfigClient.read(context)
            check(latest != null && latest.roster.owner == cfg.roster.owner &&
                latest.petDailyPlan == cfg.petDailyPlan && latest.petBonus == cfg.petBonus) { "补领设置已变化" }
        }
    }

    fun status(id: String, key: String) = PetReceipts.status(state, day, id, key)

    fun mark(id: String, key: String, result: String) {
        checkActive()
        val patch = JSONObject().put("rewardDay", day).put("expectedOwner", cfg.roster.owner)
            .put("receipt", JSONObject().put("id", id).put("key", key).put("status", result))
        if (automaticBonus && result == PetReceipts.PENDING) {
            patch.put("expectedPlan", cfg.petDailyPlan.toJson()).put("expectedBonus", cfg.petBonus.toJson())
        }
        check(ConfigClient.petUpdate(context, patch)) { "领取记录或计划已变化，请刷新核对" }
        PetReceipts.mark(state, day, id, key, result)
    }

    fun reconcileHome(id: String, rows: List<JSONObject>) {
        for (row in rows) {
            val key = "c:" + row.optInt("behavior_id")
            if (status(id, key) == PetReceipts.PENDING && row.optLong("reward_ts") > 0L && row.opt("is_claimable") == false) {
                mark(id, key, PetReceipts.DONE)
            }
        }
    }
}
