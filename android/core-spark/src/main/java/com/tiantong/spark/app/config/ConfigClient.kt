package com.tiantong.spark.app.config

import android.content.Context
import android.os.Bundle
import com.tiantong.spark.app.provider.ConfigContract
import com.tiantong.spark.app.config.model.ConversationSnapshot

object ConfigClient {
    fun read(context: Context): SparkConfig? = runCatching {
        ConfigTransfer.request { resolve(context, ConfigContract.METHOD_READ, extras = it) }
            ?.let(ConfigCodec::decodeOrNull)
    }.getOrNull()

    fun readRelationSnapshots(context: Context): String? =
        resolve(context, ConfigContract.METHOD_READ_RELATION_SNAPSHOTS)
            ?.takeIf { it.getBoolean(ConfigContract.KEY_OK) }
            ?.getString(ConfigContract.KEY_JSON)

    fun readMediaRecords(context: Context): String? =
        resolve(context, ConfigContract.METHOD_READ_MEDIA_RECORDS, null, Bundle())
            ?.takeIf { it.getBoolean(ConfigContract.KEY_OK) }
            ?.getString(ConfigContract.KEY_JSON)

    fun write(context: Context, config: SparkConfig): Boolean = runCatching {
        ConfigTransfer.send(ConfigCodec.encode(config), Bundle()) {
            resolve(context, ConfigContract.METHOD_WRITE, extras = it)
        }?.getBoolean(ConfigContract.KEY_OK) == true
    }.getOrDefault(false)

    fun takePetAction(context: Context, id: String): String? =
        resolve(context, ConfigContract.METHOD_TAKE_PET_ACTION, id)?.getString(ConfigContract.KEY_JSON)

    fun relationNames(context: Context): Map<String, String> {
        val json = resolve(context, ConfigContract.METHOD_RELATION_NAMES)?.getString(ConfigContract.KEY_JSON)
            ?: return emptyMap()
        val names = org.json.JSONObject(json)
        return names.keys().asSequence().associateWith { names.optString(it) }
    }

    fun petUpdate(context: Context, patch: org.json.JSONObject): Boolean =
        ok(context, ConfigContract.METHOD_PET_UPDATE) {
            putString(ConfigContract.KEY_JSON, patch.toString())
        }

    fun markSent(context: Context, conversationId: String, day: String): Boolean =
        ok(context, ConfigContract.METHOD_MARK_SENT, conversationId) {
            putString(ConfigContract.KEY_DAY, day)
        }

    fun markSentBatch(context: Context, conversationIds: List<String>, day: String, owner: String): Boolean =
        ok(context, ConfigContract.METHOD_MARK_SENT_BATCH, owner) {
            putString(ConfigContract.KEY_JSON, org.json.JSONArray(conversationIds).toString())
            putString(ConfigContract.KEY_DAY, day)
        }

    fun note(context: Context, text: String, at: Long): Boolean =
        ok(context, ConfigContract.METHOD_NOTE, text) {
            putLong(ConfigContract.KEY_TIME, at)
        }

    fun prune(context: Context, now: Long): Boolean =
        ok(context, ConfigContract.METHOD_PRUNE) {
            putLong(ConfigContract.KEY_TIME, now)
        }

    fun touchHost(context: Context, at: Long): Boolean =
        ok(context, ConfigContract.METHOD_TOUCH_HOST) {
            putLong(ConfigContract.KEY_TIME, at)
        }

    fun markRunDay(context: Context, day: String): Boolean =
        ok(context, ConfigContract.METHOD_MARK_RUN_DAY) {
            putString(ConfigContract.KEY_JSON, day)
            putLong(ConfigContract.KEY_TIME, System.currentTimeMillis())
        }

    fun putAvatars(context: Context, images: Bundle, urls: Bundle): Int =
        count(context, ConfigContract.METHOD_PUT_AVATARS) {
            putBundle(ConfigContract.KEY_IMAGES, images)
            putBundle(ConfigContract.KEY_URLS, urls)
        }

    fun putEmojis(context: Context, images: Bundle, urls: Bundle, names: Bundle = Bundle()): Int =
        count(context, ConfigContract.METHOD_PUT_EMOJIS) {
            putBundle(ConfigContract.KEY_IMAGES, images)
            putBundle(ConfigContract.KEY_URLS, urls)
            putBundle(ConfigContract.KEY_NAMES, names)
        }

    internal fun consumeRetry(context: Context, owner: String): Boolean =
        ok(context, ConfigContract.METHOD_CONSUME_RETRY, owner) {}

    fun activateRoster(context: Context, owner: String): Boolean? =
        resolve(context, ConfigContract.METHOD_ACTIVATE_ROSTER, owner)
            ?.takeIf { it.getBoolean(ConfigContract.KEY_OK) }?.getBoolean("changed")

    data class RosterResult(val complete: Boolean, val review: Int, val read: Int)

    fun putSnapshots(
        context: Context,
        owner: String,
        snapshots: List<ConversationSnapshot>,
        total: Int,
        stable: Boolean,
    ): RosterResult? = runCatching {
        val extras = Bundle().apply {
            putInt("total", total)
            putBoolean("stable", stable)
        }
        ConfigTransfer.send(ConfigCodec.encodeSnapshots(snapshots).toString(), extras) {
            resolve(context, ConfigContract.METHOD_PUT_SNAPSHOTS, owner, it)
        }?.takeIf { it.getBoolean(ConfigContract.KEY_OK) }?.let {
            RosterResult(it.getBoolean("complete"), it.getInt("review"), it.getInt("read", snapshots.size))
        }
    }.getOrNull()

    fun putRelationSnapshot(context: Context, json: String): Boolean =
        ok(context, ConfigContract.METHOD_PUT_RELATION_SNAPSHOT) {
            putString(ConfigContract.KEY_JSON, json)
        }

    fun consumeRelationRequest(context: Context): Boolean =
        count(context, ConfigContract.METHOD_CONSUME_RELATION_REQUEST) {} > 0

    fun putMediaRecord(context: Context, json: String): Boolean =
        ok(context, ConfigContract.METHOD_PUT_MEDIA_RECORD) {
            putString(ConfigContract.KEY_JSON, json)
        }

    fun deleteMediaRecord(context: Context, id: String): Boolean =
        ok(context, ConfigContract.METHOD_DELETE_MEDIA_RECORD) {
            putString(ConfigContract.KEY_JSON, id)
        }

    fun clearMediaRecords(context: Context): Boolean =
        ok(context, ConfigContract.METHOD_CLEAR_MEDIA_RECORDS) {}

    fun consumeMediaRequest(context: Context): Boolean =
        count(context, ConfigContract.METHOD_CONSUME_MEDIA_REQUEST) {} > 0

    internal fun wakeState(context: Context): Bundle? = resolve(context, ConfigContract.METHOD_WAKE_PHASE)

    fun petWakeInProgress(context: Context): Boolean {
        val state = wakeState(context) ?: return true
        return state.getBoolean("petWake")
    }

    internal fun wakePhase(context: Context, id: Long, phase: com.tiantong.spark.app.alarm.WakePhase, message: String = "") =
        ok(context, ConfigContract.METHOD_WAKE_PHASE, phase.name) {
            putLong("id", id)
            putString("message", message)
        }

    private fun resolve(context: Context, method: String, arg: String? = null, extras: Bundle? = null): Bundle? =
        try {
            context.contentResolver.call(ConfigContract.URI, method, arg, extras)
        } catch (t: Throwable) {
            null
        }

    private inline fun ok(context: Context, method: String, arg: String? = null, build: Bundle.() -> Unit): Boolean =
        try {
            context.contentResolver.call(ConfigContract.URI, method, arg, Bundle().apply(build))
                ?.getBoolean(ConfigContract.KEY_OK) == true
        } catch (t: Throwable) {
            false
        }

    private inline fun count(context: Context, method: String, build: Bundle.() -> Unit): Int =
        try {
            val result = context.contentResolver.call(ConfigContract.URI, method, null, Bundle().apply(build))
            if (result?.getBoolean(ConfigContract.KEY_OK) == true) result.getInt(ConfigContract.KEY_WRITTEN) else -1
        } catch (t: Throwable) {
            -1
        }
}
