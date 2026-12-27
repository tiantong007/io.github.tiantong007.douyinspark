package com.tiantong.spark.app.ui.v2.state

import com.tiantong.spark.core.TimeFmt
import android.content.Context
import com.tiantong.spark.app.config.ConfigStore
import com.tiantong.spark.app.config.SparkConfig
import com.tiantong.spark.app.config.model.ConversationSnapshot

class AppState(context: Context) {

    private val app = context.applicationContext

    private val prefs = app.getSharedPreferences("spark_ui", Context.MODE_PRIVATE)

    var config: SparkConfig = SparkConfig()
        private set

    private var _filter: Int = prefs.getInt("filter", 0).coerceIn(0, 4)

    var filter: Int
        get() = _filter
        set(value) {
            val next = value.coerceIn(0, 4)
            if (next == _filter) return
            _filter = next
            prefs.edit().putInt("filter", next).apply()

            picked.clear()
        }

    private var _mstat: Int = prefs.getInt("mstat", -1).coerceIn(-1, 1)

    var mstat: Int
        get() = _mstat
        set(value) {
            val next = value.coerceIn(-1, 1)
            if (next == _mstat) return
            _mstat = next
            prefs.edit().putInt("mstat", next).apply()
            picked.clear()
        }

    var query: String = ""
        set(value) {
            val next = value.trim()
            if (next == field) return
            field = next
            picked.clear()
        }

    var touchedId: String? = null

    var gsecGroup: Boolean = false
    var gsecPerson: Boolean = false

    val picked: MutableSet<String> = linkedSetOf()

    fun reload() {
        config = ConfigStore.load(app)
        val alive = config.snapshots.map { it.conversationId }.toSet()
        picked.retainAll { it in alive }
    }

    fun save(next: SparkConfig) {
        runCatching { ConfigStore.save(app, next) }
        config = next
    }

    fun update(block: (SparkConfig) -> SparkConfig): Boolean {
        val next = runCatching { ConfigStore.update(app, block) }.getOrNull() ?: return false
        config = next
        return true
    }

    fun today(): String = TimeFmt.fmt("yyyy-MM-dd")

    fun sentToday(id: String): Boolean = config.sentDays[id] == today()

    fun visible(): List<ConversationSnapshot> = config.snapshots.filter { !it.isHidden }

    fun renewable(): List<ConversationSnapshot> =
        sortedRows(visible().filter { sentToday(it.conversationId) || needsRenew(it) })

    fun pending(): List<ConversationSnapshot> =
        sortedRows(visible().filter(::isPending))

    fun needsRenew(snapshot: ConversationSnapshot): Boolean = config.needsRenewal(snapshot)

    private fun isLit(row: ConversationSnapshot) = row.hasSpark && row.state == 1

    private fun isWaiting(row: ConversationSnapshot) =
        row.hasSpark && (row.state == 2 || row.state == 3) && sentToday(row.conversationId)

    private fun isPending(row: ConversationSnapshot) = needsRenew(row) && !sentToday(row.conversationId)

    fun todoCount(): Int = visible().count(::isPending)

    data class BoardStats(
        val total: Int, val sparks: Int, val lit: Int, val waiting: Int,
        val auto: Int, val fixedIn: Int, val fixedOut: Int, val excluded: Int,
        val sent: Int, val pending: Int, val missing: Int,
    ) {
        val skipped get() = total - auto
    }

    fun boardStats(): BoardStats {
        val rows = visible()
        val auto = rows.filter(::inAutoList)
        return BoardStats(
            total = rows.size,
            sparks = rows.count { it.hasSpark },
            lit = rows.count(::isLit),
            waiting = rows.count(::isWaiting),
            auto = auto.size,
            fixedIn = rows.count { membershipOf(it.conversationId) == Membership.RENEW },
            fixedOut = rows.count { membershipOf(it.conversationId) == Membership.SKIP },
            excluded = rows.count {
                it.hasSpark && membershipOf(it.conversationId) == Membership.AUTO && !inAutoList(it)
            },
            sent = rows.count { sentToday(it.conversationId) },
            pending = rows.count(::isPending),
            missing = noBodyCount(auto.map { it.conversationId }),
        )
    }

    fun recordedAt(): Long =
        config.snapshots.maxOfOrNull { it.updatedAt }?.takeIf { it > 0 } ?: config.hostNoteAt

    fun hostOnline(): Boolean =
        config.hostAliveAt > 0 && System.currentTimeMillis() - config.hostAliveAt <= 5 * 60 * 1000L

    fun shown(): List<ConversationSnapshot> {
        val base = when (filter) {
            1 -> visible().filter(::isLit)
            2 -> visible().filter(::isWaiting)
            3 -> visible().filter(::isPending)
            4 -> visible().filter { !it.hasSpark }
            else -> visible()
        }
        val key = query.trim()
        val filtered =
            if (key.isEmpty()) base
            else base.filter {
                it.displayName.contains(key, ignoreCase = true) ||
                    it.conversationId.contains(key, ignoreCase = true)
            }
        return sortedRows(filtered)
    }

    fun pickedInView(): List<String> {
        val view = listRows().mapTo(HashSet()) { it.conversationId }
        return picked.filter { it in view }
    }

    fun isPicked(id: String): Boolean = id in picked

    fun togglePick(id: String) {
        if (!picked.add(id)) picked.remove(id)
    }

    fun groupAllPicked(): Boolean {
        val sel = listRows()
        return sel.isNotEmpty() && sel.all { it.conversationId in picked }
    }

    fun togglePickGroup() {
        val sel = listRows()
        if (sel.isEmpty()) return
        if (sel.all { it.conversationId in picked }) {
            sel.forEach { picked.remove(it.conversationId) }
        } else {
            picked.addAll(sel.map { it.conversationId })
        }
    }

    fun noBodyCount(ids: Collection<String> = picked): Int = ids.count { id ->
        val own = config.conversation(id)
        val body = own?.body?.trim().orEmpty()
        val macros = config.macrosFor(listOf(id) + listOfNotNull(own?.inheritFrom))
        body.isEmpty() && macros.isEmpty()
    }

    fun clearPick() {
        picked.clear()
    }

    fun membershipOf(id: String): Membership = when {
        id in config.forcedSkip -> Membership.SKIP
        id in config.forcedRenew -> Membership.RENEW
        else -> Membership.AUTO
    }

    fun setMembership(id: String, mode: Membership) {
        update { c ->
            val renew = if (mode == Membership.RENEW) c.forcedRenew + id else c.forcedRenew - id
            val skip = if (mode == Membership.SKIP) c.forcedSkip + id else c.forcedSkip - id
            c.copy(forcedRenew = renew, forcedSkip = skip)
        }
    }

    fun inAutoList(snapshot: ConversationSnapshot): Boolean =
        when (membershipOf(snapshot.conversationId)) {
            Membership.SKIP -> false
            Membership.RENEW -> true
            Membership.AUTO -> config.ruleEligible(snapshot)
        }

    fun autoRows(): List<ConversationSnapshot> = visible().filter { inAutoList(it) }

    fun noSendRows(): List<ConversationSnapshot> = visible().filter { !inAutoList(it) }

    fun autoCount(): Int = autoRows().size

    fun noSendCount(): Int = noSendRows().size

    fun hasScript(id: String): Boolean = noBodyCount(listOf(id)) == 0

    fun noTextNeeded(snapshot: ConversationSnapshot): Boolean =
        isPending(snapshot) && !hasScript(snapshot.conversationId)

    fun sortedRows(rows: List<ConversationSnapshot>): List<ConversationSnapshot> {
        if (rows.size <= 1) return rows
        val weight = HashMap<String, Int>(rows.size * 2)
        rows.forEach { snapshot ->
            val id = snapshot.conversationId
            weight[id] = when {
                noTextNeeded(snapshot) -> 0
                snapshot.hasSpark -> 1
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

    fun memberRows(): List<ConversationSnapshot> {
        val base = if (mstat == 0) autoRows() else noSendRows()
        val key = query.trim()
        val filtered =
            if (key.isEmpty()) base
            else base.filter {
                it.displayName.contains(key, ignoreCase = true) ||
                    it.conversationId.contains(key, ignoreCase = true)
            }

        return sortedRows(filtered)
    }

    fun listRows(): List<ConversationSnapshot> = if (mstat >= 0) memberRows() else shown()

    fun ghostRows(): List<Pair<String, Membership>> {
        val alive = config.snapshots.map { it.conversationId }.toSet()
        val out = mutableListOf<Pair<String, Membership>>()
        config.forcedRenew.filter { it !in alive }.forEach { out += it to Membership.RENEW }
        config.forcedSkip.filter { it !in alive }.forEach { out += it to Membership.SKIP }
        return out
    }

    fun ghostsFor(mstat: Int): List<Pair<String, Membership>> = when (mstat) {
        0 -> ghostRows().filter { it.second == Membership.RENEW }
        1 -> ghostRows().filter { it.second == Membership.SKIP }
        else -> emptyList()
    }
}

enum class Membership(val label: String) {
    AUTO("规则"),
    RENEW("固定发"),
    SKIP("固定不发"),
}
