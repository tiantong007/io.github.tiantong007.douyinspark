package com.tiantong.spark.app.config

import com.tiantong.spark.app.config.model.ConversationSnapshot
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class RenewRulesTest {
    private fun snap(
        state: Int = 2,
        hasSpark: Boolean = true,
        stateText: String = "",
        days: Int = 10,
        needsRenewal: Boolean = true,
        id: String = "1",
    ) = ConversationSnapshot(
        conversationId = id,
        name = "n",
        remark = "",
        avatar = "",
        peerUid = "",
        days = days,
        state = state,
        stateText = stateText,
        recoverDays = 0,
        recoverNeedDays = 0,
        hasSpark = hasSpark,
        needsRenewal = needsRenewal,
        isGroup = false,
        updatedAt = 0L,
    )

    @Test
    fun `state 1 is always eligible`() {
        val config = SparkConfig(renewRules = RenewRules(enabled = true))
        assertTrue(config.ruleEligible(snap(state = 1, needsRenewal = false)))
    }

    @Test
    fun `state 2 follows renewState2`() {
        assertTrue(SparkConfig(renewRules = RenewRules(renewState2 = true)).ruleEligible(snap(state = 2)))
        assertFalse(SparkConfig(renewRules = RenewRules(renewState2 = false)).ruleEligible(snap(state = 2)))
    }

    @Test
    fun `lightable requires renewCanLight`() {
        val light = snap(state = -1, hasSpark = false, stateText = "可点亮", needsRenewal = false)
        assertFalse(SparkConfig(renewRules = RenewRules(renewCanLight = false)).ruleEligible(light))
        assertTrue(SparkConfig(renewRules = RenewRules(renewCanLight = true)).ruleEligible(light))
    }

    @Test
    fun `day range filters`() {
        val config = SparkConfig(renewRules = RenewRules(minDays = 20, maxDays = 100))
        assertFalse(config.ruleEligible(snap(days = 10)))
        assertTrue(config.ruleEligible(snap(days = 50)))
        assertFalse(config.ruleEligible(snap(days = 200)))
    }

    @Test
    fun `disabled rules fall back to hasSpark`() {
        val config = SparkConfig(renewRules = RenewRules(enabled = false))
        assertFalse(config.ruleEligible(snap(state = 2, hasSpark = false, stateText = "可点亮")))
        assertTrue(config.ruleEligible(snap(state = 2, hasSpark = true)))
    }

    @Test
    fun `cross midnight window`() {
        val rules = RenewRules(windowStart = 23 * 60, windowEnd = 60)
        assertTrue(rules.inWindow(23 * 60 + 30))
        assertTrue(rules.inWindow(30))
        assertFalse(rules.inWindow(12 * 60))
    }
}
