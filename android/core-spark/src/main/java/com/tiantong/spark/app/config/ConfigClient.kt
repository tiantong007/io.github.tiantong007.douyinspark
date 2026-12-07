package com.tiantong.spark.app.config

import android.content.Context
import android.os.Bundle
import com.tiantong.spark.app.provider.ConfigContract
import com.tiantong.spark.app.config.model.ConversationSnapshot

object ConfigClient {
    fun read(context: Context): SparkConfig? =
        try {
            context.contentResolver
                .call(ConfigContract.URI, ConfigContract.METHOD_READ, null, null)
                ?.getString(ConfigContract.KEY_JSON)
                ?.let(ConfigCodec::decode)
        } catch (t: Throwable) {
            null
        }

    fun write(
        context: Context,
        config: SparkConfig,
    ): Boolean =
        invoke(context, ConfigContract.METHOD_WRITE, null) {
            putString(ConfigContract.KEY_JSON, ConfigCodec.encode(config))
        }

    fun markSent(
        context: Context,
        conversationId: String,
        day: String,
    ): Boolean =
        invoke(context, ConfigContract.METHOD_MARK_SENT, conversationId) {
            putString(ConfigContract.KEY_DAY, day)
        }

    fun note(
        context: Context,
        text: String,
        at: Long,
    ): Boolean =
        invoke(context, ConfigContract.METHOD_NOTE, text) {
            putLong(ConfigContract.KEY_TIME, at)
        }

    fun prune(
        context: Context,
        now: Long,
    ): Boolean =
        invoke(context, ConfigContract.METHOD_PRUNE, null) {
            putLong(ConfigContract.KEY_TIME, now)
        }

    fun touchHost(
        context: Context,
        at: Long,
    ): Boolean =
        invoke(context, ConfigContract.METHOD_TOUCH_HOST, null) {
            putLong(ConfigContract.KEY_TIME, at)
        }

    fun putAvatars(
        context: Context,
        images: Bundle,
        urls: Bundle,
    ): Int =
        invokeCount(context, ConfigContract.METHOD_PUT_AVATARS) {
            putBundle(ConfigContract.KEY_IMAGES, images)
            putBundle(ConfigContract.KEY_URLS, urls)
        }

    fun putEmojis(
        context: Context,
        images: Bundle,
        urls: Bundle,
        names: Bundle = Bundle(),
    ): Int =
        invokeCount(context, ConfigContract.METHOD_PUT_EMOJIS) {
            putBundle(ConfigContract.KEY_IMAGES, images)
            putBundle(ConfigContract.KEY_URLS, urls)
            putBundle(ConfigContract.KEY_NAMES, names)
        }

    fun putSnapshots(
        context: Context,
        snapshots: List<ConversationSnapshot>,
    ): Boolean =
        invoke(context, ConfigContract.METHOD_PUT_SNAPSHOTS, null) {
            putString(ConfigContract.KEY_JSON, ConfigCodec.encodeSnapshots(snapshots).toString())
        }

    fun readRelationSnapshots(context: Context): String? =
        try {
            context.contentResolver
                .call(ConfigContract.URI, ConfigContract.METHOD_READ_RELATION_SNAPSHOTS, null, null)
                ?.takeIf { it.getBoolean(ConfigContract.KEY_OK) }
                ?.getString(ConfigContract.KEY_JSON)
        } catch (t: Throwable) {
            null
        }

    fun putRelationSnapshot(
        context: Context,
        json: String,
    ): Boolean =
        invoke(context, ConfigContract.METHOD_PUT_RELATION_SNAPSHOT, null) {
            putString(ConfigContract.KEY_JSON, json)
        }

    fun consumeRelationRequest(context: Context): Boolean =
        invokeCount(context, ConfigContract.METHOD_CONSUME_RELATION_REQUEST) {} > 0

    fun putMediaRecord(
        context: Context,
        json: String,
    ): Boolean =
        invoke(context, ConfigContract.METHOD_PUT_MEDIA_RECORD, null) {
            putString(ConfigContract.KEY_JSON, json)
        }

    fun readMediaRecords(context: Context): String? =
        try {
            context.contentResolver.call(
                ConfigContract.URI,
                ConfigContract.METHOD_READ_MEDIA_RECORDS,
                null,
                Bundle(),
            )
                ?.takeIf { it.getBoolean(ConfigContract.KEY_OK) }
                ?.getString(ConfigContract.KEY_JSON)
        } catch (t: Throwable) {
            null
        }

    fun deleteMediaRecord(
        context: Context,
        id: String,
    ): Boolean =
        invoke(context, ConfigContract.METHOD_DELETE_MEDIA_RECORD, null) {
            putString(ConfigContract.KEY_JSON, id)
        }

    fun clearMediaRecords(context: Context): Boolean =
        invoke(context, ConfigContract.METHOD_CLEAR_MEDIA_RECORDS, null) {}

    fun consumeMediaRequest(context: Context): Boolean =
        invokeCount(context, ConfigContract.METHOD_CONSUME_MEDIA_REQUEST) {} > 0

    fun markRunDay(
        context: Context,
        day: String,
    ): Boolean =
        invoke(context, ConfigContract.METHOD_MARK_RUN_DAY, null) {
            putString(ConfigContract.KEY_JSON, day)
            putLong(ConfigContract.KEY_TIME, System.currentTimeMillis())
        }

    private inline fun invoke(
        context: Context,
        method: String,
        arg: String?,
        build: Bundle.() -> Unit,
    ): Boolean =
        try {
            val extras = Bundle().apply(build)
            context.contentResolver.call(ConfigContract.URI, method, arg, extras)
                ?.getBoolean(ConfigContract.KEY_OK) == true
        } catch (t: Throwable) {
            false
        }

    private inline fun invokeCount(
        context: Context,
        method: String,
        build: Bundle.() -> Unit,
    ): Int =
        try {
            val extras = Bundle().apply(build)
            val result = context.contentResolver.call(ConfigContract.URI, method, null, extras)
            if (result?.getBoolean(ConfigContract.KEY_OK) == true) {
                result.getInt(ConfigContract.KEY_WRITTEN)
            } else {
                -1
            }
        } catch (t: Throwable) {
            -1
        }
}
