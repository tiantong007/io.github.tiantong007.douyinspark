package com.tiantong.spark.tools.features.pet

import android.content.Context
import com.tiantong.spark.app.config.ConfigClient
import com.tiantong.spark.app.config.PetRunRecord
import com.tiantong.spark.app.provider.ConfigContract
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
import com.tiantong.spark.app.config.PetDailyPlan
import com.tiantong.spark.app.config.PetBonusTrigger
import com.tiantong.spark.app.config.PetReceipts
import com.tiantong.spark.app.config.rewards
import com.tiantong.spark.host.bridge.PetWakeBridge
import com.tiantong.spark.host.bridge.PetWakeResult
import com.tiantong.spark.host.account.AccountBridge
import java.util.concurrent.atomic.AtomicBoolean

internal object PetAutomation {
    private const val TARGET_EVENT = "im_streak_achieve_data_update"

    private val installed = AtomicBoolean(false)
    private val running = AtomicBoolean(false)

    @Volatile
    private var boundModule: XposedModule? = null

    @Volatile
    private var boundContext: Context? = null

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
        PetWakeBridge.handler = PetBonusQueue
        PetBonusQueue.attach(boundContext ?: context)
    }

    internal fun installIfNeeded(cfg: SparkConfig?): Boolean {
        if (installed.get()) return true
        if (cfg?.petDailyPlan?.enabled != true) return false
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
        if (cfg == null || !installIfNeeded(cfg) || ConfigClient.petWakeInProgress(context)) return
        if (cfg.petDailyDate == PetReceipts.today()) PetBonusQueue.resume(context, cfg)
        val today = TimeFmt.fmt("yyyy-MM-dd")
        if (!cfg.petDailyPlan.due(today, cfg.petDailyDate) || !running.compareAndSet(false, true)) return
        Thread {
            try {
                val plan = cfg.petDailyPlan
                val request = JSONObject().put("action", "auto").put("expectedOwner", cfg.roster.owner)
                val run = PetRunRecord.start(request, PetRunRecord.Source.AUTO, plan)
                val stamp = JSONObject().put("beginPetDaily", today).put("expectedPlan", plan.toJson())
                    .put("expectedOwner", cfg.roster.owner).put("petRun", run.toJson())
                if (!ConfigClient.petUpdate(context, stamp)) return@Thread
                try {
                    execute(context, request, run, plan)
                } catch (t: Throwable) {
                    val reason = "自动任务未完成：${describe(t)}"
                    ConfigClient.petUpdate(context, JSONObject().put("petDailyResult", reason).put("petLastResult", reason)
                        .put("expectedOwner", cfg.roster.owner).put("petRun", run.finish(reason, true, false).toJson()))
                    ModLog.w("精灵自动任务失败，未重试", t)
                }
            } finally {
                running.set(false)
            }
        }.apply { isDaemon = true; name = "dyspark-pet" }.start()
    }

    fun bonus(
        context: Context, trigger: PetBonusTrigger, day: String, targets: Set<String>?, alive: () -> Boolean,
        expectedOwner: String? = null,
    ): PetWakeResult? {
        val cfg = ConfigClient.read(context) ?: return null
        if (expectedOwner != null && expectedOwner != cfg.roster.owner) return PetWakeResult("账号已变化", false)
        if (day != PetReceipts.today() || !trigger.allowed(cfg) || !alive()) return PetWakeResult("计划已取消或跨日", false)
        val plan = cfg.petDailyPlan.rewards(targets) ?: return PetWakeResult("无符合计划的奖励", true)
        if (!installIfNeeded(cfg) || !running.compareAndSet(false, true)) return null
        try {
            val request = JSONObject().put("action", "bonus").put("trigger", trigger.name)
                .put("expectedOwner", cfg.roster.owner).put("rewardDay", day).put("plan", plan.toJson())
            val run = PetRunRecord.start(request, PetRunRecord.Source.AUTO, plan)
            val stamp = JSONObject().put("expectedOwner", cfg.roster.owner).put("rewardDay", day)
                .put("expectedPlan", cfg.petDailyPlan.toJson()).put("expectedBonus", cfg.petBonus.toJson())
                .put("petRun", run.toJson())
            if (!ConfigClient.petUpdate(context, stamp)) return PetWakeResult("补领计划已变化", false)
            return try {
                val reply = execute(context, request, run, bonusConfig = cfg, alive = alive)
                PetWakeResult(reply.getString("lastResult"), reply.getBoolean("ok"), reply.optBoolean("partial"))
            } catch (t: Throwable) {
                val message = "补领未完成：" + describe(t)
                ConfigClient.petUpdate(context, JSONObject().put("expectedOwner", cfg.roster.owner)
                    .put("petRun", run.finish(message, true, false).toJson()))
                PetWakeResult(message, false)
            }
        } finally {
            running.set(false)
        }
    }

    fun refreshNow(context: Context): String = runNow(context, JSONObject().put("action", "refresh"))
    fun feedNow(context: Context): String = runNow(context, JSONObject().put("action", "free"))
    fun closenessNow(context: Context): String = runNow(context, JSONObject().put("action", "interact"))
    fun taskNow(context: Context): String = runNow(context, JSONObject().put("action", "sync"))
    fun fromPage(context: Context, request: JSONObject): String = runNow(context, request, true)

    private fun runNow(context: Context, request: JSONObject, page: Boolean = false): String {
        val run = PetRunRecord.start(request, if (page) PetRunRecord.Source.MANUAL else PetRunRecord.Source.TOOL)
        fun fail(message: String): String {
            val patch = JSONObject().put("petRun", run.finish(message, true, false).toJson())
            if (request.has("expectedOwner")) patch.put("expectedOwner", request.getString("expectedOwner"))
            ConfigClient.petUpdate(context, patch)
            return nowError(message)
        }
        if (!installed.get()) {
            val m = boundModule
            val c = boundContext
            if (m != null && c != null) install(m, c)
        }
        if (!installed.get()) return fail("精灵服务尚未就绪，请重启抖音")
        if (!running.compareAndSet(false, true)) return fail("正在处理其他精灵请求，请稍后再试")
        return try {
            val reply = execute(context, request, run)
            if (!page) reply.put("state", parseState(ConfigClient.read(context)?.petStateJson.orEmpty()))
            reply.toString()
        } catch (t: Throwable) {
            fail(describe(t))
        } finally {
            running.set(false)
        }
    }

    private fun nowError(message: String): String =
        JSONObject().put("ok", false).put("error", message).toString()

    private fun execute(
        context: Context, request: JSONObject, run: PetRunRecord, plan: PetDailyPlan? = null,
        bonusConfig: SparkConfig? = null, alive: () -> Boolean = { true },
    ): JSONObject {
        val cfg = ConfigClient.read(context) ?: error("读取配置失败")
        if (request.has("expectedOwner")) {
            require(cfg.roster.owner == request.getString("expectedOwner")) { "账号已切换，请重新刷新" }
        } else request.put("expectedOwner", cfg.roster.owner)
        var completed = false
        val original = parseState(cfg.petStateJson)
        val state = JSONObject(original.toString())
        val action = request.getString("action")
        val day = request.optString("rewardDay", PetReceipts.today())
        val guard = PetRewardGuard(context, cfg, state, day, bonusConfig != null, alive)
        val repo = PetRepository(context, guard)
        if (action == "bonus") {
            guard.checkActive()
            if (bonusConfig != null) require(cfg.petDailyPlan == bonusConfig.petDailyPlan &&
                cfg.petBonus == bonusConfig.petBonus) { "补领计划已变化" }
        }
        val target = request.optString("owner")
        val notes = mutableListOf<String>()
        val errors = mutableListOf<String>()
        val fresh = action in listOf("refresh", "auto", "runOnce", "free", "batchFeed", "claimAll", "bonus")
        val preferred = target.ifBlank { PetStatePolicy.selectedShortId(state) }
        if (fresh) {
            val friends = PetElfBridge.friendConversationIds(context, cfg.snapshots.filter { it.petElf }.map { it.conversationId }.toSet())
            val names = displayNames(context, cfg, friends)
            val load = loadPets(repo, state, preferred, friends, names)
            require(load.hasPets) { "未取得最新精灵名单，请稍后刷新" }
            val byShortId = friends.asReversed().associate { it.second to it.first }
            for (pet in state.optJSONArray("pets").objects()) {
                if (pet.optString("conversationFullId").isBlank()) {
                    byShortId[pet.optString("conversationShortId")]?.let {
                        pet.put("conversationFullId", it)
                    }
                }
            }
        }
        val ids = PetStatePolicy.cachedPetShortIds(state)
        val id = if (action == "refresh" && target !in ids) PetStatePolicy.selectedShortId(state)
            else target.ifBlank { PetStatePolicy.selectedShortId(state) }
        require(id.isNotBlank() && id in ids) { "请先刷新精灵名单，未执行操作" }
        PetStatePolicy.select(state, id)
        val ops = PetActions(repo, state)
        fun attempt(label: String, body: () -> String) {
            runCatching(body).onSuccess { if (it.isNotBlank()) notes += it }
                .onFailure { errors += "$label：${describe(it)}" }
        }
        if (action == "refresh" || action == "detail") {
            val targets = if (action == "refresh") ids else listOf(id)
            var fetched = 0
            val failures = mutableListOf<String>()
            for (owner in targets) {
                runCatching { ops.home(owner) }
                    .onSuccess { fetched++ }
                    .onFailure { failures += describe(it) }
            }
            completed = fetched > 0
            notes += "亲密度 $fetched/${targets.size}"
            if (failures.isNotEmpty()) errors += "${failures.size} 只未更新，${failures.first()}"
            attempt("食物") { "食物 ${ops.products(id).size} 种".also { completed = true } }
            if (action == "refresh") {
                attempt("可喂养名单") { "可喂 ${ops.checkFeedList(id)} 只" }
                attempt("余额") {
                    val spark = repo.refreshSpark(id)
                    spark.optInt("BalanceSpark", -1).takeIf { it >= 0 }?.let {
                        state.put("sparkBalance", it)
                        PetStatePolicy.pet(state, id)?.put("balanceSpark", it)
                    }
                    ""
                }
            }
        }
        if (action == "feed") attempt("喂养") {
            val receipt = ops.feedOne(id, request)
            val price = request.getInt("price")
            if (price > 0) "$receipt，花费 $price 火星" else receipt
        }
        if (action == "auto") PetDailyRunner.run(requireNotNull(plan), ids, ops, notes, errors)
        if (action == "bonus") {
            val trigger = PetBonusTrigger.valueOf(request.getString("trigger"))
            val selected = PetDailyPlan.parse(request.getJSONObject("plan"))
            require(selected.enabled && (bonusConfig != null || trigger == PetBonusTrigger.MANUAL && !selected.all))
            PetBonusRunner.run(selected, trigger, ids, ops, state, day, notes, errors, guard::checkActive)
            guard.checkActive()
            val checks = state.optJSONObject("bonusChecks") ?: JSONObject()
            selected.targets(ids).forEach { checks.put(it, System.currentTimeMillis()) }
            state.put("bonusChecks", checks)
            if (trigger == PetBonusTrigger.NIGHT && errors.isEmpty()) state.put("nightChecked", day)
            if (trigger == PetBonusTrigger.LAST && errors.isEmpty()) state.put("lastChecked", day)
        }
        if (action == "runOnce") {
            val once = PetDailyPlan.parse(request.getJSONObject("plan"))
            require(once.enabled && !once.all) { "请确认本次执行范围" }
            PetDailyRunner.run(once, ids, ops, notes, errors)
        }
        if (action == "batchFeed") attempt("批量喂养") {
            val batch = PetBatchFeed.parse(request)
            ops.feedBatch(batch.owners, batch)
        }
        if (action == "free") {
            attempt("免费喂养") { ops.feedFree(listOf(id) + (ids - id)) }
            attempt("亲密度") { ops.home(id); "" }
        }
        if (action == "claimAll") {
            val allowed = request.optJSONArray("owners") ?: error("请确认领取范围")
            val confirmed = (0 until allowed.length()).map { allowed.getString(it) }.distinct()
            var claimed = 0
            var checked = 0
            var failed = 0
            for (owner in confirmed) {
                if (owner !in ids) { failed++; continue }
                runCatching { ops.perform(owner, null, false) }
                    .onSuccess { result ->
                        checked++
                        claimed += result.claimed
                        if (result.failed > 0) failed++
                    }.onFailure { failed++ }
            }
            notes += "核对 $checked/${confirmed.size} 只，领取 $claimed 项"
            if (failed > 0) errors += "$failed 只未完全成功，请切换查看"
        }
        if (action == "claim" || action == "selected" || action == "interact") {
            attempt("亲密度") {
                val selected = request.optJSONArray("behaviors")?.let { list ->
                    (0 until list.length()).map { list.getInt(it) }.toSet()
                }
                if (action == "selected") require(!selected.isNullOrEmpty()) { "请先选择任务" }
                val allowInteract = action == "interact" || request.optBoolean("allowInteract")
                val result = ops.perform(id, selected, allowInteract, request.optInt("freeFoodId"))
                if (result.failed > 0) errors += "${result.failed} 项未成功，${result.reason}"
                result.message()
            }
        }
        if (action == "claimSpark") attempt("领取火星") {
            val list = request.getJSONArray("taskIds")
            val confirmed = (0 until list.length()).map { list.getString(it) }.toSet()
            val tasks = repo.sparkTasks(id) ?: error("任务缓存已失效，请在抖音打开这只精灵的「赚火星」")
            PetSparkRewards.claim(state, id, confirmed, tasks, errors, { completed = it > 0 }, repo::claimSpark)
        }
        val sync = action in listOf("refresh", "detail", "sync", "selected")
        if (sync) attempt("赚火星") {
            val tasks = repo.sparkTasks(id)
            if (tasks != null) {
                PetStatePolicy.storeTasks(state, id, tasks)
                if (action != "selected") completed = true
                "已同步火星任务"
            } else {
                "暂无火星任务缓存，请在抖音打开该精灵"
            }
        }
        state.put("lastAttemptAt", System.currentTimeMillis())
        if (fresh || action == "detail") state.put("updatedAt", System.currentTimeMillis())
        val error = errors.groupingBy { it }.eachCount().entries.joinToString("；") { (reason, count) ->
            if (count > 1) "$reason（$count 次）" else reason
        }
        val message = (notes + listOfNotNull(error.takeIf { it.isNotBlank() })).joinToString("；").ifBlank { "暂无变化" }
        state.put("error", error)
        val patch = JSONObject().put("petStateMerge", PetStatePolicy.diff(original, state)).put("petLastResult", message)
        val record = run.finish(message, errors.isNotEmpty(), completed || ops.completed > 0)
        patch.put("expectedOwner", cfg.roster.owner).put("petRun", record.toJson())
        if (plan != null) patch.put("petDailyResult", message)
        if (action == "bonus") patch.put("rewardDay", day)
        check(ConfigClient.petUpdate(context, patch)) { "未能保存结果，请先刷新核对，勿重复操作" }
        return JSONObject().put("ok", errors.isEmpty()).put("lastResult", message)
            .put("partial", record.outcome == PetRunRecord.Outcome.PARTIAL)
            .put("requested", sync).put("error", error)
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
            if (t is PetListPages.Incomplete) throw t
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

    private fun onEvent(context: Context, event: Any) {
        if (PetHostApi.eventName(event) != TARGET_EVENT) return
        val params = PetHostApi.eventParams(event)
        val conversationId = params["conversation_id"]?.toString().orEmpty()
        val updateRaw = params["update_data"]
            ?: throw IllegalStateException("事件缺少 update_data")
        val update = toJsonObject(updateRaw)
            ?: throw IllegalStateException("update_data 不是对象")
        val cfg = ConfigClient.read(context) ?: return
        if (cfg.roster.owner.isBlank() || cfg.roster.owner != AccountBridge.getCurrentUserId()) return
        val originalState = parseState(cfg.petStateJson)
        val state = JSONObject(originalState.toString())
        val id = PetStatePolicy.taskOwner(state, conversationId) ?: return
        val list = update.opt("new_task_list")?.let(::toJsonValue) as? JSONArray ?: return
        PetStatePolicy.storeTasks(state, id, list)
        val tasks = state.getJSONObject("tasksByPet").getJSONObject(id)
        val day = PetReceipts.today()
        tasks.put("eventDay", day)
        for (task in tasks.getJSONArray("items").objects()) {
            val key = "s:" + task.optString("task_id")
            if (task.optInt("task_status") == 3 && PetReceipts.status(state, day, id, key) == PetReceipts.PENDING) {
                ConfigClient.petUpdate(context, JSONObject().put("expectedOwner", cfg.roster.owner).put("rewardDay", day)
                    .put("receipt", JSONObject().put("id", id).put("key", key).put("status", PetReceipts.DONE)))
            }
        }
        val previous = originalState.optJSONObject("tasksByPet")?.optJSONObject(id)
        val changed = previous?.optString("eventDay") != PetReceipts.today() ||
            previous.optJSONArray("items")?.toString() != tasks.getJSONArray("items").toString()
        val patch = JSONObject().put("petStateMerge", PetStatePolicy.diff(originalState, state))
            .put("expectedOwner", cfg.roster.owner)
        if (ConfigClient.petUpdate(context, patch)) {
            if (changed && PetBonusTrigger.EVENT.allowed(cfg) && (cfg.petDailyPlan.all || id in cfg.petDailyPlan.ids)) {
                PetBonusQueue.event(context, cfg.roster.owner, id)
            }
            runCatching {
                context.sendBroadcast(android.content.Intent(ConfigContract.ACTION_SNAPSHOT_UPDATED)
                    .setPackage(ConfigContract.AUTHORITY.removeSuffix(".config")))
            }
        } else {
            ModLog.w("精灵任务事件写入配置失败")
        }
    }

    internal fun displayNames(context: Context, cfg: SparkConfig, friends: List<Pair<String, String>>): Map<String, String> {
        val names = runCatching { ConfigClient.relationNames(context) }.getOrDefault(emptyMap())
        return PetNamePolicy.resolve(cfg.snapshots, friends, names)
    }

    private fun parseState(text: String): JSONObject =
        if (text.isBlank()) {
            JSONObject()
        } else {
            runCatching { JSONObject(text) }.getOrElse { JSONObject() }
        }

    internal fun describe(t: Throwable): String =
        when (t) {
            is PetHostHttpException -> "网络异常，请检查抖音连接"
            is PetApiException -> if (t.code == 101008) "参数错误（101008）" else "接口返回 ${t.code}"
            is IllegalArgumentException, is IllegalStateException -> t.message.orEmpty().substringBefore("log_id").take(160)
            else -> "请求未确认（${t.javaClass.simpleName}），请刷新核对"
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
