package com.tiantong.spark.app.config

import org.junit.Assert.*
import org.junit.Test

class RenewRulesTest {
    @Test fun membershipMayIncludeLitRowsButRegularSendingMustNot() {
        val rules = RenewRules(minDays = 2, state3MinDays = 5, skipGroups = true)
        assertTrue(rules.allows(1, 3, false, includeLit = true))
        assertFalse(rules.allows(1, 3, false))
        assertFalse(rules.allows(2, 1, false))
        assertTrue(rules.allows(2, 3, false))
        assertFalse(rules.allows(3, 4, false))
        assertTrue(rules.allows(3, 5, false))
        assertFalse(rules.allows(3, 5, true))
        assertFalse(rules.copy(renewState3 = false).allows(3, 5, false))
        assertFalse(rules.allows(-1, 300, false, includeLit = true))
    }
}
