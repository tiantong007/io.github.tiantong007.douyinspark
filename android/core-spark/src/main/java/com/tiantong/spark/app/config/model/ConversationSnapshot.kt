package com.tiantong.spark.app.config.model

import org.json.JSONObject
import com.tiantong.spark.app.config.SparkConfig

data class ConversationSnapshot(
    val conversationId: String,
    val name: String,
    val remark: String,
    val avatar: String,
    val peerUid: String,
    val days: Int,
    val state: Int,
    val stateText: String,
    val recoverDays: Int,
    val recoverNeedDays: Int,

    val flameText: String = "",

    val expireText: String = "",
    val hasSpark: Boolean,
    val needsRenewal: Boolean,
    val isGroup: Boolean,
    val updatedAt: Long,

    val missCount: Int = 0,
    val firstMissAt: Long = 0L,
    val lastMissAt: Long = 0L,
    val missing: Boolean = false,
    val sparkKnown: Boolean = true,
    val noSparkSince: Long = 0L,

    val petElf: Boolean = false,

    val petLevel: Int = 0,

    val petCloseness: Int = 0,

    val petClosenessTarget: Int = 0,
) {
    val displayName: String get() = remark.ifBlank { name }.ifBlank { idTail() }

    fun idTail(): String = (peerUid.ifBlank { conversationId }).takeLast(6).ifBlank { "未知会话" }

    fun kind(): SparkKind = SparkKind.of(hasSpark, state, stateText, expireText)

    val isHidden: Boolean get() = missCount >= SparkConfig.HIDDEN_AFTER_MISSES &&
        (firstMissAt == 0L || lastMissAt - firstMissAt >= SparkConfig.HIDE_DELAY_MS)

    val confirmed: Boolean get() = !missing && !isHidden && sparkKnown
    val currentSpark: Boolean get() = confirmed && hasSpark
}

fun ConversationSnapshot.summaryJson(label: String): JSONObject = JSONObject()
    .put("conversationId", conversationId)
    .put("name", label)
    .put("days", days)
    .put("hasSpark", hasSpark)
    .put("needsRenewal", needsRenewal)
    .put("isGroup", isGroup)
