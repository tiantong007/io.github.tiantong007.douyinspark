package com.tiantong.spark.app.alarm

import com.tiantong.spark.app.config.*
import org.json.JSONObject
import org.junit.Assert.*
import org.junit.Test
import java.time.LocalDate
import java.time.ZoneId

class PetAlarmTest {
    private val day = LocalDate.of(2026, 12, 31)
    private fun at(minutes: Long) = day.atStartOfDay(ZoneId.systemDefault()).plusMinutes(minutes).toInstant().toEpochMilli()
    private val cfg = SparkConfig(enabled = false, alarmHour = -1,
        petDailyPlan = PetDailyPlan(true, setOf("spark"), true), petBonus = PetBonusPlan(enabled = true))

    @Test fun independentOfSendingAndStopsAtMidnight() {
        val midnight = at(1440)
        assertTrue(PetAlarm.allowed(cfg, WakeKind.PET, midnight, at(1432)))
        assertFalse(PetAlarm.allowed(cfg, WakeKind.PET_LAST, midnight, at(1436)))
        assertTrue(PetAlarm.allowed(cfg, WakeKind.PET_LAST, midnight, at(1437)))
        assertFalse(PetAlarm.allowed(cfg, WakeKind.PET, midnight, midnight))
        assertFalse(PetAlarm.allowed(cfg.copy(petBonus = PetBonusPlan()), WakeKind.PET, midnight, at(1432)))
        assertFalse(PetAlarm.allowed(cfg.copy(petDailyPlan = PetDailyPlan(true, setOf("play"), true)), WakeKind.PET, midnight, at(1432)))
        assertEquals(5, WakeKind.values().map { WakePolicy.jobId(it) }.distinct().size)
        for (kind in listOf(WakeKind.PET, WakeKind.PET_LAST)) {
            assertFalse(WakePolicy.allowSending(kind, true, 12, true, true))
        }
    }

    @Test fun oldConfigIsOptInAndTimesValidated() {
        val old = JSONObject(ConfigCodec.encode(cfg)).apply { remove("petBonus") }
        assertFalse(ConfigCodec.decode(old.toString()).petBonus.enabled)
        assertEquals(cfg.petBonus, ConfigCodec.decode(ConfigCodec.encode(cfg)).petBonus)
        assertFalse(cfg.petBonus.copy(last = 1432).valid)
        assertFalse(cfg.petBonus.copy(smart = false, nightly = false).valid)
        assertEquals("23:52", PetBonusPlan.clock(cfg.petBonus.first))
        assertEquals("23:57", PetBonusPlan.clock(cfg.petBonus.last))
    }

    @Test fun receiptsRequireReconciliationAndExpireByDayAndAccount() {
        val state = JSONObject()
        val today = day.toString()
        PetReceipts.mark(state, today, "a", "s:1", PetReceipts.PENDING)
        assertTrue(runCatching { PetReceipts.mark(state, today, "a", "s:1", PetReceipts.PENDING) }.isFailure)
        assertEquals("", PetReceipts.status(state, today, "b", "s:1"))
        PetReceipts.mark(state, today, "a", "s:1", PetReceipts.DONE)
        assertEquals("", PetReceipts.status(state, day.plusDays(1).toString(), "a", "s:1"))
        assertEquals("", cfg.copy(petStateJson = state.toString()).withRoster(SparkConfig(), "b").petStateJson)
    }

    @Test fun onlyOutstandingPetsRequireFinalWake() {
        val today = day.toString()
        val state = JSONObject("""{"pets":[{"conversationShortId":"a"}],"tasksByPet":{"a":{"items":[{"label":"每日互发消息","task_status":3,"task_id":1}]}}}""")
        state.put("nightChecked", today)
        val tasks = state.getJSONObject("tasksByPet").getJSONObject("a").put("updatedAt", at(1420))
        fun needs() = PetAlarm.needsCheck(cfg.copy(petStateJson = state.toString()), WakeKind.PET_LAST, today)
        assertTrue(needs()) // Cache read time alone does not confirm its day.
        tasks.put("eventDay", today)
        assertFalse(needs())
        tasks.getJSONArray("items").getJSONObject(0).put("task_status", 1)
        assertTrue(needs())
        assertEquals(PetRewardStatus.WAITING, PetRewardProgress.read(state, "a", today).spark)
        assertEquals(PetRewardStatus.UNKNOWN, PetRewardProgress.read(state, "a", day.plusDays(1).toString()).spark)
    }
}
