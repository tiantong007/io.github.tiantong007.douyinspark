package com.tiantong.spark.app.ui.v2.state

import com.tiantong.spark.core.TimeFmt
import android.content.Context
import com.tiantong.spark.app.config.ConfigStore
import com.tiantong.spark.app.config.SparkConfig
import com.tiantong.spark.app.config.model.ConversationSnapshot

class AppState(context: Context) {

    private val app = context.applicationContext

    var config: SparkConfig = SparkConfig()
        private set

    var rosterMessage: String? = null
    var selectedTemplate: String? = null
    var expandedId: String? = null
    var batch = false
        set(value) {
            if (value) expandedId = null
            field = value
        }
    var sparkGroup = SparkGroup.FIRE
        set(value) {
            if (field != value) { clearPick(); expandedId = null }
            field = value
        }
    var rosterFilter = RosterFilter.ALL
        set(value) {
            if (field != value) { clearPick(); expandedId = null }
            field = value
        }
    var query: String = ""
        set(value) {
            if (field != value.trim()) clearPick()
            field = value.trim()
        }

    fun openRoster(group: SparkGroup = SparkGroup.FIRE, filter: RosterFilter = RosterFilter.ALL) {
        clearPick()
        sparkGroup = group
        rosterFilter = filter
        query = ""
        batch = false
        expandedId = null
        gsecPerson = false
        gsecGroup = false
    }

    var gsecGroup: Boolean = false
    var gsecPerson: Boolean = false

    val picked: MutableSet<String> = linkedSetOf()

    fun reload() {
        val latest = ConfigStore.load(app)
        if (latest.roster.owner != config.roster.owner) openRoster()
        config = latest
        val alive = visible().map { it.conversationId }.toSet()
        picked.retainAll { it in alive }
    }

    fun update(block: (SparkConfig) -> SparkConfig): Boolean {
        val owner = config.roster.owner
        val next = runCatching {
            ConfigStore.update(app) {
                check(it.roster.owner == owner)
                block(it)
            }
        }.getOrNull() ?: return false
        config = next
        return true
    }

    fun today(): String = TimeFmt.fmt("yyyy-MM-dd")

    fun sentToday(id: String): Boolean = config.sentDays[id] == today()

    fun visible(): List<ConversationSnapshot> = config.snapshots.filter { !it.isHidden }

    fun pending(): List<ConversationSnapshot> =
        sortedRows(visible().filter(::isPending))

    fun needsRenew(snapshot: ConversationSnapshot): Boolean = config.needsRenewal(snapshot)

    private fun isLit(row: ConversationSnapshot) = row.currentSpark && row.state == 1

    private fun isWaiting(row: ConversationSnapshot) =
        row.currentSpark && (row.state == 2 || row.state == 3) && sentToday(row.conversationId)

    private fun isPending(row: ConversationSnapshot) = needsRenew(row) && !sentToday(row.conversationId)

    fun todoCount(): Int = visible().count(::isPending)

    data class BoardStats(
        val total: Int, val sparks: Int, val lit: Int, val waiting: Int,
        val noSpark: Int, val unconfirmed: Int,
        val auto: Int, val fixedIn: Int, val fixedOut: Int, val excluded: Int,
        val sent: Int, val pending: Int, val missing: Int,
    ) {
        val skipped get() = total - auto
    }

    fun boardStats(): BoardStats {
        val today = today()
        var total = 0
        var sparks = 0
        var lit = 0
        var waiting = 0
        var noSpark = 0
        val unconfirmed = config.reviewIds.size
        var auto = 0
        var fixedIn = 0
        var fixedOut = 0
        var excluded = 0
        var sent = 0
        var pending = 0
        var missing = 0
        for (row in config.snapshots) {
            if (row.isHidden) continue
            val id = row.conversationId
            val sentToday = config.sentDays[id] == today
            total++
            if (row.currentSpark) sparks++
            if (SparkGroup.NONE.accepts(row)) noSpark++
            if (isLit(row)) lit++
            if (sentToday) {
                sent++
                if (row.currentSpark && row.state in 2..3) waiting++
            } else if (needsRenew(row)) pending++
            when (membershipOf(id)) {
                Membership.RENEW -> fixedIn++
                Membership.SKIP -> { fixedOut++; continue }
                Membership.AUTO -> if (!config.ruleEligible(row)) {
                    if (row.currentSpark) excluded++
                    continue
                }
            }
            auto++
            if (!hasScript(id)) missing++
        }
        for ((id, mode) in ghostRows()) {
            total++
            if (mode == Membership.RENEW) {
                fixedIn++
                auto++
                if (!hasScript(id)) missing++
            } else fixedOut++
        }
        return BoardStats(total, sparks, lit, waiting, noSpark, unconfirmed, auto, fixedIn, fixedOut,
            excluded, sent, pending, missing)
    }

    fun rosterDiagnostics(): String {
        val status = config.roster
        val rows = config.snapshots
        val current = visible()
        val quality = when {
            status.syncedAt == 0L -> "未同步"
            status.complete -> "列表采样稳定"
            status.stable -> "列表缩减，已保留历史"
            status.read < status.raw -> "读取不全"
            else -> "采样未稳定"
        }
        return listOf(
            "IM 原始 ${status.raw} · 实际读取 ${status.read} · $quality",
            "本地 ${rows.size} · 可见 ${current.size} · 隐藏 ${rows.size - current.size}",
            "已确认火花 ${current.count { it.currentSpark }} · 重点待复核 ${config.reviewIds.size}",
            "暂未读取 ${current.count { it.missing }} · 状态未知 ${current.count { !it.missing && !it.sparkKnown }}",
            "已确认无火花 ${current.count(SparkGroup.NONE::accepts)} · 不可用的固定会话 ${ghostRows().size}",
        ).joinToString("\n")
    }

    fun recordedAt(): Long =
        config.snapshots.maxOfOrNull { it.updatedAt }?.takeIf { it > 0 } ?: config.hostNoteAt

    fun hostOnline(): Boolean =
        config.hostAliveAt > 0 && System.currentTimeMillis() - config.hostAliveAt <= 5 * 60 * 1000L

    fun matches(row: ConversationSnapshot, filter: RosterFilter): Boolean {
        val id = row.conversationId
        return when (filter) {
            RosterFilter.ALL -> true
            RosterFilter.UNCONFIRMED -> id in config.reviewIds
            RosterFilter.PENDING -> isPending(row)
            RosterFilter.READY -> isPending(row) && hasScript(id)
            RosterFilter.MISSING -> noTextNeeded(row)
            RosterFilter.SENT -> sentToday(id)
            RosterFilter.LIT -> isLit(row)
            RosterFilter.WAITING -> isWaiting(row)
            RosterFilter.RECOVER -> row.currentSpark && row.state == 3 && !sentToday(id)
            RosterFilter.AUTO -> inAutoList(row)
            RosterFilter.EXCLUDED -> !inAutoList(row)
            RosterFilter.PINNED -> membershipOf(id) == Membership.RENEW
            RosterFilter.NEVER -> membershipOf(id) == Membership.SKIP
        }
    }

    fun searchRows(): List<ConversationSnapshot> {
        val key = query
        return visible().filter { row ->
            key.isEmpty() || row.displayName.contains(key, true) ||
                row.conversationId.contains(key, true) ||
                (if (row.isGroup) "群聊" else "好友").contains(key) ||
                config.inheritLabel(config.inheritKey(row.conversationId)).contains(key, true)
        }
    }

    private fun rowsInView(): List<ConversationSnapshot> =
        searchRows().filter { sparkGroup.accepts(it) && matches(it, rosterFilter) }

    data class RosterSelection(val picked: List<String>, val hasRows: Boolean, val allPicked: Boolean)

    fun rosterSelection(): RosterSelection {
        val view = rowsInView().mapTo(HashSet()) { it.conversationId }
        val selected = picked.filter { it in view }
        return RosterSelection(selected, view.isNotEmpty(), view.isNotEmpty() && selected.size == view.size)
    }

    fun isPicked(id: String): Boolean = id in picked

    fun togglePick(id: String) {
        if (!picked.add(id)) picked.remove(id)
    }

    fun togglePickGroup() {
        val sel = sortedRows(rowsInView())
        if (sel.isEmpty()) return
        if (sel.all { it.conversationId in picked }) {
            sel.forEach { picked.remove(it.conversationId) }
        } else {
            picked.addAll(sel.map { it.conversationId })
        }
    }

    fun noBodyCount(ids: Collection<String> = picked): Int = ids.count { !hasScript(it) }

    fun endBatch() {
        batch = false
        clearPick()
    }

    fun clearPick() {
        picked.clear()
    }

    fun membershipOf(id: String): Membership = when {
        id in config.forcedSkip -> Membership.SKIP
        id in config.forcedRenew -> Membership.RENEW
        else -> Membership.AUTO
    }

    fun setMembership(id: String, mode: Membership): Boolean =
        update { c ->
            val renew = if (mode == Membership.RENEW) c.forcedRenew + id else c.forcedRenew - id
            val skip = if (mode == Membership.SKIP) c.forcedSkip + id else c.forcedSkip - id
            c.copy(forcedRenew = renew, forcedSkip = skip)
        }

    fun inAutoList(snapshot: ConversationSnapshot): Boolean =
        when (membershipOf(snapshot.conversationId)) {
            Membership.SKIP -> false
            Membership.RENEW -> true
            Membership.AUTO -> config.ruleEligible(snapshot)
        }

    fun hasScript(id: String): Boolean = config.hasScript(id)

    fun noTextNeeded(snapshot: ConversationSnapshot): Boolean =
        isPending(snapshot) && !hasScript(snapshot.conversationId)

    fun sortedRows(rows: List<ConversationSnapshot>): List<ConversationSnapshot> {
        if (rows.size <= 1) return rows
        val weight = HashMap<String, Int>(rows.size * 2)
        rows.forEach { snapshot ->
            val id = snapshot.conversationId
            weight[id] = when {
                noTextNeeded(snapshot) -> 0
                snapshot.currentSpark -> 1
                else -> 2
            }
        }
        return rows.sortedWith(
            compareBy(
                { weight[it.conversationId] ?: 2 },
                { -it.days },
                { it.displayName },
            ),
        )
    }

    fun ghostRows(): List<Pair<String, Membership>> {
        val alive = visible().map { it.conversationId }.toSet()
        val out = mutableListOf<Pair<String, Membership>>()
        config.forcedRenew.filter { it !in alive && it !in config.forcedSkip }.forEach { out += it to Membership.RENEW }
        config.forcedSkip.filter { it !in alive }.forEach { out += it to Membership.SKIP }
        return out
    }

    fun rosterGhosts(filter: RosterFilter = rosterFilter): List<Pair<String, Membership>> =
        ghostRows().filter { (id, mode) ->
            id.contains(query, true) && when (filter) {
                RosterFilter.ALL -> true
                RosterFilter.UNCONFIRMED -> id in config.reviewIds
                RosterFilter.AUTO, RosterFilter.PINNED -> mode == Membership.RENEW
                RosterFilter.EXCLUDED, RosterFilter.NEVER -> mode == Membership.SKIP
                else -> false
            }
        }

    fun currentGhosts() = if (sparkGroup == SparkGroup.ALL) rosterGhosts() else emptyList()
}

enum class SparkGroup(val label: String) {
    ALL("全部"), FIRE("有火花"), NONE("无火花");

    fun accepts(row: ConversationSnapshot) = when (this) {
        ALL -> true
        FIRE -> row.currentSpark
        NONE -> row.confirmed && !row.hasSpark
    }
}

enum class RosterFilter(val label: String) {
    ALL("不限条件"), PENDING("待发"), READY("可发送"), MISSING("缺文案"), SENT("已发"),
    LIT("已燃"), WAITING("待互动"), RECOVER("待重燃"), UNCONFIRMED("待复核"),
    AUTO("自动发送"), EXCLUDED("不发送"), PINNED("固定发"), NEVER("固定不发")
}

enum class Membership(val label: String) {
    AUTO("跟随规则"),
    RENEW("固定发"),
    SKIP("固定不发"),
}
