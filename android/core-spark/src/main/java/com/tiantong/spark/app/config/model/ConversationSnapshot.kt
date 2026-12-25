package com.tiantong.spark.app.config.model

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

    val petElf: Boolean = false,

    val petLevel: Int = 0,

    val petCloseness: Int = 0,

    val petClosenessTarget: Int = 0,
) {
    val displayName: String get() = remark.ifBlank { name }.ifBlank { idTail() }

    fun idTail(): String = (peerUid.ifBlank { conversationId }).takeLast(6).ifBlank { "未知会话" }

    fun kind(): SparkKind = SparkKind.of(hasSpark, state, stateText, expireText)

    val isHidden: Boolean get() = missCount >= SparkConfig.HIDDEN_AFTER_MISSES
}
