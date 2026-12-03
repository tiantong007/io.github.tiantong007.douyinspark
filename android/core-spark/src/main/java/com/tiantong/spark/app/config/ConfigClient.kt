package com.tiantong.spark.app.config

import android.content.Context
import android.os.Bundle
import com.tiantong.spark.app.provider.ConfigContract
import com.tiantong.spark.app.config.ConfigCodec
import com.tiantong.spark.app.config.model.ConversationSnapshot
import com.tiantong.spark.app.config.SparkConfig
import com.tiantong.spark.app.provider.ConfigProvider

object ConfigClient {
    fun read(context: Context): SparkConfig? =
        runCatching {
            val result = context.contentResolver.call(ConfigContract.URI, ConfigContract.METHOD_READ, null, null)
            val json = result?.getString(ConfigContract.KEY_JSON) ?: return null
            ConfigCodec.decode(json)
        }.getOrNull()

    fun write(
        context: Context,
        config: SparkConfig,
    ): Boolean =
        runCatching {
            val extras = Bundle().apply { putString(ConfigContract.KEY_JSON, ConfigCodec.encode(config)) }
            context.contentResolver.call(ConfigContract.URI, ConfigContract.METHOD_WRITE, null, extras)
                ?.getBoolean(ConfigContract.KEY_OK) == true
        }.getOrDefault(false)

    fun markSent(
        context: Context,
        conversationId: String,
        day: String,
    ): Boolean =
        runCatching {
            val extras = Bundle().apply { putString(ConfigContract.KEY_DAY, day) }
            context.contentResolver.call(ConfigContract.URI, ConfigContract.METHOD_MARK_SENT, conversationId, extras)
                ?.getBoolean(ConfigContract.KEY_OK) == true
        }.getOrDefault(false)

    fun note(
        context: Context,
        text: String,
        at: Long,
    ): Boolean =
        runCatching {
            val extras = Bundle().apply { putLong(ConfigContract.KEY_TIME, at) }
            context.contentResolver.call(ConfigContract.URI, ConfigContract.METHOD_NOTE, text, extras)
                ?.getBoolean(ConfigContract.KEY_OK) == true
        }.getOrDefault(false)

    fun prune(
        context: Context,
        now: Long,
    ): Boolean =
        runCatching {
            val extras = Bundle().apply { putLong(ConfigContract.KEY_TIME, now) }
            context.contentResolver.call(ConfigContract.URI, ConfigContract.METHOD_PRUNE, null, extras)
                ?.getBoolean(ConfigContract.KEY_OK) == true
        }.getOrDefault(false)

    fun touchHost(
        context: Context,
        at: Long,
    ): Boolean =
        runCatching {
            val extras = Bundle().apply { putLong(ConfigContract.KEY_TIME, at) }
            context.contentResolver.call(ConfigContract.URI, ConfigContract.METHOD_TOUCH_HOST, null, extras)
                ?.getBoolean(ConfigContract.KEY_OK) == true
        }.getOrDefault(false)

    fun putAvatars(
        context: Context,
        images: Bundle,
        urls: Bundle,
    ): Int =
        runCatching {
            val extras =
                Bundle().apply {
                    putBundle(ConfigContract.KEY_IMAGES, images)
                    putBundle(ConfigContract.KEY_URLS, urls)
                }
            val result = context.contentResolver.call(ConfigContract.URI, ConfigContract.METHOD_PUT_AVATARS, null, extras)
            if (result?.getBoolean(ConfigContract.KEY_OK) == true) {
                result.getInt(ConfigContract.KEY_WRITTEN)
            } else {
                -1
            }
        }.getOrDefault(-1)

    fun putEmojis(
        context: Context,
        images: Bundle,
        urls: Bundle,
        names: Bundle = Bundle(),
    ): Int =
        runCatching {
            val extras =
                Bundle().apply {
                    putBundle(ConfigContract.KEY_IMAGES, images)
                    putBundle(ConfigContract.KEY_URLS, urls)
                    putBundle(ConfigContract.KEY_NAMES, names)
                }
            val result = context.contentResolver.call(ConfigContract.URI, ConfigContract.METHOD_PUT_EMOJIS, null, extras)
            if (result?.getBoolean(ConfigContract.KEY_OK) == true) {
                result.getInt(ConfigContract.KEY_WRITTEN)
            } else {
                -1
            }
        }.getOrDefault(-1)

    fun putSnapshots(
        context: Context,
        snapshots: List<ConversationSnapshot>,
    ): Boolean =
        runCatching {
            val extras =
                Bundle().apply {
                    putString(ConfigContract.KEY_JSON, ConfigCodec.encodeSnapshots(snapshots).toString())
                }
            context.contentResolver.call(ConfigContract.URI, ConfigContract.METHOD_PUT_SNAPSHOTS, null, extras)
                ?.getBoolean(ConfigContract.KEY_OK) == true
        }.getOrDefault(false)
}
