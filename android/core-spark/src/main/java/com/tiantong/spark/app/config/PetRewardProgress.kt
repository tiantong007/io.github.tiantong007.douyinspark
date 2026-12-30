package com.tiantong.spark.app.config

import org.json.JSONArray
import org.json.JSONObject
import java.time.Instant
import java.time.ZoneId

enum class PetRewardStatus(val label: String) {
    UNKNOWN("待确认"), WAITING("等待互发"), READY("可领取"), DONE("已领取"), PENDING("领取待确认"),
}

data class PetRewardProgress(val closeness: PetRewardStatus, val spark: PetRewardStatus) {
    fun remaining(jobs: Set<String>) = jobs.intersect(PetBonusPlan.REWARDS).filterTo(linkedSetOf()) {
        (if (it == "claim") closeness else spark) != PetRewardStatus.DONE
    }

    companion object {
        fun isToday(at: Long, day: String) = at > 0 &&
            Instant.ofEpochMilli(at).atZone(ZoneId.systemDefault()).toLocalDate().toString() == day

        private fun JSONArray?.rows() = if (this == null) emptyList() else
            (0 until length()).mapNotNull { optJSONObject(it) }

        fun read(state: JSONObject, id: String, day: String = PetReceipts.today()): PetRewardProgress {
            val ledger = PetReceipts.book(state, day).optJSONObject("pets")?.optJSONObject(id)
            fun pending(prefix: String) = ledger?.keys()?.asSequence()?.any {
                it.startsWith(prefix) && ledger.optString(it) == PetReceipts.PENDING
            } == true
            val detail = state.optJSONObject("closenessByPet")?.optJSONObject(id)
            val rows = detail?.takeIf { isToday(it.optLong("behaviorsAt"), day) }?.optJSONArray("behaviors").rows()
            val light = rows.singleOrNull { it.optString("behavior_name") == "点亮火花" }
            val close = when {
                pending("c:") -> PetRewardStatus.PENDING
                rows.any { it.optBoolean("is_claimable") && ledger?.optString("c:" + it.optInt("behavior_id")) != PetReceipts.DONE } -> PetRewardStatus.READY
                light == null -> PetRewardStatus.UNKNOWN
                ledger?.optString("c:" + light.optInt("behavior_id")) == PetReceipts.DONE ||
                    light.optLong("reward_ts") > 0 -> PetRewardStatus.DONE
                light.opt("is_claimable") == false -> PetRewardStatus.WAITING
                else -> PetRewardStatus.UNKNOWN
            }
            val tasks = state.optJSONObject("tasksByPet")?.optJSONObject(id)
            val items = tasks?.takeIf { isToday(it.optLong("updatedAt"), day) }?.optJSONArray("items").rows()
            val mutual = items.singleOrNull { it.optString("label") == "每日互发消息" }
            val spark = when {
                pending("s:") -> PetRewardStatus.PENDING
                items.any { it.optInt("task_status") == 2 && ledger?.optString("s:" + it.optString("task_id")) != PetReceipts.DONE } -> PetRewardStatus.READY
                mutual == null -> PetRewardStatus.UNKNOWN
                ledger?.optString("s:" + mutual.optString("task_id")) == PetReceipts.DONE -> PetRewardStatus.DONE
                mutual.optInt("task_status") == 1 -> PetRewardStatus.WAITING
                mutual.optInt("task_status") == 3 && tasks?.optString("eventDay") == day -> PetRewardStatus.DONE
                else -> PetRewardStatus.UNKNOWN
            }
            return PetRewardProgress(close, spark)
        }

        fun outstanding(cfg: SparkConfig, state: JSONObject, day: String): Set<String> {
            val ids = state.optJSONArray("pets").rows().map { it.optString("conversationShortId") }
            return cfg.petDailyPlan.targets(ids).filterTo(linkedSetOf()) {
                read(state, it, day).remaining(cfg.petDailyPlan.jobs).isNotEmpty()
            }
        }
    }
}
