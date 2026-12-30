package com.tiantong.spark.tools.features.pet

import android.content.Context
import com.tiantong.spark.app.config.ConfigClient
import com.tiantong.spark.app.config.PetBonusTrigger
import com.tiantong.spark.app.config.PetReceipts
import com.tiantong.spark.app.config.PetRewardProgress
import com.tiantong.spark.app.config.SparkConfig
import com.tiantong.spark.core.ModLog
import com.tiantong.spark.host.bridge.PetWakeHandler
import com.tiantong.spark.host.bridge.PetWakeResult
import org.json.JSONObject
import java.util.concurrent.Executors
import java.util.concurrent.TimeUnit

internal object PetBonusQueue : PetWakeHandler {
    private val worker = Executors.newSingleThreadScheduledExecutor { r ->
        Thread(r, "pet-rewards").apply { isDaemon = true }
    }
    private data class Batch(val owner: String, val day: String)
    private val batches = mutableMapOf<Batch, MutableMap<String, Boolean>>()
    private val checked = mutableMapOf<String, Long>()
    private val lit = mutableSetOf<String>()
    private var current: Batch? = null

    fun attach(context: Context) {
        worker.execute {
            runCatching {
                val cfg = ConfigClient.read(context) ?: return@runCatching
                if (PetBonusTrigger.EVENT.allowed(cfg)) PetAutomation.installIfNeeded(cfg)
            }.onFailure { ModLog.w("精灵后台事件初始化失败", it) }
        }
    }

    override fun collect(context: Context, trigger: PetBonusTrigger, day: String, alive: () -> Boolean): PetWakeResult? =
        PetAutomation.bonus(context, trigger, day, null, alive)

    override fun rosterChanged(context: Context) {
        worker.execute {
            runCatching { ConfigClient.read(context)?.let { foreground(context, it, false) } }
                .onFailure { ModLog.w("精灵点亮检查失败", it) }
        }
    }

    fun event(context: Context, owner: String, id: String) {
        val batch = Batch(owner, PetReceipts.today())
        worker.execute { enqueue(context, batch, mapOf(id to true)) }
    }

    fun resume(context: Context, cfg: SparkConfig) {
        if (!PetBonusTrigger.FOREGROUND.allowed(cfg)) return
        worker.execute {
            runCatching { foreground(context, cfg, true) }
                .onFailure { ModLog.w("精灵前台补领检查失败", it) }
        }
    }

    private fun foreground(context: Context, cfg: SparkConfig, resume: Boolean) {
        if (!PetBonusTrigger.FOREGROUND.allowed(cfg) || cfg.roster.owner.isBlank()) return
        val batch = Batch(cfg.roster.owner, PetReceipts.today())
        if (current != batch) {
            current = batch
            checked.clear()
            lit.clear()
        }
        val state = JSONObject(cfg.petStateJson.ifBlank { "{}" })
        val pending = PetRewardProgress.outstanding(cfg, state, batch.day)
        val now = System.currentTimeMillis()
        val selected = linkedMapOf<String, Boolean>()
        for (id in pending) {
            val full = PetStatePolicy.pet(state, id)?.optString("conversationFullId") ?: continue
            val row = cfg.snapshot(full)
            val litNow = row != null && row.currentSpark && row.state == 1 &&
                PetRewardProgress.isToday(row.updatedAt, batch.day)
            val newLight = litNow && lit.add(id)
            if (row?.confirmed == true && !litNow) lit.remove(id)
            val last = maxOf(checked[id] ?: 0L, state.optJSONObject("bonusChecks")?.optLong(id) ?: 0L)
            if (newLight || resume && now - last >= 30 * 60_000L) selected[id] = false
        }
        if (selected.isNotEmpty()) enqueue(context, batch, selected)
    }

    private fun enqueue(context: Context, key: Batch, ids: Map<String, Boolean>, attempt: Int = 0) {
        val pending = batches.getOrPut(key) { linkedMapOf() }
        val start = pending.isEmpty()
        for ((id, event) in ids) pending[id] = event || pending[id] == true
        if (!start) return
        val untilMidnight = java.time.Duration.between(java.time.ZonedDateTime.now(),
            java.time.LocalDate.now().plusDays(1).atStartOfDay(java.time.ZoneId.systemDefault())).seconds
        val delay = if (attempt == 0 && untilMidnight <= 10) 0L else if (attempt == 0) 7L else 10L
        worker.schedule({
            val work = batches.remove(key) ?: return@schedule
            runCatching {
                val cfg = ConfigClient.read(context) ?: return@runCatching
                if (PetReceipts.today() != key.day || cfg.roster.owner != key.owner ||
                    !PetBonusTrigger.EVENT.allowed(cfg)) return@runCatching
                val trigger = if (work.containsValue(true)) PetBonusTrigger.EVENT else PetBonusTrigger.FOREGROUND
                val result = if (ConfigClient.petWakeInProgress(context)) null else
                    PetAutomation.bonus(context, trigger, key.day, work.keys, { true }, key.owner)
                if (result == null && attempt < 12) enqueue(context, key, work, attempt + 1)
                else if (current == key) work.keys.forEach { checked[it] = System.currentTimeMillis() }
            }.onFailure { ModLog.w("精灵补领检查失败", it) }
        }, delay, TimeUnit.SECONDS)
    }
}
