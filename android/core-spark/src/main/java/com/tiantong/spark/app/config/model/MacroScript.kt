package com.tiantong.spark.app.config.model

data class MacroScript(
    val id: String,
    val name: String,
    val body: String,

    val appliesTo: Set<String> = emptySet(),

    val templateOnly: Set<String> = emptySet(),
    val updatedAt: Long = 0L,
)
