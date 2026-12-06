package com.tiantong.spark.app.media

import android.content.Context
import java.io.File

object MediaRecordStore {
    private const val FILE_NAME = "media_records.json"
    private const val KEEP = 50

    private fun file(context: Context): File = File(context.filesDir, FILE_NAME)

    @Synchronized
    fun load(context: Context): List<MediaRecord> {
        val f = file(context)
        if (!f.exists()) return emptyList()
        return runCatching { MediaRecordCodec.decodeList(f.readText(Charsets.UTF_8)) }
            .getOrElse { emptyList() }
    }

    @Synchronized
    fun add(
        context: Context,
        record: MediaRecord,
    ): Boolean {
        val all = load(context).filter { it.id != record.id }
        val merged = (listOf(record) + all).take(KEEP)
        return write(context, merged)
    }

    @Synchronized
    fun delete(
        context: Context,
        id: String,
    ): Boolean = write(context, load(context).filter { it.id != id })

    @Synchronized
    fun clear(context: Context): Boolean = write(context, emptyList())

    private fun write(
        context: Context,
        list: List<MediaRecord>,
    ): Boolean =
        runCatching {
            file(context).writeText(MediaRecordCodec.encodeList(list), Charsets.UTF_8)
            true
        }.getOrElse { false }
}
