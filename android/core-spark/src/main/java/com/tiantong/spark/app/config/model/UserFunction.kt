package com.tiantong.spark.app.config.model

data class UserFunction(
    val id: String,
    val name: String,
    val params: String,
    val body: String,
    val desc: String = "",
    val updatedAt: Long = 0L,
) {

    fun declaration(): String = body.trim()
}
