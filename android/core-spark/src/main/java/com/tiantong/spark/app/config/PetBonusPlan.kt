package com.tiantong.spark.app.config

import org.json.JSONObject
import java.time.LocalDate
import java.time.LocalTime

data class PetBonusPlan(
    val enabled: Boolean = false,
    val smart: Boolean = true,
    val nightly: Boolean = true,
    val again: Boolean = true,
    val first: Int = 23 * 60 + 52,
    val last: Int = 23 * 60 + 57,
) {
    val valid get() = first in 0..1439 && last in 0..1439 &&
        (!enabled || (smart || nightly) && (!nightly || !again || last > first))

    fun active(plan: PetDailyPlan) = enabled && valid && plan.enabled && plan.jobs.any { it in REWARDS }
    fun scheduled(plan: PetDailyPlan) = nightly && active(plan)
    fun slot(final: Boolean) = if (final) last else first

    fun toJson() = JSONObject().put("enabled", enabled).put("smart", smart)
        .put("nightly", nightly).put("again", again).put("first", first).put("last", last)

    companion object {
        val REWARDS = setOf("claim", "spark")
        fun clock(minute: Int) = LocalTime.of(minute / 60, minute % 60).toString()
        fun parse(data: JSONObject) = PetBonusPlan(
            data.getBoolean("enabled"), data.getBoolean("smart"), data.getBoolean("nightly"),
            data.getBoolean("again"), data.getInt("first"), data.getInt("last"),
        ).also { require(it.valid) }
    }
}

fun PetDailyPlan.rewards(only: Set<String>? = null): PetDailyPlan? {
    val selected = jobs.intersect(PetBonusPlan.REWARDS)
    val scope = if (only == null) ids else if (all) only else ids.intersect(only)
    if (selected.isEmpty() || (only != null || !all) && scope.isEmpty()) return null
    return copy(jobs = selected, all = all && only == null, ids = scope)
}

enum class PetBonusTrigger(val title: String) {
    MANUAL("立即补领"), EVENT("任务更新补领"), FOREGROUND("前台补领"), NIGHT("定时补领"), LAST("最后补查");
    val timed get() = this == NIGHT || this == LAST
    fun allowed(cfg: SparkConfig): Boolean {
        val setting = cfg.petBonus
        return when (this) {
            MANUAL -> true
            EVENT, FOREGROUND -> setting.active(cfg.petDailyPlan) && setting.smart
            NIGHT, LAST -> setting.scheduled(cfg.petDailyPlan) && (this != LAST || setting.again)
        }
    }
}

object PetReceipts {
    fun today() = LocalDate.now().toString()
    const val PENDING = "pending"
    const val DONE = "done"
    fun book(state: JSONObject, day: String) =
        state.optJSONObject("rewardLedger")?.takeIf { it.optString("day") == day } ?: JSONObject().put("day", day)

    fun status(state: JSONObject, day: String, id: String, key: String): String =
        book(state, day).optJSONObject("pets")?.optJSONObject(id)?.optString(key).orEmpty()

    fun mark(state: JSONObject, day: String, id: String, key: String, result: String) {
        require(id.isNotBlank() && key.isNotBlank() && result in setOf(PENDING, DONE))
        val previous = status(state, day, id, key)
        require(previous.isBlank() || previous == PENDING && result == DONE)
        val ledger = book(state, day)
        val pets = ledger.optJSONObject("pets") ?: JSONObject()
        val row = pets.optJSONObject(id) ?: JSONObject()
        ledger.put("pets", pets.put(id, row.put(key, result)))
        state.put("rewardLedger", ledger)
    }
}
