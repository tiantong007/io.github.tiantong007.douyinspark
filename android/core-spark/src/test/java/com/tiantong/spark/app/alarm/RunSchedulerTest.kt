package com.tiantong.spark.app.alarm

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class RunSchedulerTest {
    @Test
    fun `disabled clears pending`() {
        val plan = RunScheduler.planRetry(false, 3, "2026-12-02", "2026-12-02", 0, 22, 0, 15, 1_000L)
        assertTrue(plan.clearPending)
        assertEquals(-1L, plan.at)
    }

    @Test
    fun `round advances until max`() {
        val now = System.currentTimeMillis()
        val plan = RunScheduler.planRetry(true, 3, "2026-12-02", "2026-12-02", 0, 22, 0, 15, now)
        assertEquals(1, plan.nextRound)
        assertTrue(plan.at > now)
        val done = RunScheduler.planRetry(true, 3, "2026-12-02", "2026-12-02", 3, 22, 0, 15, now)
        assertTrue(done.clearPending)
    }

    @Test
    fun `new day resets round`() {
        val now = System.currentTimeMillis()
        val plan = RunScheduler.planRetry(true, 3, "2026-12-01", "2026-12-02", 3, 22, 0, 15, now)
        assertEquals(1, plan.nextRound)
    }
}
