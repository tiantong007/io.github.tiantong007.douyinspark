package com.tiantong.spark.app.provider

import java.util.UUID

object PetPageRequest {
    private var pending: Pair<String, String>? = null
    private var issuedAt = 0L

    @Synchronized
    fun issue(json: String): String {
        val id = UUID.randomUUID().toString()
        pending = id to json
        issuedAt = System.nanoTime()
        return id
    }

    @Synchronized
    fun take(id: String): String? {
        val request = pending?.takeIf { it.first == id } ?: return null
        pending = null
        return request.second.takeIf { System.nanoTime() - issuedAt in 0..15_000_000_000L }
    }
}
