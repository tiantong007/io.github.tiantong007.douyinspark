package com.tiantong.spark.app.relation

import android.content.Context
import com.tiantong.spark.app.config.ConfigClient

class ProviderRelationBackend(private val context: Context) {
    fun readAll(): List<RelationSnapshot> =
        ConfigClient.readRelationSnapshots(context)?.let { RelationSnapshotCodec.decodeList(it) } ?: emptyList()

    fun write(snapshot: RelationSnapshot): Boolean =
        ConfigClient.putRelationSnapshot(context, RelationSnapshotCodec.encode(snapshot))
}
