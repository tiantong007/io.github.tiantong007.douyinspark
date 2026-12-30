package com.tiantong.spark.app.provider

import com.tiantong.spark.app.config.model.summaryJson
import com.tiantong.spark.core.TimeFmt
import android.content.ContentProvider
import android.content.Context
import android.content.ContentValues
import android.database.Cursor
import android.net.Uri
import android.os.Binder
import android.os.Bundle
import android.os.Process
import java.io.File
import org.json.JSONArray
import org.json.JSONObject
import com.tiantong.spark.app.config.ConfigCodec
import com.tiantong.spark.app.config.ConfigStore
import com.tiantong.spark.app.config.ConfigTransfer
import com.tiantong.spark.app.config.PetDailyPlan
import com.tiantong.spark.app.config.PetBonusPlan
import com.tiantong.spark.app.config.PetReceipts
import com.tiantong.spark.app.alarm.PetAlarm
import com.tiantong.spark.app.config.PetRunRecord
import com.tiantong.spark.app.config.SparkConfig
import com.tiantong.spark.app.config.model.SparkKind
import com.tiantong.spark.app.config.model.ConversationSnapshot
import com.tiantong.spark.app.relation.RelationSnapshotCodec
import com.tiantong.spark.app.relation.RelationSnapshotStore
import com.tiantong.spark.app.media.MediaRecordCodec
import com.tiantong.spark.app.media.MediaRecordStore

object ConfigContract {

    const val DEFAULT_AUTHORITY = "io.github.tiantong007.douyinspark.config"

    @Volatile
    var AUTHORITY: String = DEFAULT_AUTHORITY
        private set

    fun install(packageName: String) {
        if (packageName.isNotBlank()) AUTHORITY = "$packageName.config"
    }

    val URI: Uri get() = Uri.parse("content://$AUTHORITY")

    const val METHOD_READ = "read"

    const val METHOD_WRITE = "write"

    const val METHOD_PET_UPDATE = "petUpdate"
    const val METHOD_TAKE_PET_ACTION = "takePetAction"
    const val METHOD_RELATION_NAMES = "relationNames"

    const val METHOD_MARK_SENT = "markSent"

    const val METHOD_MARK_SENT_BATCH = "markSentBatch"

    const val EXTRA_ROSTER_OWNER = "rosterOwner"
    const val EXTRA_SYNC_STATUS = "rosterStatus"
    const val EXTRA_SYNC_FAILED = "rosterFailed"
    const val METHOD_CONSUME_RETRY = "consumeRetry"
    const val METHOD_ACTIVATE_ROSTER = "activateRoster"
    const val METHOD_PUT_SNAPSHOTS = "putSnapshots"

    const val METHOD_NOTE = "note"

    const val METHOD_PRUNE = "prune"

    const val KEY_JSON = "json"
    const val KEY_DAY = "day"
    const val KEY_OK = "ok"
    const val KEY_TIME = "time"

    const val API_VERSION = 1

    const val KEY_API_VERSION = "apiVersion"

    const val ACTION_REFRESH_SNAPSHOT = "com.tiantong.spark.action.REFRESH_SNAPSHOT"

    const val ACTION_SNAPSHOT_UPDATED = "com.tiantong.spark.action.SNAPSHOT_UPDATED"

    const val ACTION_SEND_NOW = "com.tiantong.spark.action.SEND_NOW"

    const val ACTION_SEND_DONE = "com.tiantong.spark.action.SEND_DONE"

    const val EXTRA_AUTO_START = "autoStartAt"
    const val ACTION_AUTO_RUN = "com.tiantong.spark.action.AUTO_RUN"

    const val EXTRA_TARGETS = "targets"

    const val EXTRA_SUMMARY = "summary"

    const val ACTION_PING_HOST = "com.tiantong.spark.action.PING_HOST"

    const val ACTION_HOST_ALIVE = "com.tiantong.spark.action.HOST_ALIVE"

    const val METHOD_WAKE_PHASE = "wakePhase"
    const val METHOD_TOUCH_HOST = "touchHost"

    const val METHOD_PUT_AVATARS = "putAvatars"

    const val KEY_IMAGES = "images"

    const val KEY_URLS = "urls"

    const val KEY_NAMES = "names"

    const val KEY_WRITTEN = "written"

    const val METHOD_PUT_EMOJIS = "putEmojis"

    const val METHOD_SPARK_SUMMARY = "sparkSummary"

    const val METHOD_SPARK_SNAPSHOTS = "sparkSnapshots"

    const val METHOD_SPARK_LIST_TOOLS = "sparkListTools"

    const val METHOD_SPARK_CONVERSATION = "sparkConversation"

    const val METHOD_SPARK_TRACE = "sparkTrace"

    const val METHOD_PUT_RELATION_SNAPSHOT = "putRelationSnapshot"

    const val METHOD_READ_RELATION_SNAPSHOTS = "readRelationSnapshots"

    const val METHOD_CONSUME_RELATION_REQUEST = "consumeRelationRequest"

    const val METHOD_PUT_MEDIA_RECORD = "putMediaRecord"

    const val METHOD_READ_MEDIA_RECORDS = "readMediaRecords"

    const val METHOD_DELETE_MEDIA_RECORD = "deleteMediaRecord"

    const val METHOD_CLEAR_MEDIA_RECORDS = "clearMediaRecords"

    const val METHOD_CONSUME_MEDIA_REQUEST = "consumeMediaRequest"

    const val METHOD_MARK_RUN_DAY = "markRunDay"

    const val ACTION_WAKE = "com.tiantong.spark.action.WAKE"
}

class ConfigProvider : ContentProvider() {
    override fun onCreate(): Boolean = true

    override fun call(
        method: String,
        arg: String?,
        extras: Bundle?,
    ): Bundle {
        val context = context ?: return Bundle().apply { putBoolean(ConfigContract.KEY_OK, false) }
        val isWrite = method == ConfigContract.METHOD_WAKE_PHASE || method == ConfigContract.METHOD_WRITE || method == ConfigContract.METHOD_PUT_SNAPSHOTS || method == ConfigContract.METHOD_PET_UPDATE ||
            method == ConfigContract.METHOD_CONSUME_RETRY || method == ConfigContract.METHOD_ACTIVATE_ROSTER ||
            method == ConfigContract.METHOD_TAKE_PET_ACTION || method == ConfigContract.METHOD_RELATION_NAMES
        if (!isTrustedCaller(isWrite)) {
            throw SecurityException("caller not allowed: uid=${Binder.getCallingUid()}")
        }
        val result = when (method) {
            ConfigContract.METHOD_WAKE_PHASE -> com.tiantong.spark.app.alarm.WakeSession.exchange(context, arg, extras)
            ConfigContract.METHOD_READ -> {
                ConfigTransfer.reply(ConfigCodec.encode(ConfigStore.load(context)), extras)
            }

            ConfigContract.METHOD_WRITE -> {
                val config = ConfigTransfer.receive(extras)?.let(ConfigCodec::decodeOrNull)
                val saved = config != null && runCatching { ConfigStore.save(context, config) }.isSuccess
                Bundle().apply { putBoolean(ConfigContract.KEY_OK, saved) }
            }

            ConfigContract.METHOD_TAKE_PET_ACTION -> Bundle().apply {
                putString(ConfigContract.KEY_JSON, PetPageRequest.take(arg.orEmpty()))
            }
            ConfigContract.METHOD_RELATION_NAMES -> Bundle().apply {
                val snapshot = RelationSnapshotStore.load(context).lastOrNull { it.complete }
                val names = JSONObject()
                if (snapshot != null) {
                    val peers = ConfigStore.load(context).snapshots.map { it.peerUid }.toSet()
                    for (user in snapshot.following + snapshot.followers) {
                        if (user.uid in peers && user.uid.isNotBlank() && user.nickname.isNotBlank() && !names.has(user.uid)) {
                            names.put(user.uid, user.nickname)
                        }
                    }
                }
                putString(ConfigContract.KEY_JSON, names.toString())
            }

            ConfigContract.METHOD_PET_UPDATE -> {
                val json = extras?.getString(ConfigContract.KEY_JSON)
                if (json == null) {
                    Bundle().apply { putBoolean(ConfigContract.KEY_OK, false) }
                } else {
                    val ok =
                        runCatching {
                            val patch = JSONObject(json)
                            ConfigStore.update(context) { config -> applyPetPatch(config, patch) }
                            if (patch.has("petDailyPlan") || patch.has("petBonus")) {
                                PetAlarm.sync(context, ConfigStore.load(context))
                            }
                        }.isSuccess
                    Bundle().apply { putBoolean(ConfigContract.KEY_OK, ok) }
                }
            }

            ConfigContract.METHOD_MARK_SENT -> {
                val day = extras?.getString(ConfigContract.KEY_DAY)
                if (arg == null || day == null) {
                    Bundle().apply { putBoolean(ConfigContract.KEY_OK, false) }
                } else {
                    ConfigStore.update(context) { config ->
                        config.copy(sentDays = config.sentDays + (arg to day))
                    }
                    Bundle().apply { putBoolean(ConfigContract.KEY_OK, true) }
                }
            }

            ConfigContract.METHOD_MARK_SENT_BATCH -> {
                val day = extras?.getString(ConfigContract.KEY_DAY)
                val idsJson = extras?.getString(ConfigContract.KEY_JSON)
                if (day == null || idsJson == null) {
                    Bundle().apply { putBoolean(ConfigContract.KEY_OK, false) }
                } else {
                    val ok =
                        runCatching {
                            val ids = JSONArray(idsJson)
                            ConfigStore.update(context) { config ->
                                check(config.roster.owner == arg)
                                val days = config.sentDays.toMutableMap()
                                for (i in 0 until ids.length()) {
                                    val id = ids.getString(i)
                                    if (days[id].orEmpty() < day) days[id] = day
                                }
                                config.copy(sentDays = days)
                            }
                        }.isSuccess
                    Bundle().apply { putBoolean(ConfigContract.KEY_OK, ok) }
                }
            }

            ConfigContract.METHOD_CONSUME_RETRY -> {
                val ok = runCatching {
                    ConfigStore.update(context) {
                        check(it.roster.owner == arg && it.retryPending && it.enabled)
                        it.copy(retryPending = false)
                    }
                }.isSuccess
                Bundle().apply { putBoolean(ConfigContract.KEY_OK, ok) }
            }

            ConfigContract.METHOD_ACTIVATE_ROSTER -> {
                val owner = requireNotNull(arg)
                val changed = ConfigStore.activateRoster(context, owner)
                Bundle().apply {
                    putBoolean(ConfigContract.KEY_OK, true)
                    putBoolean("changed", changed)
                }
            }

            ConfigContract.METHOD_PUT_SNAPSHOTS -> {
                val saved = runCatching {
                    val owner = requireNotNull(arg).also { require(it.isNotBlank() && it != "0") }
                    val request = requireNotNull(extras)
                    val json = requireNotNull(ConfigTransfer.receive(request))
                    val rows = ConfigCodec.decode("""{"snapshots":$json}""").snapshots
                    require(rows.isNotEmpty())
                    ConfigStore.recordRoster(context, owner, rows, request.getInt("total"), request.getBoolean("stable"))
                }.getOrNull()
                Bundle().apply {
                    putBoolean(ConfigContract.KEY_OK, saved != null)
                    putBoolean("complete", saved?.roster?.complete == true)
                    putInt("review", saved?.reviewIds?.size ?: 0)
                    putInt("read", saved?.roster?.read ?: 0)
                }
            }

            ConfigContract.METHOD_NOTE -> {
                val text = arg ?: extras?.getString(ConfigContract.KEY_JSON)
                val at = extras?.getLong(ConfigContract.KEY_TIME) ?: System.currentTimeMillis()
                if (text == null) {
                    Bundle().apply { putBoolean(ConfigContract.KEY_OK, false) }
                } else {
                    ConfigStore.note(context, text, at)
                    Bundle().apply { putBoolean(ConfigContract.KEY_OK, true) }
                }
            }

            ConfigContract.METHOD_PRUNE -> {
                val now = extras?.getLong(ConfigContract.KEY_TIME) ?: System.currentTimeMillis()
                ConfigStore.update(context) { config -> config.pruneTemplates(now) }
                Bundle().apply { putBoolean(ConfigContract.KEY_OK, true) }
            }

            ConfigContract.METHOD_TOUCH_HOST -> {
                val at = extras?.getLong(ConfigContract.KEY_TIME) ?: System.currentTimeMillis()
                ConfigStore.touchHost(context, at)
                Bundle().apply { putBoolean(ConfigContract.KEY_OK, true) }
            }

            ConfigContract.METHOD_PUT_AVATARS -> {
                val images = extras?.getBundle(ConfigContract.KEY_IMAGES)
                val urls = extras?.getBundle(ConfigContract.KEY_URLS) ?: Bundle()
                val written = if (images == null) -1 else writeImages(context, "avatars", images, urls)
                Bundle().apply {
                    putBoolean(ConfigContract.KEY_OK, written >= 0)
                    putInt(ConfigContract.KEY_WRITTEN, written.coerceAtLeast(0))
                }
            }

            ConfigContract.METHOD_PUT_EMOJIS -> {
                val images = extras?.getBundle(ConfigContract.KEY_IMAGES)
                val urls = extras?.getBundle(ConfigContract.KEY_URLS) ?: Bundle()
                val names = extras?.getBundle(ConfigContract.KEY_NAMES) ?: Bundle()
                val written = if (images == null) -1 else writeImages(context, "emojis", images, urls, names)
                Bundle().apply {
                    putBoolean(ConfigContract.KEY_OK, written >= 0)
                    putInt(ConfigContract.KEY_WRITTEN, written.coerceAtLeast(0))
                }
            }

            ConfigContract.METHOD_SPARK_SUMMARY -> {
                val config = ConfigStore.load(context)
                Bundle().apply {
                    putBoolean(ConfigContract.KEY_OK, true)
                    putString(ConfigContract.KEY_JSON, sparkSummaryJson(config))
                }
            }

            ConfigContract.METHOD_SPARK_SNAPSHOTS -> {
                val config = ConfigStore.load(context)
                Bundle().apply {
                    putBoolean(ConfigContract.KEY_OK, true)
                    putString(ConfigContract.KEY_JSON, sparkSnapshotsJson(config))
                }
            }

            ConfigContract.METHOD_SPARK_LIST_TOOLS -> {
                Bundle().apply {
                    putBoolean(ConfigContract.KEY_OK, true)
                    putString(ConfigContract.KEY_JSON, sparkToolsJson())
                }
            }

            ConfigContract.METHOD_SPARK_CONVERSATION -> {
                val config = ConfigStore.load(context)
                Bundle().apply {
                    putBoolean(ConfigContract.KEY_OK, true)
                    putString(ConfigContract.KEY_JSON, sparkConversationJson(config, arg))
                }
            }

            ConfigContract.METHOD_SPARK_TRACE -> {
                val config = ConfigStore.load(context)
                Bundle().apply {
                    putBoolean(ConfigContract.KEY_OK, true)
                    putString(ConfigContract.KEY_JSON, sparkTraceJson(config))
                }
            }

            ConfigContract.METHOD_PUT_RELATION_SNAPSHOT -> {
                val json = extras?.getString(ConfigContract.KEY_JSON)
                val snap = json?.let { RelationSnapshotCodec.decode(it) }
                if (snap == null) {
                    Bundle().apply { putBoolean(ConfigContract.KEY_OK, false) }
                } else {
                    Bundle().apply { putBoolean(ConfigContract.KEY_OK, RelationSnapshotStore.save(context, snap)) }
                }
            }

            ConfigContract.METHOD_READ_RELATION_SNAPSHOTS -> {
                Bundle().apply {
                    putBoolean(ConfigContract.KEY_OK, true)
                    putString(ConfigContract.KEY_JSON, RelationSnapshotCodec.encodeList(RelationSnapshotStore.load(context)))
                }
            }

            ConfigContract.METHOD_CONSUME_RELATION_REQUEST -> {
                var requested = false
                ConfigStore.update(context) {
                    requested = it.relationCollectRequested
                    if (requested) it.copy(relationCollectRequested = false) else it
                }
                Bundle().apply {
                    putBoolean(ConfigContract.KEY_OK, true)
                    putInt(ConfigContract.KEY_WRITTEN, if (requested) 1 else 0)
                }
            }

            ConfigContract.METHOD_PUT_MEDIA_RECORD -> {
                val json = extras?.getString(ConfigContract.KEY_JSON)
                val record = json?.let { MediaRecordCodec.decode(it) }
                if (record == null) {
                    Bundle().apply { putBoolean(ConfigContract.KEY_OK, false) }
                } else {
                    Bundle().apply { putBoolean(ConfigContract.KEY_OK, MediaRecordStore.add(context, record)) }
                }
            }

            ConfigContract.METHOD_READ_MEDIA_RECORDS -> {
                Bundle().apply {
                    putBoolean(ConfigContract.KEY_OK, true)
                    putString(ConfigContract.KEY_JSON, MediaRecordCodec.encodeList(MediaRecordStore.load(context)))
                }
            }

            ConfigContract.METHOD_DELETE_MEDIA_RECORD -> {
                val id = extras?.getString(ConfigContract.KEY_JSON).orEmpty()
                Bundle().apply { putBoolean(ConfigContract.KEY_OK, id.isNotBlank() && MediaRecordStore.delete(context, id)) }
            }

            ConfigContract.METHOD_CLEAR_MEDIA_RECORDS -> {
                Bundle().apply { putBoolean(ConfigContract.KEY_OK, MediaRecordStore.clear(context)) }
            }

            ConfigContract.METHOD_CONSUME_MEDIA_REQUEST -> {
                var requested = false
                ConfigStore.update(context) {
                    requested = it.mediaCaptureRequested
                    if (requested) it.copy(mediaCaptureRequested = false) else it
                }
                Bundle().apply {
                    putBoolean(ConfigContract.KEY_OK, true)
                    putInt(ConfigContract.KEY_WRITTEN, if (requested) 1 else 0)
                }
            }

            ConfigContract.METHOD_MARK_RUN_DAY -> {
                val day = (extras?.getString(ConfigContract.KEY_JSON) ?: arg).orEmpty()
                val at = extras?.getLong(ConfigContract.KEY_TIME) ?: System.currentTimeMillis()
                val ok = day.isNotBlank() && runCatching {
                    ConfigStore.update(context) { it.copy(lastAutoDay = day, lastAutoRunAt = at) }
                }.isSuccess
                Bundle().apply { putBoolean(ConfigContract.KEY_OK, ok) }
            }

            else -> Bundle().apply { putBoolean(ConfigContract.KEY_OK, false) }
        }
        result.putInt(ConfigContract.KEY_API_VERSION, ConfigContract.API_VERSION)
        return result
    }

    private fun isTrustedCaller(requireWrite: Boolean): Boolean {
        val uid = Binder.getCallingUid()
        if (uid == Process.myUid() || uid == 0) return true
        val pm = context?.packageManager ?: return false
        val pkgs = pm.getPackagesForUid(uid).orEmpty().toSet()
        val own = context?.packageName.orEmpty()
        if (own.isNotEmpty() && own in pkgs) return true
        if (HOST_PACKAGE in pkgs) return true
        if (requireWrite) return false
        if (!bridgeEnabled()) return false
        if ("com.android.shell" in pkgs) return true
        return pkgs.any { it.startsWith("org.autojs.autojs") || it.startsWith("io.github.supermonster003.autojs6") }
    }

    private fun applyPetPatch(config: SparkConfig, patch: JSONObject): SparkConfig {
        if (patch.has("expectedOwner")) require(config.roster.owner == patch.getString("expectedOwner"))
        if (patch.has("rewardDay")) require(patch.getString("rewardDay") == PetReceipts.today())
        if (patch.has("expectedBonus")) {
            require(config.petBonus == PetBonusPlan.parse(patch.getJSONObject("expectedBonus")))
            require(config.petDailyPlan == PetDailyPlan.parse(patch.getJSONObject("expectedPlan")))
        }
        patch.optJSONObject("receipt")?.let { entry ->
            val state = JSONObject(config.petStateJson.ifBlank { "{}" })
            PetReceipts.mark(state, patch.getString("rewardDay"), entry.getString("id"),
                entry.getString("key"), entry.getString("status"))
            return config.copy(petStateJson = state.toString())
        }
        val runs = patch.optJSONObject("petRun")?.let { PetRunRecord.parse(it).merge(config.petRuns) } ?: config.petRuns
        val day = patch.optString("beginPetDaily")
        if (day.isNotEmpty()) {
            require(day == TimeFmt.fmt("yyyy-MM-dd") && config.petDailyPlan.due(day, config.petDailyDate))
            require(config.petDailyPlan == PetDailyPlan.parse(patch.getJSONObject("expectedPlan")))
            return config.copy(petDailyDate = day, petDailyResult = "已开始执行，结果待确认", petRuns = runs)
        }
        return config.copy(
            petDailyPlan = if (patch.has("petDailyPlan")) PetDailyPlan.parse(patch.getJSONObject("petDailyPlan"))
                else config.petDailyPlan,
            petBonus = patch.optJSONObject("petBonus")?.let(PetBonusPlan::parse) ?: config.petBonus,
            petDailyResult = patch.readString("petDailyResult", config.petDailyResult),
            petStateJson =
                when {
                    patch.has("petStateMerge") ->
                        mergePetState(config.petStateJson, patch.optJSONObject("petStateMerge"))
                    else -> patch.readString("petStateJson", config.petStateJson)
                },
            petLastResult = patch.readString("petLastResult", config.petLastResult),
            petRuns = runs,
        )
    }

    private fun mergePetState(baseText: String, patch: JSONObject?): String {
        if (patch == null) return baseText
        val out =
            if (baseText.isBlank()) {
                JSONObject()
            } else {
                runCatching { JSONObject(baseText) }.getOrElse { JSONObject() }
            }
        for (key in patch.keys()) {
            if (key == "rewardLedger") continue
            val value = patch.opt(key)
            if (value == null || value == JSONObject.NULL) {
                out.remove(key)
            } else if (key in setOf("closenessByPet", "tasksByPet", "foodsByPet") && value is JSONObject) {
                val current = out.optJSONObject(key) ?: JSONObject()
                for (id in value.keys()) {
                    val newer = current.optJSONObject(id)?.optLong("updatedAt") ?: 0L
                    val incoming = value.optJSONObject(id)?.optLong("updatedAt") ?: 0L
                    if (!value.isNull(id) && incoming > 0L && newer > incoming) continue
                    if (value.isNull(id)) current.remove(id) else current.put(id, value.get(id))
                }
                out.put(key, current)
            } else {
                out.put(key, value)
            }
        }
        return out.toString()
    }

    private fun JSONObject.readString(key: String, fallback: String): String =
        if (has(key)) optString(key, fallback) else fallback

    private fun bridgeEnabled(): Boolean = runCatching {
        val ctx = context ?: return false
        val info = ctx.packageManager.getApplicationInfo(
            ctx.packageName,
            android.content.pm.PackageManager.GET_META_DATA,
        )
        info.metaData?.getBoolean("spark.bridge", false) == true
    }.getOrDefault(false)

    private fun sparkSummaryJson(config: com.tiantong.spark.app.config.SparkConfig): String {
        val today = TimeFmt.fmt("yyyy-MM-dd", locale = java.util.Locale.US)
        val snapshots = config.snapshots
        val kinds = snapshots.filter { it.confirmed }.map { SparkKind.of(it.hasSpark, it.state, it.stateText, it.expireText) }
        val lit = kinds.count { it == SparkKind.LIT }
        val waiting = kinds.count { it == SparkKind.WAITING }
        val relight = kinds.count { it == SparkKind.RELIGHT || it == SparkKind.RELIGHT_VANISH }
        val dead = kinds.count { it == SparkKind.NONE }
        val sentToday = config.sentDays.count { it.value == today }
        val top = snapshots
            .filter { it.currentSpark }
            .sortedWith(compareByDescending<com.tiantong.spark.app.config.model.ConversationSnapshot> { it.needsRenewal }.thenByDescending { it.days })
            .take(12)
            .map { s ->
                JSONObject()
                    .put("remark", s.remark)
                    .put("name", s.name)
                    .put("days", s.days)
                    .put("state", s.state)
                    .put("stateText", s.stateText)
                    .put("expireText", s.expireText)
                    .put("hasSpark", s.hasSpark)
                    .put("needsRenewal", s.needsRenewal)
            }
        return JSONObject()
            .put("today", today)
            .put("totalSnapshots", snapshots.size)
            .put("lit", lit)
            .put("waiting", waiting)
            .put("relight", relight)
            .put("dead", dead)
            .put("sentToday", sentToday)
            .put("rules", ConfigCodec.renewRulesJson(config.renewRules))
            .put("hostNote", config.hostNote.take(500))
            .put("top", JSONArray(top))
            .toString()
    }

    private fun sparkSnapshotsJson(config: SparkConfig): String {
        val arr = JSONArray()
        config.snapshots.forEach { s -> arr.put(snapshotJson(s)) }
        return arr.toString()
    }

    private fun snapshotJson(s: ConversationSnapshot): JSONObject = s.summaryJson(s.name)
        .put("remark", s.remark)
        .put("state", s.state)
        .put("stateText", s.stateText)
        .put("flameText", s.flameText)
        .put("expireText", s.expireText)
        .put("recoverDays", s.recoverDays)
        .put("recoverNeedDays", s.recoverNeedDays)
        .put("missCount", s.missCount)

    private fun sparkConversationJson(config: SparkConfig, query: String?): String {
        val q = query?.trim().orEmpty()
        fun hit(s: ConversationSnapshot): Boolean = q.isNotEmpty() && (
            s.conversationId == q ||
                s.peerUid == q ||
                s.remark.contains(q, ignoreCase = true) ||
                s.name.contains(q, ignoreCase = true)
            )
        val item = config.snapshots.firstOrNull(::hit)
        return JSONObject()
            .put("found", item != null)
            .put("query", q)
            .apply { if (item != null) put("conversation", snapshotJson(item)) }
            .toString()
    }

    private fun sparkTraceJson(config: SparkConfig): String {
        val now = System.currentTimeMillis()
        return JSONObject()
            .put("hostNote", config.hostNote.take(700))
            .put("hostNoteAt", config.hostNoteAt)
            .put("hostAliveAt", config.hostAliveAt)
            .put("aliveAgoMs", if (config.hostAliveAt > 0) now - config.hostAliveAt else -1L)
            .put("wakeLog", config.wakeLog.take(1000))
            .toString()
    }

    private fun sparkToolsJson(): String {
        fun tool(name: String, desc: String, method: String) = JSONObject()
            .put("name", name)
            .put("description", desc)
            .put("method", method)
            .put("readOnly", true)
        return JSONArray(
            listOf(
                tool("sparkSummary", "今日各状态计数 + 续火花规则 + 宿主简报", "sparkSummary"),
                tool("sparkSnapshots", "全部会话的精简真实状态快照", "sparkSnapshots"),
                tool("sparkConversation", "按 conversationId/备注/昵称查单个会话", "sparkConversation"),
                tool("sparkTrace", "宿主轨迹、存活时间与唤醒日志（脱敏）", "sparkTrace"),
                tool("readConfig", "读取完整配置（含文案/规则/发送记录）", "read"),
                tool("listTools", "列出当前只读工具", "sparkListTools"),
            ),
        ).toString()
    }

    private fun writeImages(
        context: Context,
        subdir: String,
        images: Bundle,
        urls: Bundle,
        names: Bundle = Bundle(),
    ): Int {
        var ok = true
        var written = 0
        val dir = File(context.cacheDir, subdir)
        images.keySet().forEach { key ->
            val bytes = images.getByteArray(key)
            if (!HEX32.matches(key) || bytes == null || bytes.isEmpty() || bytes.size > 512 * 1024) {
                ok = false
                return@forEach
            }
            val png = File(dir, "$key.png")
            val marker = File(dir, "$key.url")

            val markerValue = objectPath(urls.getString(key).orEmpty())
            if (png.isFile && markerValue.isNotEmpty() && runCatching { marker.readText() }.getOrNull() == markerValue) return@forEach
            runCatching {
                dir.mkdirs()
                png.writeBytes(bytes)
                if (markerValue.isNotEmpty()) marker.writeText(markerValue) else marker.delete()
                written++
            }.onFailure { ok = false }
        }
        if (subdir == "emojis") writeEmojiIndex(context, dir, names)
        return if (ok) written else -1
    }

    private fun objectPath(url: String): String {
        val i = url.indexOf("/obj/")
        return if (i >= 0) url.substring(i) else url
    }

    private fun writeEmojiIndex(
        context: Context,
        dir: File,
        names: Bundle,
    ) {
        runCatching {
            val file = File(dir, "index.json")
            val known = linkedSetOf<String>()
            if (file.isFile) {
                org.json.JSONArray(file.readText()).let { arr ->
                    for (i in 0 until arr.length()) known += arr.optString(i)
                }
            }
            names.keySet().forEach { key -> names.getString(key)?.takeIf { it.isNotBlank() }?.let { known += it } }
            val arr = org.json.JSONArray()
            known.forEach { arr.put(it) }
            dir.mkdirs()
            file.writeText(arr.toString())
        }
    }

    private companion object {
        const val HOST_PACKAGE = "com.ss.android.ugc.aweme"
        val HEX32 = Regex("[0-9a-f]{32}")
    }

    override fun query(
        uri: Uri,
        projection: Array<out String>?,
        selection: String?,
        selectionArgs: Array<out String>?,
        sortOrder: String?,
    ): Cursor? = null

    override fun getType(uri: Uri): String? = null

    override fun insert(
        uri: Uri,
        values: ContentValues?,
    ): Uri? = null

    override fun delete(
        uri: Uri,
        selection: String?,
        selectionArgs: Array<out String>?,
    ): Int = 0

    override fun update(
        uri: Uri,
        values: ContentValues?,
        selection: String?,
        selectionArgs: Array<out String>?,
    ): Int = 0
}
