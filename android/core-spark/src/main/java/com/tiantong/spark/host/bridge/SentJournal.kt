package com.tiantong.spark.host.bridge

import android.content.Context
import com.tiantong.spark.app.config.ConfigClient
import com.tiantong.spark.core.ModLog
import org.json.JSONArray
import org.json.JSONObject

internal class SentJournal(
    private val read: (String) -> String?,
    private val store: (String, String?) -> Boolean,
    private val mark: (String, String, List<String>) -> Boolean,
) {
    private val unsaved = mutableMapOf<String, String>()

    fun flush(owner: String, day: String, ids: MutableList<String>): Boolean {
        if (ids.isEmpty()) return true
        if (mark(owner, day, ids.toList())) {
            ids.clear()
            return true
        }
        val raw = JSONObject().put("day", day).put("ids", JSONArray(ids)).toString()
        unsaved[owner] = raw
        if (!runCatching { store(owner, raw) }.getOrDefault(false)) {
            ModLog.w("记账暂存失败，仅在当前进程保留，勿手动重复发送")
        }
        return false
    }

    fun recover(owner: String): Boolean = runCatching {
        val raw = unsaved[owner] ?: read(owner) ?: return true
        val batch = JSONObject(raw)
        val array = batch.getJSONArray("ids")
        val ids = List(array.length()) { array.getString(it) }
        if (!mark(owner, batch.getString("day"), ids)) return false
        if (!store(owner, null)) return false
        unsaved.remove(owner)
        true
    }.getOrDefault(false)

    companion object {
        private var instance: SentJournal? = null

        fun get(context: Context): SentJournal {
            val app = context.applicationContext ?: context
            return instance ?: run {
                val prefs = app.getSharedPreferences("spark_pending_sent", Context.MODE_PRIVATE)
                SentJournal(
                    read = { prefs.getString(it, null) },
                    store = { owner, value -> prefs.edit().putString(owner, value).commit() },
                    mark = { owner, day, ids -> ConfigClient.markSentBatch(app, ids, day, owner) },
                ).also { instance = it }
            }
        }
    }
}
