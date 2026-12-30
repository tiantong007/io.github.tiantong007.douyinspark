package com.tiantong.spark.tools.features.pet

import android.content.Context
import android.net.Uri
import com.tiantong.spark.app.config.ConfigClient
import com.tiantong.spark.core.ModLog
import com.tiantong.spark.host.bridge.PetElfBridge
import com.tiantong.spark.tools.features.pet.bridge.PetHostApi
import io.github.libxposed.api.XposedModule
import org.json.JSONObject
import java.util.concurrent.Executors
import java.util.concurrent.atomic.AtomicBoolean

internal object PetHostCapture {
    private const val PET_PATH = "/ttgame/social_pet/"

    private val installed = AtomicBoolean(false)
    private val internal = ThreadLocal<Boolean>()
    private val writer =
        Executors.newSingleThreadExecutor { runnable ->
            Thread(runnable, "dyspark-pet-capture").apply { isDaemon = true }
        }

    fun enterInternal() {
        internal.set(true)
    }

    fun exitInternal() {
        internal.remove()
    }

    fun install(module: XposedModule, context: Context) {
        if (!installed.compareAndSet(false, true)) return
        val method = PetHostApi.networkCallMethod()
        module.hook(method).intercept { chain ->
            val result = chain.proceed()
            if (internal.get() != true) {
                val url = runCatching { PetHostApi.requestUrl(chain.getArg(1)) }.getOrNull()
                if (url != null && url.contains(PET_PATH)) {
                    runCatching { handle(context, url, result) }
                        .onFailure { ModLog.w("精灵宿主响应捕获失败", it) }
                }
            }
            result
        }
    }

    private fun handle(context: Context, url: String, response: Any?) {
        if (response == null) return
        val status = PetHostApi.responseStatus(response)
        if (status !in 200..299) return
        val body = PetHostApi.responseBody(response) ?: return
        if (!body.trimStart().startsWith("{")) return
        val root = runCatching { JSONObject(body) }.getOrNull() ?: return
        if (root.optInt("code", -1) != 0) return
        val data = root.optJSONObject("data") ?: return
        val endpoint =
            when {
                url.contains("/pet/get_list_by_uid") -> "petlist"
                url.contains("/feed/get") -> "feedget"
                url.contains("/feed/GetBatchFeedInfo") -> "batch"
                url.contains("/closeness/interact") -> "home"
                url.contains("/closeness/claim") -> "home"
                url.contains("/home/info") -> "home"
                url.contains("/reward/spark_refresh") -> "spark"
                else -> return
            }
        val shortId = Uri.parse(url).getQueryParameter("conversation_short_id").orEmpty()
        writer.execute {
            runCatching { apply(context, endpoint, shortId, data) }
                .onFailure { ModLog.w("精灵宿主响应写入失败", it) }
        }
    }

    private fun apply(
        context: Context,
        endpoint: String,
        shortId: String,
        data: JSONObject,
    ) {
        val cfg = ConfigClient.read(context) ?: return
        val original = parseState(cfg.petStateJson)
        val state = JSONObject(original.toString())
        fun displayNames(): Map<String, String> =
            PetAutomation.displayNames(context, cfg, PetElfBridge.friendConversationIds(context))
        val changed =
            when (endpoint) {
                "petlist" -> PetStatePolicy.mergePetList(state, data, shortId, displayNames())
                "feedget" -> shortId.isNotBlank() && PetStatePolicy.mergeFeedProducts(state, data, shortId)
                "batch" -> {
                    val pets = data.optJSONArray("pet_list") ?: return
                    if (pets.length() == 0) return
                    if (PetStatePolicy.cachedPetShortIds(state).isNotEmpty()) return
                    PetStatePolicy.mergeBatch(state, data, shortId, displayNames())
                }
                "home" -> PetStatePolicy.mergeHome(state, data, shortId)
                "spark" -> {
                    if (data.has("BalanceSpark") && !data.isNull("BalanceSpark")) {
                        state.put("sparkBalance", data.optInt("BalanceSpark"))
                        true
                    } else {
                        false
                    }
                }
                else -> false
            }
        if (!changed) return
        state.put("updatedAt", System.currentTimeMillis())
        val patch = PetStatePolicy.diff(original, state)
        if (patch.length() == 0) return
        if (!ConfigClient.petUpdate(context, JSONObject().put("expectedOwner", cfg.roster.owner).put("petStateMerge", patch))) {
            ModLog.w("精灵宿主响应写入配置失败")
        }
    }

    private fun parseState(text: String): JSONObject =
        if (text.isBlank()) {
            JSONObject()
        } else {
            runCatching { JSONObject(text) }.getOrElse { JSONObject() }
        }
}
