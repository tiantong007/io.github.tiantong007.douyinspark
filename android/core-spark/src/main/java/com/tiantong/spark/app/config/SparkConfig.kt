package com.tiantong.spark.app.config

import com.tiantong.spark.app.config.model.ConversationSnapshot
import com.tiantong.spark.app.config.model.ConversationTemplate
import com.tiantong.spark.app.config.model.MacroScript
import com.tiantong.spark.app.config.model.SandboxVar
import com.tiantong.spark.app.config.model.TemplateGroup
import com.tiantong.spark.app.config.model.TemplateSource
import com.tiantong.spark.app.config.model.TemplateVar
import com.tiantong.spark.app.config.model.UserFunction
import org.json.JSONObject
import java.util.Calendar

data class RenewRules(

    val enabled: Boolean = true,

    val renewState2: Boolean = true,

    val renewState3: Boolean = true,

    val renewCanLight: Boolean = false,

    val minDays: Int = 0,

    val maxDays: Int = 0,

    val skipGroups: Boolean = false,

    val dailyCap: Int = 50,

    val windowStart: Int = -1,

    val windowEnd: Int = -1,

    val sendGapMinSec: Int = 0,

    val sendGapMaxSec: Int = 0,

    val maxConsecutiveFailures: Int = 2,

    val sendTimeoutSec: Int = 15,
) {

    fun inWindow(minuteOfDay: Int): Boolean {
        if (windowStart < 0 || windowEnd < 0) return true
        if (windowStart == windowEnd) return true
        return if (windowStart < windowEnd) {
            minuteOfDay in windowStart until windowEnd
        } else {
            minuteOfDay >= windowStart || minuteOfDay < windowEnd
        }
    }

    fun dayAllowed(days: Int): Boolean {
        if (minDays > 0 && days < minDays) return false
        if (maxDays > 0 && days > maxDays) return false
        return true
    }
}

data class SparkConfig(

    val version: Int = 3,
    val enabled: Boolean = false,
    val groups: List<TemplateGroup> = emptyList(),
    val conversations: List<ConversationTemplate> = emptyList(),
    val sentDays: Map<String, String> = emptyMap(),
    val snapshots: List<ConversationSnapshot> = emptyList(),

    val forcedRenew: Set<String> = emptySet(),

    val forcedSkip: Set<String> = emptySet(),

    val renewRules: RenewRules = RenewRules(),

    val macros: List<MacroScript> = emptyList(),

    val functions: List<UserFunction> = emptyList(),

    val sandbox: List<SandboxVar> = emptyList(),

    val hostNote: String = "",
    val hostNoteAt: Long = 0L,

    val hostAliveAt: Long = 0L,

    val wakeLog: String = "",

    val guideDismissed: Boolean = false,

    val guideSearched: Boolean = false,

    val guideShared: Boolean = false,

    val alarmHour: Int = -1,

    val alarmMinute: Int = 0,

    val alarmAsked: Boolean = false,

    val checkAtAlarmOnly: Boolean = true,

    val checkWindowMinutes: Int = 10,

    val launchMode: String = "auto",

    val afterRunAction: String = "restore",

    val muteDuringRun: Boolean = true,

    val retryEnabled: Boolean = false,

    val retryStartHour: Int = 22,
    val retryStartMinute: Int = 0,

    val retryRepeatCount: Int = 1,

    val retryIntervalMin: Int = 15,

    val retryMaxRounds: Int = 3,

    val retryRound: Int = 0,

    val retryPending: Boolean = false,

    val retryDay: String = "",
) {
    fun group(id: String?): TemplateGroup? = groups.firstOrNull { it.id == id }

    fun conversation(id: String): ConversationTemplate? = conversations.firstOrNull { it.conversationId == id }

    fun snapshot(id: String): ConversationSnapshot? = snapshots.firstOrNull { it.conversationId == id }

    fun inheritLabel(inheritFrom: String?): String =
        when {
            inheritFrom == null -> "未写文案"
            inheritFrom == BUILTIN_BLANK -> "空白模板"
            else -> templateName(inheritFrom) ?: "已删除的模板"
        }

    fun inheritKey(conversationId: String): String? = conversation(conversationId)?.inheritFrom

    fun ruleEligible(snapshot: ConversationSnapshot): Boolean {
        if (!renewRules.enabled) return snapshot.hasSpark
        if (snapshot.isGroup && renewRules.skipGroups) return false
        val byState =
            when {
                snapshot.state == 1 -> true
                snapshot.state == 2 -> renewRules.renewState2
                snapshot.state == 3 -> renewRules.renewState3
                snapshot.stateText == "可点亮" -> renewRules.renewCanLight
                else -> snapshot.hasSpark
            }
        if (!byState) return false
        return snapshot.days <= 0 || renewRules.dayAllowed(snapshot.days)
    }

    fun needsRenewal(snapshot: ConversationSnapshot): Boolean =
        when (snapshot.conversationId) {
            in forcedRenew -> true
            in forcedSkip -> false
            else -> {
                if (!renewRules.enabled) {
                    snapshot.hasSpark && snapshot.needsRenewal
                } else {
                    val byState =
                        when {
                            snapshot.state == 2 -> renewRules.renewState2
                            snapshot.state == 3 -> renewRules.renewState3
                            snapshot.stateText == "可点亮" -> renewRules.renewCanLight
                            else -> snapshot.hasSpark && snapshot.needsRenewal
                        }
                    byState &&
                        !(snapshot.isGroup && renewRules.skipGroups) &&
                        (snapshot.days <= 0 || renewRules.dayAllowed(snapshot.days))
                }
            }
        }

    fun ruleAllowsSpark(spark: JSONObject?, isGroup: Boolean): Boolean {
        val hasSpark = spark?.optBoolean("hasSpark") == true
        if (!renewRules.enabled) return hasSpark && spark?.optBoolean("needsRenewal") == true
        if (isGroup && renewRules.skipGroups) return false
        val state = spark?.optInt("state", -1) ?: -1
        val stateText = spark?.optString("stateText") ?: ""
        val days = spark?.optInt("days") ?: 0
        val byState =
            when {
                state == 2 -> renewRules.renewState2
                state == 3 -> renewRules.renewState3
                stateText == "可点亮" -> renewRules.renewCanLight
                else -> hasSpark && spark?.optBoolean("needsRenewal") == true
            }
        if (!byState) return false
        return days <= 0 || renewRules.dayAllowed(days)
    }

    fun inSendWindow(): Boolean {
        val cal = Calendar.getInstance()
        return renewRules.inWindow(cal.get(Calendar.HOUR_OF_DAY) * 60 + cal.get(Calendar.MINUTE))
    }

    fun mergeSnapshots(
        fresh: List<ConversationSnapshot>,
        now: Long,
    ): SparkConfig {
        val previous = snapshots.associateBy { it.conversationId }
        val merged =
            fresh.map { item ->
                val old = previous[item.conversationId] ?: return@map item

                item.copy(
                    name = item.name.ifBlank { old.name },
                    remark = item.remark.ifBlank { old.remark },
                    avatar = item.avatar.ifBlank { old.avatar },
                    peerUid = item.peerUid.ifBlank { old.peerUid },
                )
            }
        val seen = fresh.map { it.conversationId }.toSet()
        val kept = mutableListOf<ConversationSnapshot>()
        snapshots.forEach { old ->
            if (old.conversationId in seen) return@forEach
            if (now - old.updatedAt <= SNAPSHOT_GRACE_MS) kept += old.copy(missCount = old.missCount + 1)
        }

        return copy(snapshots = merged + kept)
    }

    fun templateVarsFor(conversationId: String): List<TemplateVar> {
        val own = conversation(conversationId)
        return mergeVars(varsAlong(own?.inheritFrom), own?.variables.orEmpty())
    }

    fun templateVarsForGroup(groupId: String): List<TemplateVar> = varsAlong(groupId)

    private fun varsAlong(startId: String?): List<TemplateVar> {
        val merged = LinkedHashMap<String, TemplateVar>()
        var cursor = startId
        var guard = 0
        while (cursor != null && guard++ < 32) {
            val current = group(cursor) ?: break
            current.variables.forEach { variable ->
                if (variable.name.isNotBlank() && variable.name !in merged) merged[variable.name] = variable
            }
            cursor = conversation(cursor)?.inheritFrom
        }
        return merged.values.toList()
    }

    fun membersOf(templateId: String): List<ConversationTemplate> = conversations.filter { it.inheritFrom == templateId }

    fun templateName(id: String?): String? =
        when {
            id == null -> null
            id.startsWith(BUILTIN_PREFIX) -> BuiltinTemplates.byId(id.removePrefix(BUILTIN_PREFIX))?.name
            group(id) != null -> group(id)?.name
            conversation(id) != null -> conversationLabel(id) + " 的模板"
            else -> null
        }

    fun templateBody(id: String?): String =
        when {
            id == null -> ""
            id.startsWith(BUILTIN_PREFIX) -> BuiltinTemplates.byId(id.removePrefix(BUILTIN_PREFIX))?.body.orEmpty()
            group(id) != null -> group(id)?.body.orEmpty()
            else -> conversation(id)?.body.orEmpty()
        }

    fun conversationLabel(conversationId: String): String =
        snapshots.firstOrNull { it.conversationId == conversationId }?.displayName?.takeIf { it.isNotBlank() }
            ?: conversationId

    fun sources(excludeConversationId: String? = null): List<TemplateSource> =
        BuiltinTemplates.ALL
            .map { TemplateSource(BUILTIN_PREFIX + it.id, "内置：" + it.name, it.body) } +
            groups.map { TemplateSource(it.id, "模板：" + it.name.ifBlank { "(未命名)" }, it.body) } +
            conversations
                .filter { it.conversationId != excludeConversationId && it.body.isNotBlank() }
                .flatMap { child ->
                    val label = conversationLabel(child.conversationId)
                    val parent = child.inheritFrom
                    val parentLabel = templateName(parent)?.let { "挂在 $it、复制它的内容" } ?: "空白模板"
                    listOf(
                        TemplateSource(parent, "派生：$label（$parentLabel）", child.body),
                        TemplateSource(null, "克隆：$label（复制内容，之后跟空白模板）", child.body),
                    )
                }

    fun macrosFor(targetIds: Collection<String>): List<MacroScript> =
        macros.filter { macro -> macro.appliesTo.any { it in targetIds } }

    fun macrosForTemplate(templateId: String): List<MacroScript> =
        macros.filter { macro -> templateId in macro.appliesTo || templateId in macro.templateOnly }

    fun composeProgram(
        body: String,
        macros: List<MacroScript> = emptyList(),
    ): String =
        buildString {
            val prelude = functionsPrelude()
            if (prelude.isNotEmpty()) append(prelude).append('\n')
            append(body)
            macros.filter { it.body.isNotBlank() }.forEach { macro ->
                append('\n').append(RESULT_NORMALIZE).append('\n')

                append(SANDBOX_OWNER_CALL).append(MACRO_OWNER_PREFIX).append(macro.id).append("\");\n")
                append("// 宏：").append(macro.name).append('\n').append(macro.body)
            }
        }

    private val SANDBOX_OWNER_CALL: String = "__sandboxOwner(\""

    private val MACRO_OWNER_PREFIX: String = "macro:"

    fun functionsPrelude(): String =
        functions
            .filter { it.name.isNotBlank() && it.body.isNotBlank() }
            .joinToString("\n") { fn ->
                val declaration = fn.declaration()
                "$declaration\nctx.functions.${fn.name} = ${fn.name};"
            }

    fun selectedIds(): Set<String> =
        snapshots.filter { !it.isHidden && needsRenewal(it) }.map { it.conversationId }.toSet()

    fun pruneTemplates(now: Long): SparkConfig {
        val selected = selectedIds()
        val dropped = mutableSetOf<String>()
        var changed = false
        val kept =
            conversations.mapNotNull { template ->
                val id = template.conversationId
                if (id in selected) {
                    if (template.selectedAt == now) {
                        template
                    } else {
                        changed = true
                        template.copy(selectedAt = now)
                    }
                } else {
                    val lastSelected = template.selectedAt
                    if (lastSelected == 0L || now - lastSelected > TEMPLATE_GRACE_MS) {
                        changed = true
                        dropped += id
                        null
                    } else {
                        template
                    }
                }
            }
        if (!changed) return this

        val keptIds = kept.map { it.conversationId }.toSet()
        val keptDays = sentDays.filterKeys { it in selected || it in keptIds }
        return copy(conversations = kept, sentDays = keptDays)
    }

    companion object {

        const val TEMPLATE_GRACE_MS = 30L * 24 * 60 * 60 * 1000

        const val SNAPSHOT_GRACE_MS = 30L * 24 * 60 * 60 * 1000

        const val HIDDEN_AFTER_MISSES = 5

        const val BUILTIN_PREFIX = "builtin:"

        const val BUILTIN_BLANK = BUILTIN_PREFIX + "blank"

        fun mergeVars(
            parent: List<TemplateVar>,
            child: List<TemplateVar>,
        ): List<TemplateVar> {
            val merged = LinkedHashMap<String, TemplateVar>()
            parent.filter { it.name.isNotBlank() }.forEach { merged[it.name] = it }
            child.filter { it.name.isNotBlank() }.forEach { variable ->
                if (variable.expr.isBlank() && variable.name in merged) return@forEach
                merged.remove(variable.name)
                merged[variable.name] = variable
            }
            return merged.values.toList()
        }

        private const val RESULT_NORMALIZE = "__sparkSyncResult();"
    }
}
