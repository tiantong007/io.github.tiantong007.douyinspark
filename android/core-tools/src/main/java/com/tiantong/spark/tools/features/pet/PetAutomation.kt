package com.tiantong.spark.tools.features.pet

import android.content.Context
import com.tiantong.spark.app.config.ConfigClient
import com.tiantong.spark.app.config.SparkConfig
import com.tiantong.spark.core.ModLog
import com.tiantong.spark.core.TimeFmt
import com.tiantong.spark.host.bridge.PetElfBridge
import com.tiantong.spark.tools.features.pet.bridge.PetApiException
import com.tiantong.spark.tools.features.pet.bridge.PetHostApi
import com.tiantong.spark.tools.features.pet.bridge.PetHostHttpException
import io.github.libxposed.api.XposedModule
import org.json.JSONArray
import org.json.JSONObject
import java.util.Date
import java.util.concurrent.atomic.AtomicBoolean

internal object PetAutomation {
    private const val TARGET_EVENT = "im_streak_achieve_data_update"

    private val installed = AtomicBoolean(false)
    private val running = AtomicBoolean(false)

    @Volatile
    private var boundModule: XposedModule? = null

    @Volatile
    private var boundContext: Context? = null

    private data class Outcome(
        val ok: Boolean,
        val completed: Boolean,
        val message: String,
        val error: String?,
        val settled: Boolean = completed,
        val mutated: Boolean = false,
    )

    private data class BatchFetch(
        val batch: JSONObject,
        val selectedShort: String,
        val hasPets: Boolean,
    )

    private data class PetLoad(
        val hasPets: Boolean,
        val selectedShort: String,
    )

    fun bind(module: XposedModule, context: Context) {
        boundModule = module
        boundContext = context.applicationContext ?: context
    }

    private fun anyPetFeature(cfg: SparkConfig): Boolean =
        cfg.petRefreshRequested ||
            cfg.petFeedRequested ||
            cfg.petClosenessRequested ||
            cfg.petAutoFeed ||
            cfg.petAutoTask ||
            cfg.petAutoClaimCloseness

    private fun installIfNeeded(cfg: SparkConfig?): Boolean {
        if (installed.get()) return true
        if (cfg == null || !anyPetFeature(cfg)) return false
        val m = boundModule ?: return false
        val c = boundContext ?: return false
        install(m, c)
        return installed.get()
    }

    fun install(module: XposedModule, context: Context) {
        if (!installed.compareAndSet(false, true)) return
        val method =
            runCatching { PetHostApi.enqueueEventMethod() }.getOrElse {
                installed.set(false)
                ModLog.e("精灵事件钩子定位失败", it)
                return
            }
        runCatching {
            module.hook(method).intercept { chain ->
                val event = chain.getArg(0)
                runCatching { onEvent(context, event) }
                    .onFailure { ModLog.w("精灵事件处理失败", it) }
                chain.proceed()
            }
        }.onFailure {
            installed.set(false)
            ModLog.e("精灵事件钩子安装失败", it)
        }
        runCatching { PetHostCapture.install(module, context) }
            .onFailure { ModLog.w("精灵宿主响应捕获安装失败", it) }
    }

    fun onHotReloaded(module: XposedModule, context: Context) {
        bind(module, context)
        if (installed.get()) return
        val cfg = runCatching { ConfigClient.read(context) }.getOrNull()
        installIfNeeded(cfg)
    }

    fun onHostResumed(context: Context, cfg: SparkConfig?) {
        if (cfg == null) return
        if (!installIfNeeded(cfg)) return
        if (!needsWork(cfg)) return
        if (!running.compareAndSet(false, true)) return
        Thread {
            try {
                runIfNeeded(context, cfg)
            } catch (t: Throwable) {
                ModLog.w("精灵自动化执行异常", t)
            } finally {
                running.set(false)
            }
        }.apply {
            isDaemon = true
            name = "dyspark-pet"
        }.start()
    }

    fun refreshNow(context: Context): String = runNow(context, JSONObject().put("petRefreshRequested", true))

    fun feedNow(context: Context): String = runNow(context, JSONObject().put("petFeedRequested", true))

    fun closenessNow(context: Context): String = runNow(context, JSONObject().put("petClosenessRequested", true))

    fun taskNow(context: Context): String {
        if (!installed.get()) {
            val m = boundModule
            val c = boundContext
            if (m != null && c != null) install(m, c)
        }
        if (!installed.get()) return nowError("精灵自动化未安装（宿主进程未加载或版本未适配）")
        if (!running.compareAndSet(false, true)) return nowError("精灵任务正在执行，请稍后再试")
        return try {
            val cfg = ConfigClient.read(context) ?: return nowError("读取配置失败")
            val state = parseState(cfg.petStateJson)
            val fullId = state.optString("selectedConversationFullId")
            if (fullId.isBlank()) return nowError("缺少完整会话 ID，请先执行 petRefresh")
            PetRepository(context).refreshAchieve(fullId)
            ConfigClient.petUpdate(context, JSONObject().put("petLastResult", "已请求同步任务"))
            val latest = ConfigClient.read(context)
            JSONObject()
                .put("ok", true)
                .put("requested", true)
                .put("lastResult", latest?.petLastResult.orEmpty())
                .put("state", parseState(latest?.petStateJson.orEmpty()))
                .toString()
        } catch (t: Throwable) {
            ModLog.w("精灵任务同步失败", t)
            nowError("精灵任务同步失败：${describe(t)}")
        } finally {
            running.set(false)
        }
    }

    private fun runNow(
        context: Context,
        patch: JSONObject,
    ): String {
        if (!installed.get()) {
            val m = boundModule
            val c = boundContext
            if (m != null && c != null) install(m, c)
        }
        if (!installed.get()) return nowError("精灵自动化未安装（宿主进程未加载或版本未适配）")
        if (!running.compareAndSet(false, true)) return nowError("精灵任务正在执行，请稍后再试")
        return try {
            if (!ConfigClient.petUpdate(context, patch)) return nowError("写入精灵请求失败")
            runIfNeeded(context)
            val cfg = ConfigClient.read(context)
            JSONObject()
                .put("ok", true)
                .put("lastResult", cfg?.petLastResult.orEmpty())
                .put("state", parseState(cfg?.petStateJson.orEmpty()))
                .toString()
        } catch (t: Throwable) {
            ModLog.w("精灵即时任务失败", t)
            nowError("精灵任务失败：${describe(t)}")
        } finally {
            running.set(false)
        }
    }

    private fun nowError(message: String): String =
        JSONObject().put("ok", false).put("error", message).toString()

    private fun needsWork(cfg: SparkConfig): Boolean {
        if (cfg.petRefreshRequested || cfg.petFeedRequested || cfg.petClosenessRequested) return true
        val today = TimeFmt.fmt("yyyy-MM-dd")
        if (cfg.petAutoFeed && cfg.petLastAutoFeedDay != today) return true
        if ((cfg.petAutoTask || cfg.petAutoClaimCloseness) && !ranToday(cfg.petLastAutoTaskAt, today)) {
            return true
        }
        return false
    }

    private fun runIfNeeded(context: Context, initial: SparkConfig? = null) {
        val cfg = initial ?: ConfigClient.read(context) ?: return
        if (!needsWork(cfg)) return
        val now = System.currentTimeMillis()
        val today = TimeFmt.fmt("yyyy-MM-dd", Date(now))
        val originalState = parseState(cfg.petStateJson)
        val state = JSONObject(originalState.toString())
        val cachedPetIds = PetStatePolicy.cachedPetShortIds(state)
        val storedSelected = state.optString("selectedConversationShortId")
        var selectedShort =
            when {
                storedSelected in cachedPetIds -> storedSelected
                cachedPetIds.isNotEmpty() -> cachedPetIds.first()
                else -> storedSelected
            }
        var hasPetContext = cachedPetIds.isNotEmpty()
        val knownPetFullIds =
            cfg.snapshots
                .asSequence()
                .filter { it.petElf }
                .map { it.conversationId }
                .toSet()
        val friendConversationIds = PetElfBridge.friendConversationIds(context, knownPetFullIds)
        val petDisplayNames = PetNamePolicy.resolve(cfg.snapshots, friendConversationIds)
        val autoFeedDue = cfg.petAutoFeed && cfg.petLastAutoFeedDay != today
        val autoDailyDue =
            (cfg.petAutoTask || cfg.petAutoClaimCloseness) && !ranToday(cfg.petLastAutoTaskAt, today)
        val needRefresh =
            cfg.petRefreshRequested ||
                cfg.petFeedRequested ||
                cfg.petClosenessRequested ||
                autoFeedDue ||
                autoDailyDue
        val repo = PetRepository(context)
        val messages = mutableListOf<String>()
        val errors = linkedSetOf<String>()
        var autoFeedDone = false
        var autoClosenessOk = !cfg.petAutoClaimCloseness
        var autoTaskOk = !cfg.petAutoTask
        var home: JSONObject? = null
        var cacheUpdated = false
        var feedProductsReady = false

        fun refreshHome() {
            if (selectedShort.isBlank()) return
            try {
                val fetched = repo.fetchHome(selectedShort)
                home = fetched
                if (PetStatePolicy.mergeHome(state, fetched)) cacheUpdated = true
            } catch (t: Throwable) {
                errors += "亲密度/等级刷新失败：${describe(t)}"
                ModLog.w("精灵亲密度刷新失败", t)
            }
        }

        fun loadAndMergePets(label: String) {
            try {
                val loaded =
                    loadPets(
                        repo,
                        state,
                        selectedShort,
                        friendConversationIds,
                        petDisplayNames,
                    )
                if (loaded.hasPets) {
                    selectedShort = loaded.selectedShort
                    hasPetContext = selectedShort.isNotBlank()
                    cacheUpdated = true
                } else if (!hasPetContext) {
                    val cached = PetStatePolicy.cachedPetShortIds(state)
                    selectedShort = cached.firstOrNull().orEmpty()
                    hasPetContext = cached.isNotEmpty()
                }
            } catch (t: Throwable) {
                errors += "$label：${describe(t)}"
                ModLog.w(label, t)
            }
        }

        if (needRefresh) {
            loadAndMergePets("精灵列表刷新失败")
            if (hasPetContext && selectedShort.isNotBlank()) {
                try {
                    val feedData = repo.fetchFeedProducts(selectedShort)
                    if (PetStatePolicy.mergeFeedProducts(state, feedData)) {
                        cacheUpdated = true
                        feedProductsReady = true
                    }
                } catch (t: Throwable) {
                    errors += "食物列表刷新失败：${describe(t)}"
                    ModLog.w("精灵食物刷新失败", t)
                }
                refreshHome()
            }
        }

        if (cfg.petFeedRequested || autoFeedDue) {
            if (!hasPetContext) {
                errors += "喂养跳过：精灵列表不可用"
            } else {
                val outcome = feed(repo, state, selectedShort, feedProductsReady)
                messages += outcome.message
                if (outcome.error != null) errors += outcome.error
                if (autoFeedDue && outcome.settled) autoFeedDone = true
                if (outcome.mutated && selectedShort.isNotBlank()) {
                    loadAndMergePets("喂养后刷新失败")
                    if (hasPetContext) refreshHome()
                }
            }
        }

        if (cfg.petClosenessRequested || (autoDailyDue && cfg.petAutoClaimCloseness)) {
            if (home == null && hasPetContext) refreshHome()
            val outcome =
                if (hasPetContext) {
                    closeness(repo, selectedShort, home)
                } else {
                    Outcome(false, false, "亲密度失败", "没有可用的精灵会话")
                }
            messages += outcome.message
            if (outcome.error != null) errors += outcome.error
            if (autoDailyDue && cfg.petAutoClaimCloseness) {
                autoClosenessOk = outcome.completed
            }
            if (outcome.mutated) refreshHome()
        }

        if (cfg.petRefreshRequested) {
            if (!hasPetContext || selectedShort.isBlank()) {
                errors += "火星余额刷新失败：缺少有效会话"
            } else {
                try {
                    val spark = repo.refreshSpark(selectedShort)
                    if (spark.has("BalanceSpark") && !spark.isNull("BalanceSpark")) {
                        state.put("sparkBalance", spark.optInt("BalanceSpark"))
                        cacheUpdated = true
                    }
                    messages += "火星余额已刷新"
                } catch (t: Throwable) {
                    errors += "火星余额刷新失败：${describe(t)}"
                    ModLog.w("精灵火星余额刷新失败", t)
                }
            }
        }

        if (cfg.petRefreshRequested || (autoDailyDue && cfg.petAutoTask)) {
            val fullId = state.optString("selectedConversationFullId")
            if (fullId.isBlank()) {
                errors += "任务刷新失败：缺少完整会话 ID"
                if (autoDailyDue && cfg.petAutoTask) autoTaskOk = false
            } else {
                try {
                    repo.refreshAchieve(fullId)
                    messages += "已请求同步任务"
                    if (autoDailyDue && cfg.petAutoTask) autoTaskOk = true
                } catch (t: Throwable) {
                    errors += "任务刷新失败：${describe(t)}"
                    if (autoDailyDue && cfg.petAutoTask) autoTaskOk = false
                    ModLog.w("精灵任务刷新失败", t)
                }
            }
        }

        val autoDailyDone = autoDailyDue && autoClosenessOk && autoTaskOk
        val error = errors.joinToString("；").ifBlank { null }
        if (cacheUpdated) state.put("updatedAt", now)
        state.put("lastAttemptAt", now)
        state.put("error", error.orEmpty())
        val statePatch = PetStatePolicy.diff(originalState, state)
        val patch =
            JSONObject()
                .put("petLastResult", buildResult(messages, error))
        if (statePatch.length() > 0) patch.put("petStateMerge", statePatch)
        if (error == null) {
            if (cfg.petRefreshRequested) patch.put("petRefreshRequested", false)
            if (cfg.petFeedRequested) patch.put("petFeedRequested", false)
            if (cfg.petClosenessRequested) patch.put("petClosenessRequested", false)
        } else {
            ModLog.w("精灵请求保留，等待下一轮重试：$error")
        }
        if (autoFeedDone) patch.put("petLastAutoFeedDay", today)
        if (autoDailyDone) patch.put("petLastAutoTaskAt", now)
        if (!ConfigClient.petUpdate(context, patch)) {
            ModLog.w("精灵自动化写入配置失败")
        }
    }

    private fun loadPets(
        repo: PetRepository,
        state: JSONObject,
        preferred: String,
        friendConversationIds: List<Pair<String, String>>,
        displayNames: Map<String, String>,
    ): PetLoad {
        try {
            val queryShort =
                preferred.ifBlank {
                    friendConversationIds.firstOrNull()?.second.orEmpty()
                }
            val data = repo.fetchPetList(queryShort)
            if (PetStatePolicy.mergePetList(state, data, preferred, displayNames)) {
                ModLog.i("精灵全局列表命中 ${PetStatePolicy.cachedPetShortIds(state).size} 只")
                return PetLoad(hasPets = true, selectedShort = PetStatePolicy.selectedShortId(state))
            }
            ModLog.i("精灵全局列表为空，尝试兼容批量接口")
        } catch (t: Throwable) {
            ModLog.w("精灵全局列表接口失败，尝试兼容批量接口", t)
        }
        val fetched = fetchBatch(repo, state, preferred, friendConversationIds)
        if (fetched.hasPets) {
            PetStatePolicy.mergeBatch(state, fetched.batch, preferred, displayNames)
            return PetLoad(hasPets = true, selectedShort = PetStatePolicy.selectedShortId(state))
        }
        return PetLoad(hasPets = false, selectedShort = PetStatePolicy.selectedShortId(state))
    }

    private fun fetchBatch(
        repo: PetRepository,
        state: JSONObject,
        preferred: String,
        friendConversationIds: List<Pair<String, String>>,
    ): BatchFetch {
        val hostFriends = friendConversationIds.map { it.second }
        val candidates =
            PetStatePolicy.candidateShortIds(
                state,
                preferred,
                hostFriends,
            )
        if (candidates.isEmpty()) {
            throw IllegalStateException("没有可用的好友会话短 ID")
        }
        ModLog.i("精灵候选会话 ${candidates.size} 个（宿主好友 ${hostFriends.size} 个）")
        var lastInvalid: PetApiException? = null
        var firstEmpty: BatchFetch? = null
        var emptyCount = 0
        var invalidCount = 0
        for (candidate in candidates) {
            try {
                val batch = repo.fetchBatchFeedInfo(candidate)
                val pets = batch.optJSONArray("pet_list") ?: JSONArray()
                if (pets.length() == 0) {
                    emptyCount++
                    ModLog.i("精灵候选 $candidate 返回空列表")
                    if (firstEmpty == null) {
                        firstEmpty =
                            BatchFetch(
                                batch = batch,
                                selectedShort = PetStatePolicy.cachedPetShortIds(state).firstOrNull().orEmpty(),
                                hasPets = false,
                            )
                    }
                    continue
                }
                val selected = PetStatePolicy.selectShortId(batch, candidate)
                ModLog.i("精灵候选 $candidate 命中 ${pets.length()} 只")
                return BatchFetch(batch, selected, true)
            } catch (t: PetApiException) {
                if (!isInvalidConversation(t)) throw t
                invalidCount++
                lastInvalid = t
            }
        }
        ModLog.i("精灵候选全部未命中：空 $emptyCount，invalid $invalidCount")
        if (firstEmpty != null && PetStatePolicy.cachedPetShortIds(state).isEmpty()) {
            throw IllegalStateException(
                "所有候选会话均未返回精灵（候选 ${candidates.size} 个：空 $emptyCount，invalid $invalidCount）",
            )
        }
        return firstEmpty
            ?: throw lastInvalid
            ?: IllegalStateException("所有候选会话均无法刷新精灵")
    }

    private fun isInvalidConversation(t: PetApiException): Boolean {
        if (t.code != 101000) return false
        val message = t.message.orEmpty()
        return message.contains("invalid con id", ignoreCase = true) ||
            message.contains("ScanConversationParticipantList", ignoreCase = true)
    }

    private fun feed(
        repo: PetRepository,
        state: JSONObject,
        selectedShort: String,
        feedProductsReady: Boolean,
    ): Outcome {
        if (!feedProductsReady) {
            return Outcome(
                ok = true,
                completed = false,
                settled = false,
                message = "跳过喂养：本次未取得可用食物列表，未调用 BatchFeed",
                error = null,
            )
        }
        val food = state.optJSONObject("food")
            ?: return Outcome(false, false, "喂养失败", "缺少食物配置，请先执行 petRefresh")
        val foodId = food.optInt("food_id", 0)
        val price = food.optInt("price", -1)
        val name = PetFoodPolicy.foodName(food).ifBlank { "食物 $foodId" }
        if (foodId <= 0) return Outcome(false, false, "喂养失败", "食物 ID 无效")
        if (food.optBoolean("is_duoshan_exclusive", false)) {
            return Outcome(
                ok = true,
                completed = false,
                settled = true,
                message = "跳过喂养：$name 为多闪专属食物，未调用 BatchFeed",
                error = null,
            )
        }
        if (!PetFoodPolicy.isFree(food)) {
            return Outcome(
                ok = true,
                completed = false,
                settled = true,
                message = "跳过喂养：$name 当前需 ${price.coerceAtLeast(0)} 火星，未调用 BatchFeed",
                error = null,
            )
        }
        val ids = resolveFeedTargets(repo, state, selectedShort)
        if (ids.isEmpty()) {
            return Outcome(
                ok = true,
                completed = false,
                settled = true,
                message = "今日已无可喂养精灵，未调用 BatchFeed",
                error = null,
            )
        }
        val data =
            try {
                repo.batchFeed(selectedShort, ids, foodId, price)
            } catch (t: Throwable) {
                return Outcome(false, false, "喂养失败", describe(t))
            }
        val summary = PetFeedPolicy.summarize(ids, data)
        val ok = summary.success > 0 && summary.error == null
        val settled = summary.completed || summary.success > 0
        val message =
            when {
                summary.completed -> "喂养成功 ${summary.success}/${summary.total}（$name）"
                summary.success > 0 -> "部分喂养成功 ${summary.success}/${summary.total}（$name）"
                summary.balanceNotEnough -> "火星余额不足，成功 ${summary.success}/${summary.total}"
                else -> "喂养失败，成功 ${summary.success}/${summary.total}"
            }
        return Outcome(
            ok = ok,
            completed = summary.completed,
            settled = settled,
            mutated = summary.success > 0,
            message = message,
            error = summary.error,
        )
    }

    private fun resolveFeedTargets(
        repo: PetRepository,
        state: JSONObject,
        selectedShort: String,
    ): List<String> {
        val batch =
            try {
                repo.fetchBatchFeedInfo(selectedShort)
            } catch (t: Throwable) {
                ModLog.w("精灵批量喂养信息接口失败，回退缓存火焰精灵", t)
                null
            }
        val pets = batch?.optJSONArray("pet_list")
        if (pets != null) return PetStatePolicy.petShortIds(pets)
        return PetStatePolicy.flamePetShortIds(state)
    }

    private fun closeness(
        repo: PetRepository,
        selectedShort: String,
        home: JSONObject?,
    ): Outcome {
        if (selectedShort.isBlank()) {
            return Outcome(false, false, "亲密度失败", "缺少会话短 ID")
        }
        val initialCloseness = home?.optJSONObject("closeness")
            ?: return Outcome(false, false, "亲密度失败", "缺少亲密度缓存")
        var closeness = initialCloseness
        var behaviors = closeness?.optJSONArray("behavior_closeness")
        val interact = findBehavior(behaviors, 102)
        var interacted = false
        if (interact != null && !interact.optBoolean("is_claimable")) {
            val data =
                try {
                    repo.closenessInteract(selectedShort)
                } catch (t: Throwable) {
                    return Outcome(false, false, "亲密度互动失败", describe(t))
                }
            interacted = true
            closeness = data.optJSONObject("closeness") ?: closeness
            behaviors = closeness?.optJSONArray("behavior_closeness") ?: behaviors
        }
        val claimIds = mutableListOf<Int>()
        if (behaviors != null) {
            for (index in 0 until behaviors.length()) {
                val behavior = behaviors.optJSONObject(index) ?: continue
                if (behavior.optBoolean("is_claimable")) {
                    claimIds += behavior.optInt("behavior_id")
                }
            }
        }
        var claimed = 0
        var firstError: String? = null
        for (behaviorId in claimIds.distinct()) {
            runCatching { repo.claimCloseness(selectedShort, behaviorId) }
                .onSuccess {
                    claimed++
                    closeness = it.optJSONObject("closeness") ?: closeness
                }
                .onFailure {
                    if (firstError == null) firstError = describe(it)
                }
        }
        val message =
            when {
                claimed > 0 -> "亲密度领取 $claimed 项"
                interact != null && !interact.optBoolean("is_claimable") -> "已互动，暂无可领取奖励"
                else -> "暂无可领取亲密度"
            }
        return Outcome(
            ok = firstError == null,
            completed = firstError == null,
            mutated = interacted || claimed > 0,
            message = message,
            error = firstError,
        )
    }

    private fun onEvent(context: Context, event: Any) {
        if (PetHostApi.eventName(event) != TARGET_EVENT) return
        val params = PetHostApi.eventParams(event)
        val conversationId = params["conversation_id"]?.toString().orEmpty()
        val updateRaw = params["update_data"]
            ?: throw IllegalStateException("事件缺少 update_data")
        val update = toJsonObject(updateRaw)
            ?: throw IllegalStateException("update_data 不是对象")
        val cfg = ConfigClient.read(context) ?: return
        val originalState = parseState(cfg.petStateJson)
        val state = JSONObject(originalState.toString())
        val selectedFull = state.optString("selectedConversationFullId")
        val selectedShort = state.optString("selectedConversationShortId")
        if (
            conversationId.isNotBlank() &&
            (selectedFull.isNotBlank() || selectedShort.isNotBlank()) &&
            conversationId != selectedFull &&
            conversationId != selectedShort
        ) {
            return
        }
        update.opt("new_task_list")?.let { state.put("tasks", toJsonValue(it)) }
        update.opt("task_head_banner")?.let { state.put("taskHeadBanner", toJsonValue(it)) }
        update.opt("flame_wallet")?.let { state.put("flameWallet", toJsonValue(it)) }
        state.put("updatedAt", System.currentTimeMillis())
        state.put("error", "")
        val statePatch = PetStatePolicy.diff(originalState, state)
        val patch =
            JSONObject()
                .put("petLastResult", "任务列表已同步")
        if (statePatch.length() > 0) patch.put("petStateMerge", statePatch)
        if (!ConfigClient.petUpdate(context, patch)) {
            ModLog.w("精灵任务事件写入配置失败")
        }
    }

    private fun findBehavior(behaviors: JSONArray?, behaviorId: Int): JSONObject? {
        if (behaviors == null) return null
        for (index in 0 until behaviors.length()) {
            val behavior = behaviors.optJSONObject(index) ?: continue
            if (behavior.optInt("behavior_id") == behaviorId) return behavior
        }
        return null
    }

    private fun parseState(text: String): JSONObject =
        if (text.isBlank()) {
            JSONObject()
        } else {
            runCatching { JSONObject(text) }.getOrElse { JSONObject() }
        }

    private fun ranToday(timestamp: Long, today: String): Boolean =
        timestamp > 0 && TimeFmt.fmt("yyyy-MM-dd", Date(timestamp)) == today

    private fun buildResult(messages: List<String>, error: String?): String {
        val parts = messages.filter { it.isNotBlank() }.toMutableList()
        if (!error.isNullOrBlank()) parts += "失败：$error"
        return if (parts.isEmpty()) "无变化" else parts.joinToString("；")
    }

    private fun describe(t: Throwable): String =
        when (t) {
            is PetHostHttpException -> t.message ?: "HTTP 错误"
            is PetApiException -> t.message ?: "接口错误"
            else -> t.message ?: t.javaClass.simpleName
        }

    private fun toJsonObject(value: Any?): JSONObject? =
        when (value) {
            is JSONObject -> value
            is Map<*, *> -> JSONObject(value)
            is String -> runCatching { JSONObject(value) }.getOrNull()
            else -> {
                val toMap =
                    value?.javaClass?.methods?.firstOrNull {
                        it.name == "toMap" && it.parameterCount == 0
                    }
                val map = toMap?.let { runCatching { it.invoke(value) }.getOrNull() as? Map<*, *> }
                if (map != null) JSONObject(map) else null
            }
        }

    private fun toJsonValue(value: Any?): Any =
        when (value) {
            is JSONObject, is JSONArray, is Number, is Boolean -> value
            is Map<*, *> -> JSONObject(value)
            is Collection<*> -> JSONArray(value)
            is String -> {
                runCatching { JSONArray(value) }.getOrNull()
                    ?: runCatching { JSONObject(value) }.getOrNull()
                    ?: value
            }
            else -> {
                val toMap =
                    value?.javaClass?.methods?.firstOrNull {
                        it.name == "toMap" && it.parameterCount == 0
                    }
                val map = toMap?.let { runCatching { it.invoke(value) }.getOrNull() as? Map<*, *> }
                if (map != null) JSONObject(map) else value?.toString() ?: JSONObject.NULL
            }
        }
}
