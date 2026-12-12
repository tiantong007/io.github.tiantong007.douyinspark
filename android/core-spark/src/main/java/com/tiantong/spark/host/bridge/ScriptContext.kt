package com.tiantong.spark.host.bridge

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.os.Build
import android.widget.Toast
import com.tiantong.spark.core.HostRuntime
import com.tiantong.spark.core.ModLog
import com.tiantong.spark.host.account.AccountBridge
import com.tiantong.spark.app.config.BuiltinTemplates
import com.tiantong.spark.app.config.model.ConversationSnapshot
import com.tiantong.spark.app.config.SparkConfig
import com.tiantong.spark.app.config.ConfigClient
import com.tiantong.spark.host.im.AvatarCache
import com.tiantong.spark.host.im.EmojiImageCache
import com.tiantong.spark.app.provider.ConfigContract
import com.tiantong.spark.app.script.EmptyResultException
import com.tiantong.spark.app.script.SparkScriptEngine
import com.tiantong.spark.host.im.ImBridge
import com.tiantong.spark.app.config.BuiltinEmojiCatalog
import com.tiantong.spark.host.im.HostEmojiCatalog
import com.tiantong.spark.host.im.ImMsgBridge
import org.json.JSONArray
import org.json.JSONObject
import org.mozilla.javascript.Function
import java.text.SimpleDateFormat
import java.util.Calendar
import java.util.Date
import java.util.Locale
import java.util.concurrent.atomic.AtomicBoolean
import com.tiantong.spark.app.config.model.SandboxVar
import com.tiantong.spark.app.script.TemplateVarPrelude
import com.tiantong.spark.core.DouToastHelper

fun scriptFor(
    config: SparkConfig,
    conversationId: String,
): String {
    val body = config.conversation(conversationId)?.body?.trim().orEmpty()
    val macros = config.macrosFor(listOf(conversationId) + listOfNotNull(config.conversation(conversationId)?.inheritFrom))
    if (body.isEmpty() && macros.isEmpty()) return ""
    return config.composeProgram(body, macros)
}

internal fun sandboxEnv(
    context: Context,
    config: SparkConfig,
    conversationId: String,
    conversations: org.json.JSONArray,
    only: Set<String> = emptySet(),
    ignoreSentToday: Boolean = false,
): SparkScriptEngine.SandboxEnv =
    SparkScriptEngine.SandboxEnv(
        data = config.sandbox.groupBy { it.owner },
        conversations = conversationsJson(config, conversations, only, ignoreSentToday),
        mountTargets = mountTargetsJson(config, conversationId),
        templateInfo = templateInfoJson(config, conversationId),
        macroNames = macroNamesJson(config),
        info = infoJson(config, conversations, only, ignoreSentToday),

        emojis = HostEmojiCatalog.json(context),
        preview = false,
    )

internal fun macroNamesJson(config: SparkConfig): String {
    val names = JSONObject()
    config.macros.forEach { macro -> names.put(macro.id, macro.name) }
    return names.toString()
}

internal class SendFlags(

    val auto: Boolean,

    val manual: Boolean,

    val will: Boolean,
)

internal fun sendFlags(
    config: SparkConfig,
    id: String,
    isGroup: Boolean,
    spark: JSONObject?,
    sentToday: Boolean,
    only: Set<String>,
    ignoreSentToday: Boolean,
): SendFlags {
    val forced = id in config.forcedRenew
    val candidate =
        when {
            id in config.forcedSkip -> false
            forced -> true
            isGroup && config.renewRules.skipGroups -> false
            else -> config.ruleAllowsSpark(spark, isGroup)
        }
    val auto = candidate && !sentToday && config.inSendWindow()
    val manual = if (only.isNotEmpty()) id in only else candidate
    val manualRound = only.isNotEmpty() || ignoreSentToday
    val will = if (manualRound) manual && (ignoreSentToday || !sentToday) else auto
    return SendFlags(auto, manual, will)
}

internal fun conversationsJson(
    config: SparkConfig,
    conversations: org.json.JSONArray,
    only: Set<String> = emptySet(),
    ignoreSentToday: Boolean = false,
): String {
    val array = org.json.JSONArray()
    val today = dayKey(Date())
    val selectedIds = config.selectedIds()
    for (index in 0 until conversations.length()) {
        val item = conversations.optJSONObject(index) ?: continue
        val spark = item.optJSONObject("spark")
        val id = item.optString("conversationId")
        val isGroup = item.optBoolean("isGroup")
        val selected = id in selectedIds
        val sentToday = config.sentDays[id] == today
        val flags = sendFlags(config, id, isGroup, spark, sentToday, only, ignoreSentToday)
        array.put(
            JSONObject()
                .put("id", id)
                .put("nickname", item.optString("name"))
                .put("name", displayName(item))
                .put("remark", item.optString("remarkName"))
                .put("peerUid", item.optString("peerUid"))

                .put("tags", JSONArray())
                .put("days", spark?.optInt("days") ?: 0)
                .put("state", spark?.optInt("state", -1) ?: -1)
                .put("stateText", spark?.optString("stateText") ?: "")
                .put("isGroup", isGroup)
                .put("selected", selected)
                .put("sentToday", sentToday)
                .put("manualSend", flags.manual)
                .put("autoSend", flags.auto)
                .put("willSend", flags.will),
        )
    }
    return array.toString()
}

internal fun mountTargetsJson(
    config: SparkConfig,
    conversationId: String,
): String {
    val targets = mutableSetOf<String>()
    val template = config.conversation(conversationId)
    config.macrosFor(listOf(conversationId) + listOfNotNull(template?.inheritFrom)).forEach { macro ->
        targets += macro.appliesTo
        targets += macro.templateOnly
    }
    return org.json.JSONArray(targets.toList()).toString()
}

internal fun infoJson(
    config: SparkConfig,
    conversations: org.json.JSONArray,
    only: Set<String> = emptySet(),
    ignoreSentToday: Boolean = false,
): String {
    val convs = JSONObject()
    val today = dayKey(Date())
    val selectedIds = config.selectedIds()
    for (index in 0 until conversations.length()) {
        val item = conversations.optJSONObject(index) ?: continue
        val id = item.optString("conversationId")
        if (id.isEmpty()) continue
        val spark = item.optJSONObject("spark")
        val isGroup = item.optBoolean("isGroup")
        val sentToday = config.sentDays[id] == today
        val flags = sendFlags(config, id, isGroup, spark, sentToday, only, ignoreSentToday)
        val own = config.conversation(id)
        val parentId = own?.inheritFrom.orEmpty()
        val parentGroup = config.group(parentId)
        val parentBody =
            when {
                parentGroup != null -> parentGroup.body
                parentId == SparkConfig.BUILTIN_BLANK -> ""
                else -> BuiltinTemplates.byId(parentId.removePrefix("builtin:"))?.body.orEmpty()
            }
        val macroList = org.json.JSONArray()
        config.macrosFor(listOf(id) + listOfNotNull(parentId.takeIf { it.isNotEmpty() })).forEach { macro ->
            macroList.put(JSONObject().put("id", macro.id).put("name", macro.name))
        }
        convs.put(
            id,
            JSONObject()
                .put("id", id)
                .put("nickname", item.optString("name"))
                .put("name", displayName(item))
                .put("remark", item.optString("remarkName"))
                .put("peerUid", item.optString("peerUid"))

                .put("tags", JSONArray())
                .put("days", spark?.optInt("days") ?: 0)
                .put("state", spark?.optInt("state", -1) ?: -1)
                .put("stateText", spark?.optString("stateText") ?: "")
                .put("isGroup", item.optBoolean("isGroup"))
                .put("selected", id in selectedIds)
                .put("sentToday", sentToday)
                .put("manualSend", flags.manual)
                .put("autoSend", flags.auto)
                .put("willSend", flags.will)
                .put("template", JSONObject().put("id", id).put("name", config.conversationLabel(id)).put("body", own?.body.orEmpty()))
                .put(
                    "parent",
                    JSONObject()
                        .put("id", parentId)
                        .put("name", templateNameOf(config, id))
                        .put("body", parentBody),
                )
                .put("macros", macroList),
        )
    }
    val templates = JSONObject()
    config.groups.forEach { group ->
        val childs = org.json.JSONArray()
        config.conversations.filter { it.inheritFrom == group.id }.forEach { child ->
            childs.put(JSONObject().put("id", child.conversationId).put("name", config.conversationLabel(child.conversationId)))
        }
        templates.put(
            group.id,
            JSONObject()
                .put("id", group.id)
                .put("name", group.name)
                .put("body", group.body)
                .put("childs", childs)
                .put("isBuiltin", false),
        )
    }
    val macros = JSONObject()
    config.macros.forEach { macro ->
        val templ = org.json.JSONArray()
        val conv = org.json.JSONArray()
        (macro.appliesTo + macro.templateOnly).forEach { target ->
            if (target.contains(":")) conv.put(target) else templ.put(target)
        }
        macros.put(
            macro.id,
            JSONObject()
                .put("id", macro.id)
                .put("name", macro.name)
                .put("body", macro.body)
                .put("templates", templ)
                .put("conversations", conv),
        )
    }
    return JSONObject()
        .put("conversations", convs)
        .put("templates", templates)
        .put("macros", macros)
        .toString()
}

internal fun templateInfoJson(
    config: SparkConfig,
    conversationId: String,
): String {
    val template = config.conversation(conversationId)
    val parentId = template?.inheritFrom.orEmpty()
    val childs = org.json.JSONArray()
    config.conversations.filter { it.inheritFrom == parentId }.forEach { child ->
        childs.put(JSONObject().put("id", child.conversationId).put("name", config.conversationLabel(child.conversationId)))
    }
    val parent =
        JSONObject()
            .put("id", parentId)
            .put("name", templateNameOf(config, conversationId))
            .put("childs", childs)
    val current =
        JSONObject()
            .put("id", conversationId)
            .put("name", config.conversationLabel(conversationId))
    return JSONObject()
        .put("template", current)
        .put("parent", parent)
        .toString()
}

internal fun templateNameOf(
    config: SparkConfig,
    conversationId: String,
): String {
    val parent = config.conversation(conversationId)?.inheritFrom?.let { config.templateName(it) }
    return parent ?: BuiltinTemplates.BLANK.name
}

internal fun parentTemplateNameOf(
    config: SparkConfig,
    conversationId: String,
): String = config.conversation(conversationId)?.inheritFrom?.let { config.templateName(it) }?.let { "" } ?: ""

internal fun applyScriptMutations(
    context: Context,
    config: SparkConfig,
    writes: List<com.tiantong.spark.app.config.model.SandboxVar>,
    deletes: List<Pair<String, String>>,
    macroOps: List<SparkScriptEngine.MacroOp>,
) {
    if (writes.isEmpty() && deletes.isEmpty() && macroOps.isEmpty()) return

    val latest = ConfigClient.read(context) ?: config
    val sandbox = latest.sandbox.toMutableList()
    writes.forEach { write ->
        val index = sandbox.indexOfFirst { it.owner == write.owner && it.key == write.key }
        if (index >= 0) sandbox[index] = write else sandbox += write
    }
    deletes.forEach { (owner, key) -> sandbox.removeAll { it.owner == owner && it.key == key } }
    var macros = latest.macros
    macroOps.forEach { op ->
        val targets = if (op.kind == "unmountAll") macros.indices.toList() else listOfNotNull(macros.indexOfFirst { it.id == op.name }.takeIf { it >= 0 })
        targets.forEach { index ->
            val macro = macros[index]
            val applies = macro.appliesTo.toMutableSet()
            val only = macro.templateOnly.toMutableSet()

            val isTemplate = op.targetId.isNotBlank() && !op.targetId.contains(":")
            when (op.kind) {
                "mount" -> if (isTemplate && !op.inherit) {
                    applies -= op.targetId
                    only += op.targetId
                } else {
                    only -= op.targetId
                    applies += op.targetId
                }
                else -> {
                    applies -= op.targetId
                    only -= op.targetId
                }
            }
            macros = macros.toMutableList().also { it[index] = macro.copy(appliesTo = applies, templateOnly = only) }
        }
    }
    if (macroOps.isNotEmpty()) {
        ModLog.i("宏挂载变更：" + macroOps.joinToString { it.kind + "/" + it.name.take(8) + "/" + it.targetId.take(12) })
    }
    val updated = latest.copy(sandbox = sandbox, macros = macros)
    if (!ConfigClient.write(context, updated)) {
        ModLog.w("脚本沙盒 / 宏挂载写入失败")
    }
}

internal fun fireResultCallbacks(
    callbacks: List<Function>,
    conversationId: String,
    result: String,
    reason: String,
    pendingSandbox: MutableList<SandboxVar>,
    pendingSandboxDeletes: MutableList<Pair<String, String>>,
    macroOps: MutableList<SparkScriptEngine.MacroOp>,
    segmentsJson: String = "",
) {
    if (callbacks.isEmpty()) return
    val extra =
        runCatching { SparkScriptEngine.notifySendResult(callbacks, conversationId, result, reason, segmentsJson) }
            .getOrNull() ?: return
    pendingSandbox.addAll(extra.sandboxWrites)
    pendingSandboxDeletes.addAll(extra.sandboxDeletes.map { it.owner to it.key })
    macroOps += extra.macroOps.map { op -> if (op.targetId.isBlank()) op.copy(targetId = conversationId) else op }
}

internal fun emojiContentFor(context: Context, name: String): String? {
    val trimmed = name.trim()
    if (trimmed.isBlank()) return null
    val item = HostEmojiCatalog.items(context).firstOrNull { it.name == trimmed }
    if (item != null) {
        val dynamic = BuiltinEmojiCatalog.contentWithUrl(trimmed, item.staticUrl)
        if (dynamic != null) return dynamic
    }
    return BuiltinEmojiCatalog.content(trimmed)
}

internal fun buildVariables(
    conversation: JSONObject,
    spark: JSONObject?,
): Map<String, Any?> {
    val now = Date()
    val nickname = conversation.optString("name")
    val remark = conversation.optString("remarkName")
    return mapOf(
        "date" to dayKey(now),
        "time" to hhmm(now),
        "weekday" to weekday(now),
        "timestamp" to now.time,
        "nickname" to nickname,
        "remark" to remark,
        "name" to remark.ifBlank { nickname },
        "days" to (spark?.optInt("days") ?: 0),
        "state" to (spark?.optInt("state", -1) ?: -1),
        "stateText" to (spark?.optString("stateText") ?: ""),
        "peerUid" to conversation.optString("peerUid"),
        "id" to conversation.optString("conversationId"),
        "conversationId" to conversation.optString("conversationId"),
    )
}

internal fun displayName(conversation: JSONObject): String {
    val remark = conversation.optString("remarkName")
    val name = remark.ifBlank { conversation.optString("name") }
    if (name.isNotBlank()) return name
    return conversation.optString("peerUid").ifBlank { conversation.optString("conversationId") }.takeLast(6)
}

internal fun weekday(date: Date): String {
    val calendar = Calendar.getInstance().apply { time = date }
    return when (calendar.get(Calendar.DAY_OF_WEEK)) {
        Calendar.MONDAY -> "星期一"
        Calendar.TUESDAY -> "星期二"
        Calendar.WEDNESDAY -> "星期三"
        Calendar.THURSDAY -> "星期四"
        Calendar.FRIDAY -> "星期五"
        Calendar.SATURDAY -> "星期六"
        else -> "星期日"
    }
}
