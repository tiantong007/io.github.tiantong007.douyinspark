package com.tiantong.spark.app.relation

import android.content.Context
import com.tiantong.spark.app.config.ConfigClient

interface RelationSnapshotBackend {
    fun readAll(): List<RelationSnapshot>

    fun write(snapshot: RelationSnapshot): Boolean
}

class LocalRelationBackend(private val context: Context) : RelationSnapshotBackend {
    override fun readAll(): List<RelationSnapshot> = RelationSnapshotStore.load(context)

    override fun write(snapshot: RelationSnapshot): Boolean = RelationSnapshotStore.save(context, snapshot)
}

class ProviderRelationBackend(private val context: Context) : RelationSnapshotBackend {
    override fun readAll(): List<RelationSnapshot> =
        ConfigClient.readRelationSnapshots(context)?.let { RelationSnapshotCodec.decodeList(it) } ?: emptyList()

    override fun write(snapshot: RelationSnapshot): Boolean =
        ConfigClient.putRelationSnapshot(context, RelationSnapshotCodec.encode(snapshot))
}
