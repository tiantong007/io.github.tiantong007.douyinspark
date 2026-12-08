package com.tiantong.spark.app.media

data class MediaRecord(
    val id: String,
    val capturedAt: String,
    val aid: String,
    val desc: String,
    val authorName: String,
    val payload: String,
)
