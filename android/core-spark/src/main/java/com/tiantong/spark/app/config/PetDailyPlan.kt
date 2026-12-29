package com.tiantong.spark.app.config

import org.json.JSONArray
import org.json.JSONObject

data class PetDailyPlan(
    val enabled: Boolean = false,
    val jobs: Set<String> = DEFAULT_JOBS,
    val all: Boolean = false,
    val ids: Set<String> = emptySet(),
) {
    init {
        require(JOBS.containsAll(jobs) && ids.none { it.isBlank() }) { "任务或精灵编号无效" }
        require(!enabled || jobs.isNotEmpty()) { "请至少选择一项任务" }
        require(!enabled || all || ids.isNotEmpty()) { "请至少指定一只精灵" }
    }

    fun jobNames(): String = labels.filterKeys { it in jobs }.values.joinToString("、")

    fun due(today: String, lastDay: String) = enabled && today != lastDay

    fun targets(roster: List<String>): List<String> =
        roster.distinct().filter { it.isNotBlank() && (all || it in ids) }

    fun once(roster: List<String>): PetDailyPlan {
        val selected = targets(roster)
        require(selected.isNotEmpty()) { "请至少选择一只精灵" }
        return PetDailyPlan(enabled = true, jobs = jobs.toSet(), ids = selected.toSet())
    }

    fun toJson(): JSONObject = JSONObject()
        .put("enabled", enabled).put("jobs", JSONArray(jobs))
        .put("all", all).put("ids", JSONArray(ids))

    companion object {
        private val DEFAULT_JOBS = setOf("feed", "play", "claim")
        val labels = mapOf("feed" to "免费喂养", "play" to "精灵互动", "claim" to "领取亲密度", "spark" to "领取火星")
        val JOBS = labels.keys

        fun parse(obj: JSONObject): PetDailyPlan {
            fun strings(key: String): Set<String> {
                val values = obj.getJSONArray(key)
                return (0 until values.length()).map { values.get(it) as String }.toSet()
            }
            require(obj.keys().asSequence().toSet() == setOf("enabled", "jobs", "all", "ids"))
            return PetDailyPlan(obj.get("enabled") as Boolean, strings("jobs"), obj.get("all") as Boolean, strings("ids"))
        }
    }
}
