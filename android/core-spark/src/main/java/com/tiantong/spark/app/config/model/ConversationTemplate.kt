package com.tiantong.spark.app.config.model

import com.tiantong.spark.app.config.Hash
import com.tiantong.spark.app.config.SparkConfig

data class ConversationTemplate(
    val conversationId: String,
    val inheritFrom: String?,
    val body: String,
    val parentHashAtSync: String,
    val autoSync: Boolean,
    val updatedAt: Long,
    val selectedAt: Long = 0L,
    val variables: List<TemplateVar> = emptyList(),
) {

    val modified: Boolean
        get() = inheritFrom != null && inheritFrom != SparkConfig.BUILTIN_BLANK && Hash.of(body) != parentHashAtSync
}
