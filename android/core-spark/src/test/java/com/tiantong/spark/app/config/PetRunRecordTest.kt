package com.tiantong.spark.app.config

import org.json.JSONArray
import org.json.JSONObject
import org.junit.Assert.*
import org.junit.Test

class PetRunRecordTest {
    private fun start(action: String = "refresh") =
        PetRunRecord.start(JSONObject().put("action", action), PetRunRecord.Source.MANUAL)

    @Test fun lateReplyReplacesPendingAndTimeoutCannotReplaceAReceipt() {
        val start = start()
        val other = start("feed").copy(at = start.at + 1)
        val done = start.finish("已刷新", false, true)
        val result = done.merge(other.merge(start.merge(emptyList())))
        assertEquals(listOf(other, done), result)
        assertEquals(result, start.merge(result))
        assertEquals(result, done.merge(result))
        assertEquals(PetRunRecord.Outcome.PARTIAL, start.finish("部分", true, true).outcome)
        assertEquals(PetRunRecord.Outcome.FAILED, start.finish("失败", true, false).outcome)
        assertEquals(PetRunRecord.Outcome.SKIPPED, start.finish("暂无", false, false).outcome)
    }

    @Test fun dailyAndManualRecordsSurviveAccountSwitchAndDoNotChangeDayGuard() {
        val plan = PetDailyPlan(true, setOf("spark"), ids = setOf("hidden"))
        val auto = PetRunRecord.start(JSONObject().put("action", "auto"), PetRunRecord.Source.AUTO, plan)
        val once = PetRunRecord.start(JSONObject().put("action", "runOnce").put("plan", plan.toJson()),
            PetRunRecord.Source.MANUAL).copy(at = auto.at + 1)
        assertEquals("指定 1 只 · 领取火星", auto.scope)
        val a = SparkConfig(petDailyPlan = plan, petDailyDate = "today", petDailyResult = "ok", petRuns = listOf(once, auto))
        val archived = ConfigCodec.decode(ConfigCodec.encode(SparkConfig().withRoster(a, "old")))
        val switched = a.withRoster(SparkConfig(), "other")
        assertTrue(switched.petRuns.isEmpty())
        val restored = switched.withRoster(archived, "old")
        assertEquals(listOf(once, auto), restored.petRuns)
        assertEquals("ok", restored.petDailyResult)
        assertFalse(plan.due("today", restored.petDailyDate))
    }

    @Test fun oldConfigsAndBadRecordsDoNotDropValidRecords() {
        val r = start("claim")
        val root = JSONObject().put("petLastResult", "legacy").put("petDailyResult", "daily")
        assertTrue(ConfigCodec.decode(root.toString()).petRuns.isEmpty())
        val decoded = ConfigCodec.decode(root.put("petRuns", JSONArray().put(JSONObject()).put(r.toJson())
            .put(1).put(r.toJson())).toString())
        assertEquals(listOf(r), decoded.petRuns)
        assertEquals("legacy", decoded.petLastResult)
        assertEquals("daily", decoded.petDailyResult)
    }

    @Test fun boundedNewestFirstAcrossDaysWithoutOwnerOrPayload() {
        val request = JSONObject().put("action", "claimSpark").put("owner", "hidden")
            .put("taskIds", JSONArray(listOf("secretTask"))).put("token", "secret")
        val receipt = PetRunRecord.start(request, PetRunRecord.Source.MANUAL)
            .finish("已领取 1 项；token=secret；log_id secret；9876543210", false, true)
        assertEquals("当前精灵 · 1 项", receipt.scope)
        for (s in listOf("secret", "hidden", "9876543210", "log_id")) assertFalse(receipt.toJson().toString().contains(s))
        var history = emptyList<PetRunRecord>()
        for (i in 103 downTo 1) history = start().copy(at = i * 86400000L).merge(history)
        assertEquals(100, history.size)
        assertEquals(103 * 86400000L, history.first().at)
        assertEquals(4 * 86400000L, history.last().at)
    }

    @Test fun actionsHaveSpecificTitlesAndUseNoRequestText() {
        for (action in listOf("feed", "free", "batchFeed", "claim", "claimAll", "selected", "interact",
            "refresh", "detail", "sync", "runOnce", "claimSpark", "auto")) assertNotEquals("精灵操作", start(action).title)
        for (part in listOf("task", "spark")) {
            val req = JSONObject().put("action", "detail").put("part", part)
            assertTrue(PetRunRecord.start(req, PetRunRecord.Source.MANUAL).title.startsWith("刷新"))
        }
    }
}
