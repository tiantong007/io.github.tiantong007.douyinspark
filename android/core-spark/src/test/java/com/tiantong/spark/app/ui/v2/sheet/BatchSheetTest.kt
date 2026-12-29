package com.tiantong.spark.app.ui.v2.sheet

import com.tiantong.spark.app.config.SparkConfig
import com.tiantong.spark.app.config.model.ConversationSnapshot
import com.tiantong.spark.app.config.model.TemplateGroup
import com.tiantong.spark.app.ui.v2.state.SparkGroup
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class BatchSheetTest {
    private val template = TemplateGroup("one", "招呼", "早", 1L)

    @Test
    fun applyingOnlyReplacesSelectedCopies() {
        val cfg = SparkConfig(groups = listOf(template)).withTemplate(template, setOf("a", "b"))
        val next = cfg.withTemplate(template.copy(id = "two", body = "晚"), setOf("b", "c"))
        assertEquals(3, next.conversations.size)
        assertEquals(cfg.conversation("a"), next.conversation("a"))
        assertEquals("two", next.inheritKey("b"))
        assertEquals("晚", next.conversation("c")?.body)
        assertTrue(next.conversation("b")!!.autoSync)
    }

    @Test
    fun syncRespectsIndependentEditsAndOptOut() {
        val base = SparkConfig(groups = listOf(template)).withTemplate(template, setOf("a", "b", "c"))
        val cfg = base.copy(conversations = base.conversations.map {
            when (it.conversationId) {
                "b" -> it.copy(body = "独立消息")
                "c" -> it.copy(autoSync = false)
                else -> it
            }
        })
        val next = cfg.withSavedTemplate(template.copy(body = "新消息", updatedAt = 2L))
        assertEquals("新消息", next.conversation("a")?.body)
        assertEquals(false, next.conversation("a")?.modified)
        assertEquals(cfg.conversation("b"), next.conversation("b"))
        assertEquals(cfg.conversation("c"), next.conversation("c"))
    }

    @Test
    fun sparkGroupIsIndependentOfDaysAndRenewal() {
        val row = ConversationSnapshot("a", "小林", "", "", "", 0, 2, "", 0, 0,
            hasSpark = true, needsRenewal = false, isGroup = false, updatedAt = 1L)
        val rows = listOf(row, row.copy(days = 12, hasSpark = false, needsRenewal = true, isGroup = true))
        assertEquals(listOf(2, 1, 1), SparkGroup.entries.map { rows.count(it::accepts) })
        assertEquals(row, rows.single(SparkGroup.FIRE::accepts))
    }
}
