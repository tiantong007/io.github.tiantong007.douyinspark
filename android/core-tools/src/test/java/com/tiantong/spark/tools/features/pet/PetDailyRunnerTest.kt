package com.tiantong.spark.tools.features.pet

import com.tiantong.spark.app.config.ConfigCodec
import com.tiantong.spark.app.config.PetDailyPlan
import com.tiantong.spark.app.config.SparkConfig
import com.tiantong.spark.app.ui.v2.state.PetProgress
import com.tiantong.spark.core.TimeFmt
import org.json.JSONArray
import org.json.JSONObject
import org.junit.Assert.*
import org.junit.Test

class PetDailyRunnerTest {
    private class Fake(private val missing: String = "") : PetDailyActions {
        val events = mutableListOf<String>()
        override fun claimSpark(id: String): SparkClaimReport {
            events += "spark $id"
            check(id != missing) { "未取得任务" }
            return if (id == "none") SparkClaimReport(missingCache = true) else SparkClaimReport(1)
        }
        override fun feedFree(targets: List<String>): String {
            events += "feed $targets"
            return "ok"
        }
        override fun interact(id: String): Boolean {
            events += "play $id"
            return true
        }
        override fun behaviors(id: String): List<JSONObject> {
            events += "refresh $id"
            check(id != missing) { "刷新失败" }
            return listOf(102, 103).map { JSONObject().put("behavior_id", it).put("is_claimable", it == 102) }
        }
        override fun claim(id: String, behaviors: List<Int>): ClaimReport {
            events += "claim $id $behaviors"
            return ClaimReport(behaviors.size, emptyList())
        }
    }

    @Test fun scopedPhasesUseFreshRosterAndOnlyClaimAfterRefresh() {
        val fake = Fake()
        val plan = PetDailyPlan(true, ids = setOf("c", "a", "removed"))
        PetDailyRunner.run(plan, listOf("a", "b", "c", "a"), fake, mutableListOf(), mutableListOf())
        assertEquals(listOf("feed [a, c]", "play a", "play c", "refresh a", "refresh c",
            "claim a [102]", "claim c [102]"), fake.events)
    }

    @Test fun oneOffUsesOnlyConfirmedPetsEvenWhenSchedulingIsOff() {
        val saved = PetDailyPlan(false, setOf("play"), all = true)
        val oneOff = saved.once(listOf("a", "removed", "a"))
        assertFalse(saved.enabled)
        assertTrue(saved.all)
        assertFalse(oneOff.all)
        val fake = Fake()
        PetDailyRunner.run(PetDailyPlan.parse(oneOff.toJson()), listOf("a", "new"), fake, mutableListOf(), mutableListOf())
        assertEquals(listOf("play a", "refresh a"), fake.events)
        assertTrue(runCatching { saved.once(emptyList()) }.isFailure)
        assertTrue(runCatching { saved.copy(jobs = emptySet()).once(listOf("a")) }.isFailure)
    }

    @Test fun sparkRequiresOptInEvenForAllAndSurvivesPlanAndOneOffRoundTrips() {
        val previous = PetDailyPlan.parse(JSONObject("""{"enabled":true,"jobs":["feed","play","claim"],"all":true,"ids":[]}"""))
        assertEquals(previous.jobs, PetDailyPlan().jobs)
        assertFalse("spark" in previous.jobs)
        val plan = previous.copy(jobs = setOf("spark"))
        val saved = ConfigCodec.decode(ConfigCodec.encode(SparkConfig(petDailyPlan = plan))).petDailyPlan
        assertEquals(plan, saved)
        val once = saved.once(listOf("a", "b", "none", "removed"))
        val fake = Fake("a")
        val notes = mutableListOf<String>()
        val errors = mutableListOf<String>()
        PetDailyRunner.run(once, listOf("a", "b", "b", "new", "none"), fake, notes, errors)
        assertEquals(listOf("spark a", "spark b", "spark none"), fake.events)
        assertTrue(notes.any { it.contains("领取火星 1 项") })
        assertTrue(notes.any { it.contains("缺少缓存") })
        assertEquals(1, errors.size)
    }

    @Test fun sparkRunsLastAndIsIndependentOfClosenessFailures() {
        val fake = Fake("a")
        PetDailyRunner.run(PetDailyPlan(true, PetDailyPlan.JOBS, true), listOf("a", "b"), fake, mutableListOf(), mutableListOf())
        assertEquals(listOf("claim b [102]", "spark a", "spark b"), fake.events.takeLast(3))
    }

    @Test fun switchesAreIndependent() {
        val expected = mapOf("feed" to listOf("feed [a]", "refresh a"), "play" to listOf("play a", "refresh a"),
            "claim" to listOf("refresh a", "claim a [102]"))
        for ((job, events) in expected) {
            val fake = Fake()
            PetDailyRunner.run(PetDailyPlan(true, setOf(job), true), listOf("a"), fake, mutableListOf(), mutableListOf())
            assertEquals(events, fake.events)
        }
    }

    @Test fun missingSelectionNeverFallsBackToAll() {
        val fake = Fake()
        val errors = mutableListOf<String>()
        PetDailyRunner.run(PetDailyPlan(true, ids = setOf("old")), listOf("a"), fake, mutableListOf(), errors)
        assertTrue(fake.events.isEmpty())
        assertEquals(1, errors.size)
    }

    @Test fun failedRefreshOnlySkipsItsOwnClaims() {
        val fake = Fake("a")
        val errors = mutableListOf<String>()
        PetDailyRunner.run(PetDailyPlan(true, setOf("claim"), true), listOf("a", "b"), fake, mutableListOf(), errors)
        assertEquals(listOf("refresh a", "refresh b", "claim b [102]"), fake.events)
        assertEquals(1, errors.size)
    }

    @Test fun batchUsesOnlySelectedAvailableUnfedPets() {
        val state = JSONObject().put("feedDay", "today").put("feedResults", JSONObject().put("a", true))
        val targets = listOf("a", "b", "c")
        val available = listOf("a", "b", "d")
        assertEquals(listOf("b"), PetFeedPolicy.eligibleTargets(state, "today", targets, available))
        assertEquals(listOf("a", "b"), PetFeedPolicy.eligibleTargets(state, "tomorrow", targets, available))
    }

    @Test fun planRoundTripAndOncePerDay() {
        val plan = PetDailyPlan(true, setOf("play", "claim"), ids = setOf("a", "b"))
        val config = SparkConfig(petDailyPlan = plan, petDailyDate = "today", petDailyResult = "ok")
        val decoded = ConfigCodec.decode(ConfigCodec.encode(config))
        assertEquals(plan, decoded.petDailyPlan)
        assertFalse(plan.due("today", decoded.petDailyDate))
        assertTrue(plan.due("tomorrow", decoded.petDailyDate))
        assertEquals("ok", decoded.petDailyResult)
        assertFalse(PetDailyPlan().due("today", ""))
        assertTrue(runCatching { PetDailyPlan(true) }.isFailure)
        assertTrue(runCatching { PetDailyPlan(true, emptySet(), true) }.isFailure)
        assertTrue(runCatching { PetDailyPlan(true, setOf("sync"), true) }.isFailure)
    }

    @Test fun legacyAndMalformedPlansStayOffWithoutLosingOtherSettings() {
        val raw = JSONObject().put("petAutoFeed", true).put("petAutoTask", true).put("petAutoClaimCloseness", true)
            .put("petLastAutoFeedDay", "today").put("petLastAutoTaskAt", 123).put("petFeedRequested", true)
            .put("alarmHour", 9).put("petStateJson", "{}")
        for (input in listOf(raw.toString(), raw.put("petDailyPlan", JSONObject().put("enabled", true)).toString())) {
            val config = ConfigCodec.decode(input)
            assertFalse(config.petDailyPlan.enabled)
            assertEquals("", config.petDailyDate)
            assertEquals(9, config.alarmHour)
            assertEquals("{}", config.petStateJson)
            assertFalse(ConfigCodec.encode(config).contains("petAuto"))
        }
    }

    @Test fun progressRequiresTodaysPerPetEvidence() {
        val state = JSONObject().put("pets", JSONArray().put(JSONObject().put("conversationShortId", "a")))
        val day = TimeFmt.fmt("yyyy-MM-dd")
        val row = JSONObject().put("behavior_id", 102).put("is_claimable", true)
        val data = JSONObject().put("closeness", JSONObject().put("total", 7).put("behavior_closeness", JSONArray().put(row)))
        PetStatePolicy.mergeHome(state, data, "a")
        assertEquals(PetProgress(null, true, 1), PetProgress.read(state, "a", day))
        assertEquals(PetProgress(null, null, null), PetProgress.read(state, "b", day))
        assertEquals(PetProgress(null, null, null), PetProgress.read(state, "a", "other"))
        row.put("is_claimable", false).put("reward_ts", 1)
        assertEquals(PetProgress(null, true, 0), PetProgress.read(state, "a", day))
    }
}
