package com.tiantong.spark.tools.features.devtool.bridge

import java.util.concurrent.atomic.AtomicInteger

object ObjectHandles {
    private const val MAX_HANDLES = 64

    private val counter = AtomicInteger(0)

    private val handles =
        object : LinkedHashMap<String, Any>(MAX_HANDLES, 0.75f, true) {
            override fun removeEldestEntry(eldest: MutableMap.MutableEntry<String, Any>): Boolean = size > MAX_HANDLES
        }

    fun put(value: Any): String {
        synchronized(handles) {
            val id = "obj:${counter.incrementAndGet()}"
            handles[id] = value
            return id
        }
    }

    fun get(handle: String): Any? = synchronized(handles) { handles[handle] }

    fun clear() {
        synchronized(handles) { handles.clear() }
    }
}
