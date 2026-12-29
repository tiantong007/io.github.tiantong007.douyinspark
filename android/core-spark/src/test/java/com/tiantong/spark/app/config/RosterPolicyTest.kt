package com.tiantong.spark.app.config

import com.tiantong.spark.app.config.model.ConversationSnapshot
import com.tiantong.spark.app.config.model.ConversationTemplate
import com.tiantong.spark.app.ui.v2.state.SparkGroup
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class RosterPolicyTest {
    private val start = 1_700_000_000_000L
    private val gap = SparkConfig.MISS_INTERVAL_MS
    private fun row(n: Int) = ConversationSnapshot(
        "id$n", "name$n", "", "", "", 10, 2, "待续", 0, 0,
        hasSpark = true, needsRenewal = true, isGroup = false, updatedAt = start,
    )
    private fun rows(n: Int) = (1..n).map(::row)
    private fun saved(n: Int) = SparkConfig().mergeSnapshots(rows(n), start)

    @Test
    fun coldStartAndRepeatedSmallSamplesRetainTheSameList() {
        var config = saved(120)
        repeat(8) {
            config = config.mergeSnapshots(rows(80), start + 1000L * it)
            assertFalse(config.roster.complete)
            assertEquals(120, config.snapshots.count { s -> !s.isHidden })
            assertEquals(40, config.snapshots.count { s -> s.missing })
            assertTrue(config.snapshots.all { s -> s.missCount == 0 })
        }
        config = config.mergeSnapshots(rows(120), start + 15000L)
        assertTrue(config.roster.complete)
        assertTrue(config.snapshots.all { it.confirmed })
    }

    @Test
    fun partialRowsAndTimeoutNeverCountAsAbsenceOrPrune() {
        val before = saved(600)
        val later = start + SparkConfig.SNAPSHOT_GRACE_MS + 1
        assertEquals(before, before.mergeSnapshots(emptyList(), later))
        val short = before.mergeSnapshots(rows(500) + row(701), later, total = 601)
        assertEquals(601, short.snapshots.size)
        assertFalse(short.roster.complete)
        assertEquals(0, short.snapshot("id600")!!.missCount)
        val timeout = short.mergeSnapshots(rows(595), later + gap, stable = false)
        assertFalse(timeout.roster.complete)
        assertEquals(start, timeout.roster.completeAt)
        assertTrue(timeout.snapshots.all { it.missCount == 0 })
    }

    @Test
    fun invalidIdentifiersCannotBeTreatedAsComplete() {
        val next = saved(10).mergeSnapshots(rows(9) + row(1) + row(11).copy(conversationId = ""), start + gap)
        assertFalse(next.roster.complete)
        assertEquals(9, next.roster.read)
        assertEquals(10, next.snapshots.size)
        assertEquals(0, next.snapshot("id10")!!.missCount)
    }

    @Test
    fun realDeletionRequiresTimeAndSeparateRoundsAndCanRecover() {
        var cfg = saved(10)
        repeat(9) { cfg = cfg.mergeSnapshots(rows(9), start + it + 1) }
        assertEquals(1, cfg.snapshot("id10")!!.missCount)
        repeat(5) { cfg = cfg.mergeSnapshots(rows(9), start + (it + 1) * gap + 1) }
        assertFalse(cfg.snapshot("id10")!!.isHidden)
        cfg = cfg.mergeSnapshots(rows(9), start + SparkConfig.HIDE_DELAY_MS + 1)
        assertTrue(cfg.snapshot("id10")!!.isHidden)
        cfg = cfg.mergeSnapshots(rows(10), start + SparkConfig.HIDE_DELAY_MS + 2)
        assertTrue(cfg.snapshot("id10")!!.confirmed)
        assertEquals(0, cfg.snapshot("id10")!!.missCount)
    }

    @Test
    fun stableLargeReductionEventuallyConvergesWithoutLosingPins() {
        val template = ConversationTemplate("id10", null, "text", "", false, start)
        var cfg = saved(10).copy(
            forcedRenew = setOf("id10"), forcedSkip = setOf("id9"), conversations = listOf(template),
        )
        for (i in 0..6) cfg = cfg.mergeSnapshots(rows(6), start + i * gap)
        cfg = cfg.mergeSnapshots(rows(6), start + gap + SparkConfig.HIDE_DELAY_MS)
        assertEquals(6, cfg.snapshots.count { !it.isHidden })
        val later = start + SparkConfig.SNAPSHOT_GRACE_MS + 1
        cfg = cfg.mergeSnapshots(rows(6), later).pruneTemplates(later)
        assertEquals(setOf("id10"), cfg.forcedRenew)
        assertEquals(setOf("id9"), cfg.forcedSkip)
        assertEquals(template, cfg.conversation("id10"))
        assertEquals(6, cfg.snapshots.size)
    }

    @Test
    fun unknownSparkKeepsHistoryWithoutBecomingASendTarget() {
        val cfg = saved(1).copy(forcedRenew = setOf("id1"))
        val blank = row(1).copy(hasSpark = false, days = 0, state = -1, sparkKnown = false)
        val observed = cfg.mergeSnapshots(listOf(blank), start + 1)
        val current = observed.snapshots.single()
        assertTrue(current.hasSpark)
        assertFalse(current.sparkKnown)
        assertFalse(observed.needsRenewal(current))
        assertFalse(SparkGroup.NONE.accepts(blank))
        val live = JSONObject().put("conversationId", "id1").put("sparkKnown", false)
        assertFalse(observed.canAutoSend(live, retry = false))
        live.put("sparkKnown", true).put("spark", JSONObject().put("state", 1))
        assertFalse(observed.canAutoSend(live, retry = true))
        live.getJSONObject("spark").put("state", 2)
        assertTrue(observed.canAutoSend(live, retry = true))
        val noSpark = blank.copy(sparkKnown = true, noSparkSince = start)
        val first = observed.mergeSnapshots(listOf(noSpark), start + 2)
        assertTrue(first.snapshots.single().hasSpark)
        val confirmed = first.mergeSnapshots(listOf(noSpark), start + gap + 2)
        assertFalse(confirmed.snapshots.single().hasSpark)
        assertTrue(confirmed.snapshots.single().sparkKnown)
    }

    @Test
    fun accountRoundTripDoesNotMixListsOrSentDays() {
        val a = saved(12).copy(
            roster = RosterStatus(owner = "a"),
            sentDays = mapOf("id1" to "today"),
            forcedSkip = setOf("id2"), forcedRenew = setOf("id1"),
        ).mergeSnapshots(rows(8), start + 1)
        val archive = ConfigCodec.decode(ConfigCodec.encode(SparkConfig().withRoster(a, "a")))
        val b = a.withRoster(SparkConfig(), "b")
        assertTrue(b.snapshots.isEmpty() && b.sentDays.isEmpty())
        assertTrue(b.forcedSkip.isEmpty() && b.forcedRenew.isEmpty())
        val restored = b.mergeSnapshots(listOf(row(99)), start + 2).withRoster(archive, "a")
        assertEquals(a.snapshots, restored.snapshots)
        assertEquals(a.roster, restored.roster)
        assertEquals(a.sentDays, restored.sentDays)
        assertEquals(a.forcedRenew, restored.forcedRenew)
        assertEquals(a.forcedSkip, restored.forcedSkip)
    }

    @Test
    fun legacyStateKeepsPreviouslyHiddenRowsHidden() {
        val old = ConfigCodec.decode("""{"snapshots":[{"conversationId":"old","missCount":5}]}""")
        assertTrue(old.snapshots.single().isHidden)
        assertTrue(old.roster.owner.isEmpty())
    }

    private fun ordinary(n: Int) = row(n).copy(hasSpark = false, state = -1, days = 0, needsRenewal = false)

    @Test
    fun fewerOrdinaryRowsPreserveAllNineteenSparks() {
        val before = SparkConfig().mergeSnapshots(rows(19) + (20..42).map(::ordinary), start)
        val after = before.mergeSnapshots(rows(19), start + 1)
        assertFalse(after.roster.complete)
        assertTrue(after.reviewIds.isEmpty())
        assertEquals(42, after.snapshots.size)
        assertEquals(19, after.snapshots.count(SparkGroup.FIRE::accepts))
        assertEquals(0, after.snapshots.count(SparkGroup.NONE::accepts))
        assertEquals(23, after.snapshots.count { it.missing })
        assertEquals(19, after.selectedIds().size)
    }

    @Test
    fun equalCountReplacementRetainsHistoryUntilRecovery() {
        val replaced = saved(19).mergeSnapshots(rows(18) + row(20), start + 1)
        assertEquals(19, replaced.snapshots.count { it.currentSpark })
        assertEquals(setOf("id19"), replaced.reviewIds)
        assertTrue(replaced.roster.complete)
        val lost = replaced.snapshot("id19")!!
        assertTrue(lost.hasSpark)
        assertFalse(SparkGroup.FIRE.accepts(lost))
        assertFalse(replaced.ruleEligible(lost))
        assertFalse(replaced.needsRenewal(lost))
        val recovered = replaced.mergeSnapshots(rows(20), start + 2)
        assertTrue(recovered.reviewIds.isEmpty())
        assertEquals(20, recovered.snapshots.count { it.currentSpark })
    }

    @Test
    fun onlyPreviouslyConfirmedOrPinnedUncertaintiesNeedReview() {
        val before = SparkConfig(forcedRenew = setOf("id4", "id6"), forcedSkip = setOf("id5"))
            .mergeSnapshots(rows(2) + (3..5).map(::ordinary), start)
        val unknown = (2..5).map { ordinary(it).copy(sparkKnown = false) }
        val after = before.mergeSnapshots(unknown + row(7).copy(sparkKnown = false), start + 1)
        assertEquals(setOf("id1", "id2", "id4", "id6"), after.reviewIds)
        assertTrue(after.selectedIds().isEmpty())
        assertTrue(after.snapshots.none { SparkGroup.NONE.accepts(it) || SparkGroup.FIRE.accepts(it) })
        val recovered = after.mergeSnapshots(rows(2) + (3..6).map(::ordinary), start + 2)
        assertTrue(recovered.reviewIds.isEmpty())
        assertEquals(setOf("id1", "id2", "id4", "id6"), recovered.selectedIds())
        val switched = after.withRoster(SparkConfig().mergeSnapshots(rows(6), start), "b")
        assertTrue(switched.reviewIds.isEmpty())
        assertEquals(after.reviewIds, switched.withRoster(after, "a").reviewIds)
    }

    @Test
    fun conflictingDuplicateNeverCreatesASendTarget() {
        val next = saved(2).mergeSnapshots(listOf(row(1), row(1), row(2), ordinary(2)), start + 1)
        assertFalse(next.roster.complete)
        assertEquals(2, next.snapshots.size)
        assertEquals(setOf("id2"), next.reviewIds)
        assertEquals(setOf("id1"), next.selectedIds())
    }

    @Test
    fun hiddenHistoryStaysQuietUnlessPinnedAndStableNoFirePinsSurviveShrink() {
        val pin = ordinary(11).copy(noSparkSince = start)
        val before = SparkConfig(forcedRenew = setOf("id11")).mergeSnapshots(rows(10) + pin, start)
        val partial = before.mergeSnapshots(rows(5) + pin, start + 1)
        assertTrue("id11" !in partial.reviewIds)
        val hidden = row(12).copy(missing = true, missCount = SparkConfig.HIDDEN_AFTER_MISSES)
        val restored = before.copy(snapshots = before.snapshots + hidden)
        assertTrue(restored.reviewIds.isEmpty())
        assertEquals(setOf("id12"), restored.copy(forcedRenew = setOf("id12")).reviewIds)
    }
}
