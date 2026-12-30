package com.tiantong.spark.app.alarm

import org.junit.Assert.*
import org.junit.Test

class WakePolicyTest {
    @Test fun diagnosticHasIndependentJobAndNeverSends() {
        for (kind in WakeKind.values()) {
            if (kind != WakeKind.TEST) assertNotEquals(WakePolicy.jobId(kind), WakePolicy.jobId(WakeKind.TEST))
            assertEquals(kind in setOf(WakeKind.DAILY, WakeKind.CATCH_UP, WakeKind.RETRY),
                WakePolicy.allowSending(kind, true, 0, true, true))
            assertFalse(WakePolicy.allowSending(kind, false, 0, true, true))
            assertFalse(WakePolicy.allowSending(kind, true, 0, false, true))
        }
        assertFalse(WakePolicy.allowSending(WakeKind.RETRY, true, 0, true, false))
        assertEquals(WakePolicy.jobId(WakeKind.DAILY), WakePolicy.jobId(WakeKind.CATCH_UP))
    }

    @Test fun onlyOneColdRecoveryBeforeSendingThenDefer() {
        for (kind in listOf(WakeKind.DAILY, WakeKind.CATCH_UP, WakeKind.RETRY)) {
            val allowed = WakePolicy.canRestart("auto", kind, true, false, false)
            assertEquals(WakeAction.RESTART, WakePolicy.decide(WakePhase.WAITING, 20_000L, allowed))
            val used = WakePolicy.canRestart("auto", kind, true, false, true)
            assertEquals(WakeAction.DEFER, WakePolicy.decide(WakePhase.WAITING, 20_000L, used))
            assertEquals(WakeAction.DEFER, WakePolicy.decide(WakePhase.IM_TIMEOUT, 0L, used))
        }
    }

    @Test fun unlockedOrTakenOverNeverRestarts() {
        for (mode in listOf("auto", "root", "enhanced", "preload")) {
            assertFalse(WakePolicy.canRestart(mode, WakeKind.DAILY, false, false, false))
            assertFalse(WakePolicy.canRestart(mode, WakeKind.RETRY, true, true, false))
            assertFalse(WakePolicy.canRestart(mode, WakeKind.TEST, true, false, false))
            assertFalse(WakePolicy.canRestart(mode, WakeKind.DAILY, true, false, true))
        }
        assertTrue(WakePolicy.canRestart("auto", WakeKind.DAILY, true, false, false))
        assertFalse(WakePolicy.canRestart("preload", WakeKind.DAILY, true, false, false))
    }

    @Test fun noTimeoutRestartsSendingOrReadyHosts() {
        for (phase in listOf(WakePhase.SENDING, WakePhase.READY)) {
            assertEquals(WakeAction.WAIT, WakePolicy.decide(phase, 900_000L, true))
        }
        assertEquals(WakeAction.FINISH, WakePolicy.decide(WakePhase.PARTIAL, 900_000L, true))
        assertEquals(WakeAction.FINISH, WakePolicy.decide(WakePhase.FAILED, 900_000L, true))
    }

    @Test fun frozenHostAndSlowImGetDifferentTimeouts() {
        assertEquals(WakeAction.WAIT, WakePolicy.decide(WakePhase.WAITING, 19999, true))
        assertEquals(WakeAction.RESTART, WakePolicy.decide(WakePhase.WAITING, 20000, true))
        assertEquals(WakeAction.WAIT, WakePolicy.decide(WakePhase.PROBING, 20000, true))
        assertEquals(WakeAction.DEFER, WakePolicy.decide(WakePhase.PROBING, 75000, false))
        assertEquals(WakeAction.RESTART, WakePolicy.decide(WakePhase.IM_TIMEOUT, 0, true))
    }

    @Test fun userSessionIsNeverClosed() {
        assertFalse(WakePolicy.mayClose(false, false, true, "kill", true))
        assertFalse(WakePolicy.mayClose(true, true, true, "restore", true))
        assertFalse(WakePolicy.mayClose(true, false, true, "restore", false))
        assertFalse(WakePolicy.mayClose(true, false, true, "keep", true))
        assertTrue(WakePolicy.mayClose(true, false, true, "restore", true))
    }

    @Test fun disabledAndLateAlarmsCannotSend() {
        assertFalse(WakePolicy.active(false, 12))
        assertFalse(WakePolicy.active(true, -1))
        assertTrue(WakePolicy.active(true, 0))
        assertTrue(WakePolicy.canCatchUp(90, 100, 10, 0, 0))
        assertFalse(WakePolicy.canCatchUp(90, 101, 10, 0, 0))
        assertFalse(WakePolicy.canCatchUp(90, 100, 10, 90, 0))
        assertFalse(WakePolicy.canCatchUp(90, 100, 10, 0, 90))
    }

    @Test fun legacyAndCurrentLogEntriesRemainReadable() {
        val cfg = com.tiantong.spark.app.config.SparkConfig(wakeLog =
            "10|MONKEY|手动测试\n20|LAUNCHER|定时闹钟|锁屏恢复|已发 1|完成|DONE\n30|ONLINE|补发闹钟|复用|已发 0|完成|DONE")
        val entries = WakeLog.entries(cfg)
        assertEquals(3, entries.size)
        assertEquals("完成", entries.last().outcome)
        assertEquals(DailyAlarm.LaunchMethod.ONLINE, entries.last().method)
        assertEquals("DONE", entries[1].note)
    }

    @Test fun phaseReportsCannotReopenOrSkipTheSendGate() {
        assertFalse(WakePolicy.transition(WakePhase.WAITING, WakePhase.SENDING))
        assertFalse(WakePolicy.transition(WakePhase.PROBING, WakePhase.SENDING))
        assertTrue(WakePolicy.transition(WakePhase.READY, WakePhase.SENDING))
        assertFalse(WakePolicy.transition(WakePhase.SENDING, WakePhase.SENDING))
        assertTrue(WakePolicy.transition(WakePhase.SENDING, WakePhase.DONE))
        for (phase in WakePhase.values()) assertFalse(WakePolicy.transition(WakePhase.DONE, phase))
    }
}
