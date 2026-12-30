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

    val renewState2: Boolean = true,

    val renewState3: Boolean = true,

    val minDays: Int = 0,

    val state3MinDays: Int = 0,

    val skipGroups: Boolean = false,

    val windowStart: Int = 0,

    val windowEnd: Int = 0,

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

    fun allows(state: Int, days: Int, isGroup: Boolean, includeLit: Boolean = false): Boolean {
        if (isGroup && skipGroups) return false
        val enabled = when (state) {
            1 -> includeLit
            2 -> renewState2
            3 -> renewState3
            else -> false
        }
        return enabled && dayAllowed(days, state)
    }

    fun dayAllowed(days: Int, state: Int): Boolean {
        val floor = maxOf(minDays, if (state == 3) state3MinDays else 0)
        if (floor > 0 && days > 0 && days < floor) return false
        return true
    }

    val isDefault: Boolean
        get() = renewState2 && renewState3 && !skipGroups &&
            minDays <= 0 && state3MinDays <= 0 && windowStart <= 0 && windowEnd <= 0 &&
            sendGapMinSec <= 0 && sendGapMaxSec <= 0 &&
            maxConsecutiveFailures == 2 && sendTimeoutSec == 15
}

data class SparkConfig(

    val version: Int = 4,
    val enabled: Boolean = true,
    val mcpEnabled: Boolean = true,
    val groups: List<TemplateGroup> = emptyList(),
    val conversations: List<ConversationTemplate> = emptyList(),
    val sentDays: Map<String, String> = emptyMap(),
    val snapshots: List<ConversationSnapshot> = emptyList(),
    val roster: RosterStatus = RosterStatus(),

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

    val checkAtAlarmOnly: Boolean = false,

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

    val relationSnapshotEnabled: Boolean = false,

    val relationCollectRequested: Boolean = false,

    val mediaCaptureRequested: Boolean = false,
    val lastAutoDay: String = "",
    val lastAutoRunAt: Long = 0L,

    val petDailyPlan: PetDailyPlan = PetDailyPlan(),
    val petBonus: PetBonusPlan = PetBonusPlan(),
    val petDailyDate: String = "",
    val petDailyResult: String = "",
    val petStateJson: String = "",
    val petLastResult: String = "",
    val petRuns: List<PetRunRecord> = emptyList(),
) {
    private val conversationIndex by lazy { conversations.associateBy { it.conversationId } }
    private val snapshotIndex by lazy { snapshots.associateBy { it.conversationId } }

    fun group(id: String?): TemplateGroup? = groups.firstOrNull { it.id == id }

    fun conversation(id: String): ConversationTemplate? = conversationIndex[id]

    fun snapshot(id: String): ConversationSnapshot? = snapshotIndex[id]

    fun inheritLabel(inheritFrom: String?): String =
        when {
            inheritFrom == null -> "未写文案"
            inheritFrom == BUILTIN_BLANK -> "空白模板"
            else -> templateName(inheritFrom) ?: "已删除的模板"
        }

    fun inheritKey(conversationId: String): String? = conversation(conversationId)?.inheritFrom

    private val macroTargets by lazy { macros.flatMapTo(HashSet<String>()) { it.appliesTo } }

    fun hasScript(id: String): Boolean {
        val own = conversation(id)
        return !own?.body.isNullOrBlank() || id in macroTargets || own?.inheritFrom?.let { it in macroTargets } == true
    }

    val reviewIds: Set<String> by lazy {
        val ids = snapshots.filter { !it.isHidden && it.hasSpark && !it.confirmed }
            .mapTo(linkedSetOf()) { it.conversationId }
        forcedRenew.filterTo(ids) { it !in forcedSkip && snapshot(it)?.confirmed != true }
        ids
    }

    fun ruleEligible(snapshot: ConversationSnapshot): Boolean =
        snapshot.currentSpark && renewRules.allows(snapshot.state, snapshot.days, snapshot.isGroup, includeLit = true)

    fun needsRenewal(snapshot: ConversationSnapshot): Boolean =
        snapshot.confirmed && when (snapshot.conversationId) {
            in forcedSkip -> false
            in forcedRenew -> true
            else -> snapshot.hasSpark && renewRules.allows(snapshot.state, snapshot.days, snapshot.isGroup)
        }

    fun canAutoSend(row: JSONObject, retry: Boolean): Boolean {
        val id = row.optString("conversationId")
        if (id.isBlank() || id in forcedSkip || !row.optBoolean("sparkKnown")) return false
        val spark = row.optJSONObject("spark") ?: return false
        if (spark.optBoolean("absent")) {
            val saved = snapshot(id) ?: return false
            if (!saved.confirmed || saved.hasSpark) return false
        }
        if (retry && spark.optInt("state", -1) !in 2..3) return false
        return id in forcedRenew || ruleAllowsSpark(spark, row.optBoolean("isGroup"))
    }

    fun ruleAllowsSpark(spark: JSONObject?, isGroup: Boolean): Boolean =
        renewRules.allows(spark?.optInt("state", -1) ?: -1, spark?.optInt("days") ?: 0, isGroup)

    fun inSendWindow(): Boolean {
        val cal = Calendar.getInstance()
        return renewRules.inWindow(cal.get(Calendar.HOUR_OF_DAY) * 60 + cal.get(Calendar.MINUTE))
    }

    fun mergeSnapshots(
        fresh: List<ConversationSnapshot>,
        now: Long,
        total: Int = fresh.size,
        stable: Boolean = true,
    ): SparkConfig = RosterPolicy.merge(this, fresh, now, total, stable)

    fun templateVarsFor(conversationId: String): List<TemplateVar> {
        val own = conversation(conversationId)
        return mergeVars(varsAlong(own?.inheritFrom), own?.variables.orEmpty())
    }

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

    fun conversationLabel(conversationId: String): String =
        snapshot(conversationId)?.displayName?.takeIf { it.isNotBlank() }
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

    private val SANDBOX_OWNER_CALL: String = "__rtChooseOwner(\""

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
        val protectedIds = snapshots.filter { !it.confirmed }.mapTo(mutableSetOf()) { it.conversationId } +
            forcedRenew + forcedSkip
        val dropped = mutableSetOf<String>()
        var changed = false
        val kept =
            conversations.mapNotNull { template ->
                val id = template.conversationId
                if (id in protectedIds) return@mapNotNull template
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
        val keptDays = sentDays.filterKeys { it in selected || it in keptIds || it in protectedIds }
        return copy(conversations = kept, sentDays = keptDays)
    }

    companion object {

        const val TEMPLATE_GRACE_MS = 30L * 24 * 60 * 60 * 1000

        const val SNAPSHOT_GRACE_MS = 30L * 24 * 60 * 60 * 1000

        const val HIDDEN_AFTER_MISSES = 5
        const val MISS_INTERVAL_MS = 30L * 60 * 1000
        const val HIDE_DELAY_MS = 24L * 60 * 60 * 1000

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

        private const val RESULT_NORMALIZE = "__rtSyncResult();"
    }
}
