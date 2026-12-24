package com.tiantong.spark.app.relation

import android.content.Context
import java.io.File

object RelationSnapshotStore {
    private const val FILE_NAME = "relation_snapshots.json"
    private const val KEEP = 30

    private fun file(context: Context): File = File(context.filesDir, FILE_NAME)

    @Synchronized
    fun load(context: Context): List<RelationSnapshot> {
        val f = file(context)
        if (!f.exists()) return emptyList()
        return runCatching { RelationSnapshotCodec.decodeList(f.readText(Charsets.UTF_8)) }
            .getOrElse { emptyList() }
    }

    @Synchronized
    fun save(
        context: Context,
        snapshot: RelationSnapshot,
    ): Boolean {
        val all = load(context).filter { it.sortKey() != snapshot.sortKey() }.toMutableList()
        all.add(snapshot)
        all.sortBy { it.sortKey() }
        val trimmed = if (all.size > KEEP) all.subList(all.size - KEEP, all.size).toList() else all
        return runCatching {
            file(context).writeText(RelationSnapshotCodec.encodeList(trimmed), Charsets.UTF_8)
            true
        }.getOrElse { false }
    }

    fun latest(context: Context): RelationSnapshot? = load(context).maxByOrNull { it.sortKey() }

    fun previous(context: Context): RelationSnapshot? =
        load(context).sortedBy { it.sortKey() }.let { if (it.size >= 2) it[it.size - 2] else null }
}
