package com.tiantong.spark.host.bridge

import org.json.JSONArray
import org.junit.Assert.*
import org.junit.Test

class AutoRoundTest {
    @Test fun onlyOneAutomaticRoundCanOwnTheProbe() {
        val gate = AutoRoundGate()
        assertTrue(gate.claim())
        assertFalse(gate.claim())
        gate.release()
        assertTrue(gate.claim())
        gate.release()
    }

    @Test fun sampleMustBeFreshStableAndFromTheSameAccountAndDay() {
        val sample = Fetched(JSONArray(), "", owner = "one", stable = true, sampledAt = 100L, sampledDay = "today")
        assertTrue(sample.reusable("one", "today", 100L))
        assertFalse(sample.reusable("two", "today", 100L))
        assertFalse(sample.reusable("one", "tomorrow", 100L))
        assertFalse(sample.reusable("one", "today", 99L))
        assertFalse(sample.reusable("one", "today", 101L + CONV_STABLE_SAMPLE_MS))
        assertFalse(sample.copy(stable = false).reusable("one", "today", 100L))
    }

    @Test fun rejectedBatchSurvivesRestartAndIsRecoveredOnlyForItsOwner() {
        val disk = mutableMapOf<String, String>()
        val writes = mutableListOf<Triple<String, String, List<String>>>()
        var available = false
        fun journal() = SentJournal(
            read = { disk[it] },
            store = { key, raw ->
                if (raw == null) disk.remove(key) else disk[key] = raw
                true
            },
            mark = { owner, day, ids ->
                if (available) writes.add(Triple(owner, day, ids))
                available
            },
        )
        val pending = mutableListOf("a", "b")
        assertFalse(journal().flush("one", "2026-11-01", pending))
        assertEquals(listOf("a", "b"), pending)
        val restarted = journal()
        assertFalse(restarted.recover("one"))
        available = true
        assertTrue(restarted.recover("two"))
        assertTrue(writes.isEmpty())
        assertTrue(restarted.recover("one"))
        assertTrue(restarted.recover("one"))
        assertEquals(listOf(Triple("one", "2026-11-01", listOf("a", "b"))), writes)
        assertTrue(disk.isEmpty())
        assertTrue(restarted.flush("one", "2026-11-02", pending))
        assertTrue(pending.isEmpty())
    }
}
