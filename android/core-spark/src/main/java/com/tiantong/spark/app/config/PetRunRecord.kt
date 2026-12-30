package com.tiantong.spark.app.config

import org.json.JSONArray
import org.json.JSONObject
import java.util.UUID

data class PetRunRecord(
    val id: String,
    val at: Long,
    val source: Source,
    val title: String,
    val scope: String,
    val outcome: Outcome,
    val detail: String,
) {
    enum class Source(val label: String) { MANUAL("手动"), AUTO("自动"), TOOL("工具") }
    enum class Outcome(val label: String) {
        WAITING("待确认"), SUCCESS("成功"), SKIPPED("跳过"), PARTIAL("部分成功"), FAILED("失败"),
    }

    fun finish(message: String, failed: Boolean, completed: Boolean) = copy(
        detail = clean(message),
        outcome = when {
            failed && completed -> Outcome.PARTIAL
            failed -> Outcome.FAILED
            completed -> Outcome.SUCCESS
            else -> Outcome.SKIPPED
        },
    )

    fun toJson(): JSONObject = JSONObject()
        .put("id", id).put("at", at).put("source", source.name).put("title", title)
        .put("scope", scope).put("outcome", outcome.name).put("detail", detail)

    fun merge(previous: List<PetRunRecord>): List<PetRunRecord> {
        if (previous.any { it.id == id && it.outcome != Outcome.WAITING }) return previous
        return (listOf(this) + previous.filterNot { it.id == id }).sortedByDescending { it.at }.take(LIMIT)
    }

    companion object {
        const val LIMIT = 100

        private val sensitive = Regex("""(?i)token|log_id|conversation_|https?://|[{}]|\d{9,}""")
        fun clean(message: String): String = message.split('；').joinToString("；") {
            if (sensitive.containsMatchIn(it)) "详情已省略，请刷新核对" else it.trim()
        }.take(480)

        fun start(request: JSONObject, source: Source, plan: PetDailyPlan? = null): PetRunRecord {
            val action = request.optString("action")
            val jobs = plan ?: request.optJSONObject("plan")?.let { runCatching { PetDailyPlan.parse(it) }.getOrNull() }
            val title = when (action) {
                "auto" -> "每日任务"
                "bonus" -> PetBonusTrigger.valueOf(request.getString("trigger")).title
                "runOnce" -> "临时执行"
                "refresh" -> "刷新精灵"
                "detail" -> when (request.optString("part")) {
                    "spark" -> "刷新火星"
                    "task" -> "刷新任务"
                    else -> "切换精灵并同步"
                }
                "feed" -> if (request.optInt("price") > 0) "付费喂养" else "免费喂养"
                "free" -> "批量免费喂养"
                "batchFeed" -> if (request.optInt("price") > 0) "批量付费喂养" else "批量免费喂养"
                "claimAll" -> "全部领取亲密度"
                "claim" -> if (request.has("behaviors")) "领取单项亲密度" else "领取亲密度"
                "selected" -> "完成所选任务"
                "interact" -> "互动并领取亲密度"
                "claimSpark" -> "领取火星"
                "sync" -> "同步火星任务"
                else -> "精灵操作"
            }
            val scope = when {
                jobs != null -> (if (jobs.all) "全部精灵" else "指定 ${jobs.ids.size} 只") + " · " + jobs.jobNames()
                request.has("owners") -> "已确认 ${request.optJSONArray("owners")?.length() ?: 0} 只"
                action == "refresh" || action == "free" -> "全部精灵"
                action == "selected" -> "当前精灵 · ${request.optJSONArray("behaviors")?.length() ?: 0} 项"
                action == "claimSpark" -> "当前精灵 · ${request.optJSONArray("taskIds")?.length() ?: 0} 项"
                else -> "当前精灵"
            }
            return PetRunRecord(
                request.optString("runId").ifBlank { UUID.randomUUID().toString() },
                request.optLong("runAt", System.currentTimeMillis()), source, title, scope,
                Outcome.WAITING, "已开始执行，结果待确认",
            )
        }

        fun parse(obj: JSONObject) = PetRunRecord(
            UUID.fromString(obj.getString("id")).toString(), obj.getLong("at").also { require(it > 0) },
            Source.valueOf(obj.getString("source")), clean(obj.getString("title")).take(32),
            clean(obj.getString("scope")).take(100), Outcome.valueOf(obj.getString("outcome")),
            clean(obj.getString("detail")),
        )

        fun read(items: JSONArray?): List<PetRunRecord> {
            if (items == null) return emptyList()
            return (0 until items.length()).mapNotNull { i ->
                runCatching { parse(items.getJSONObject(i)) }.getOrNull()
            }.distinctBy { it.id }.sortedByDescending { it.at }.take(LIMIT)
        }
    }
}
