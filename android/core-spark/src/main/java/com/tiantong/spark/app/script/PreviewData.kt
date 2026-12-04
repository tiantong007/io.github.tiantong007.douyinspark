package com.tiantong.spark.app.script

import com.tiantong.spark.app.config.BuiltinEmojiCatalog
import com.tiantong.spark.app.config.SparkConfig
import org.json.JSONArray
import org.json.JSONObject
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

object PreviewData {
    private val dayFormat = SimpleDateFormat("yyyy-MM-dd", Locale.getDefault())

    fun env(
        config: SparkConfig,
        conversationId: String?,
    ): SparkScriptEngine.SandboxEnv {
        val today = dayFormat.format(Date())
        val selectedIds = config.selectedIds()
        val conversations = JSONArray()

        var templateName = ""
        var parentId = ""
        var parentName = ""

        if (!conversationId.isNullOrBlank()) {
            conversations.put(conversationJson(config, conversationId, today, selectedIds))
            templateName = config.conversationLabel(conversationId)
            parentId = config.conversation(conversationId)?.inheritFrom.orEmpty()
            parentName = config.templateName(parentId).orEmpty()
        }

        val info =
            JSONObject()
                .put("conversations", indexById(conversations))
                .put("templates", templateTable(config))
                .put("macros", macroTable(config))

        val templateInfo =
            JSONObject()
                .put("template", JSONObject().put("id", conversationId.orEmpty()).put("name", templateName))
                .put(
                    "parent",
                    JSONObject().put("id", parentId).put("name", parentName).put("childs", JSONArray()),
                )

        return SparkScriptEngine.SandboxEnv(
            data = config.sandbox.groupBy { it.owner },
            conversations = conversations.toString(),
            mountTargets = "[]",
            templateInfo = templateInfo.toString(),
            macroNames = macroNameMap(config),
            info = info.toString(),
            emojis = emojiPreview(),
            preview = true,
        )
    }

    private fun conversationJson(
        config: SparkConfig,
        id: String,
        today: String,
        selectedIds: Set<String>,
    ): JSONObject {
        val snapshot = config.snapshots.firstOrNull { it.conversationId == id }
        val selected = id in selectedIds
        val sentToday = config.sentDays[id] == today
        val isGroup = snapshot?.isGroup ?: false

        return JSONObject()
            .put("id", id)
            .put("nickname", snapshot?.name.orEmpty())
            .put("name", snapshot?.displayName.orEmpty())
            .put("remark", snapshot?.remark.orEmpty())
            .put("peerUid", snapshot?.peerUid.orEmpty())
            .put("tags", JSONArray())
            .put("days", snapshot?.days ?: 0)
            .put("state", snapshot?.state ?: -1)
            .put("stateText", snapshot?.stateText.orEmpty())
            .put("isGroup", isGroup)
            .put("selected", selected)
            .put("sentToday", sentToday)
            .put("manualSend", true)
            .put("autoSend", autoCandidate(config, id, isGroup, selected) && !sentToday)
            .put("willSend", true)
    }

    private fun autoCandidate(
        config: SparkConfig,
        id: String,
        isGroup: Boolean,
        selected: Boolean,
    ): Boolean =
        when {
            id in config.forcedSkip -> false
            isGroup -> id in config.forcedRenew
            else -> id in config.forcedRenew || selected
        }

    private fun emojiPreview(): String {
        val array = JSONArray()
        for (name in BuiltinEmojiCatalog.names()) {
            array.put(JSONObject().put("name", name).put("static", "").put("animate", ""))
        }
        return array.toString()
    }

    private fun indexById(list: JSONArray): JSONObject {
        val table = JSONObject()
        var i = 0
        while (i < list.length()) {
            val item = list.optJSONObject(i)
            if (item != null) {
                val key = item.optString("id")
                if (key.isNotEmpty()) table.put(key, item)
            }
            i++
        }
        return table
    }

    private fun templateTable(config: SparkConfig): JSONObject {
        val table = JSONObject()
        config.groups.forEach { group ->
            val childs = JSONArray()
            config.conversations
                .filter { it.inheritFrom == group.id }
                .forEach { child ->
                    childs.put(
                        JSONObject()
                            .put("id", child.conversationId)
                            .put("name", config.conversationLabel(child.conversationId)),
                    )
                }
            table.put(
                group.id,
                JSONObject()
                    .put("id", group.id)
                    .put("name", group.name)
                    .put("body", group.body)
                    .put("childs", childs)
                    .put("isBuiltin", false),
            )
        }
        return table
    }

    private fun macroTable(config: SparkConfig): JSONObject {
        val table = JSONObject()
        config.macros.forEach { macro ->
            val templates = JSONArray()
            val conversations = JSONArray()
            (macro.appliesTo + macro.templateOnly).forEach { target ->
                if (target.contains(":")) conversations.put(target) else templates.put(target)
            }
            table.put(
                macro.id,
                JSONObject()
                    .put("id", macro.id)
                    .put("name", macro.name)
                    .put("body", macro.body)
                    .put("templates", templates)
                    .put("conversations", conversations),
            )
        }
        return table
    }

    private fun macroNameMap(config: SparkConfig): String {
        val map = JSONObject()
        config.macros.forEach { macro -> map.put(macro.id, macro.name) }
        return map.toString()
    }
}
