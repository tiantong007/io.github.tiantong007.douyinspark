package com.tiantong.spark.tools.features.pet

import com.tiantong.spark.app.config.model.ConversationSnapshot
import org.json.JSONArray
import org.json.JSONObject

internal object PetStatePolicy {
    fun diff(
        before: JSONObject,
        after: JSONObject,
    ): JSONObject {
        val patch = JSONObject()
        for (key in after.keys()) {
            if (!sameValue(before, after, key)) {
                val map = after.optJSONObject(key)
                if (key in setOf("closenessByPet", "tasksByPet", "foodsByPet") && map != null) {
                    patch.put(key, diff(before.optJSONObject(key) ?: JSONObject(), map))
                } else {
                    patch.put(key, after.opt(key) ?: JSONObject.NULL)
                }
            }
        }
        for (key in before.keys()) {
            if (!after.has(key)) patch.put(key, JSONObject.NULL)
        }
        return patch
    }

    private fun sameValue(
        before: JSONObject,
        after: JSONObject,
        key: String,
    ): Boolean {
        if (!before.has(key) || !after.has(key)) return false
        if (before.isNull(key) || after.isNull(key)) return before.isNull(key) && after.isNull(key)
        return before.opt(key)?.toString() == after.opt(key)?.toString()
    }

    fun petShortIds(pets: JSONArray?): List<String> {
        if (pets == null) return emptyList()
        val ids = mutableListOf<String>()
        for (index in 0 until pets.length()) {
            val id = pets.optJSONObject(index)?.optString("conversation_short_id").orEmpty()
            if (id.isNotBlank() && id !in ids) ids += id
        }
        return ids
    }

    fun cachedPetShortIds(state: JSONObject): List<String> {
        val pets = state.optJSONArray("pets") ?: return emptyList()
        val ids = mutableListOf<String>()
        for (index in 0 until pets.length()) {
            val id = pets.optJSONObject(index)?.optString("conversationShortId").orEmpty()
            if (id.isNotBlank() && id !in ids) ids += id
        }
        return ids
    }

    fun candidateShortIds(
        state: JSONObject,
        preferred: String,
        hostFriendIds: List<String>,
    ): List<String> {
        val cached = cachedPetShortIds(state)
        val candidates = LinkedHashSet<String>()
        if (preferred.isNotBlank() && preferred in cached) candidates += preferred
        candidates += cached
        if (preferred.isNotBlank()) candidates += preferred
        candidates += hostFriendIds.filter { it.isNotBlank() }
        return candidates.toList()
    }

    fun selectShortId(
        batch: JSONObject,
        preferred: String,
    ): String {
        val ids = petShortIds(batch.optJSONArray("pet_list"))
        return if (preferred.isNotBlank() && preferred in ids) preferred else ids.firstOrNull().orEmpty()
    }

    fun selectedShortId(state: JSONObject): String =
        state.optString("selectedConversationShortId")

    fun mergePetList(
        state: JSONObject,
        data: JSONObject,
        preferred: String,
        displayNames: Map<String, String> = emptyMap(),
    ): Boolean {
        val raw = JSONArray()
        val pets = data.optJSONArray("pet_list")
        data.optJSONObject("self_pet_elf_info")?.let { self ->
            val shortId = self.optString("conversation_short_id")
            val exists =
                pets != null &&
                    (0 until pets.length()).any {
                        pets.optJSONObject(it)?.optString("conversation_short_id") == shortId
                    }
            if (shortId.isNotBlank() && !exists) raw.put(self)
        }
        pets?.let { list ->
            for (index in 0 until list.length()) {
                raw.put(list.opt(index))
            }
        }
        return mergePets(state, raw, preferred, displayNames)
    }

    fun mergeBatch(
        state: JSONObject,
        batch: JSONObject,
        preferred: String,
        displayNames: Map<String, String> = emptyMap(),
    ): Boolean {
        val raw = JSONArray()
        batch.optJSONArray("pet_list")?.let { pets ->
            for (index in 0 until pets.length()) {
                raw.put(pets.opt(index))
            }
        }
        return mergePets(state, raw, preferred, displayNames)
    }

    fun mergeFeedProducts(
        state: JSONObject,
        data: JSONObject,
        shortId: String = selectedShortId(state),
    ): Boolean {
        val products = PetFoodPolicy.catalog(data)
        if (shortId.isNotBlank()) {
            val byPet = state.optJSONObject("foodsByPet") ?: JSONObject()
            state.put("foodsByPet", byPet.put(shortId, JSONArray(products)))
        }
        if (shortId == selectedShortId(state)) {
            val best = PetFoodPolicy.selectBest(data)
            if (best == null) state.remove("food")
            else state.put("food", JSONObject(best.toString()).put("food_name", PetFoodPolicy.foodName(best)))
        }
        return products.isNotEmpty()
    }

    fun flamePetShortIds(state: JSONObject): List<String> {
        val pets = state.optJSONArray("pets") ?: return emptyList()
        val withFlame = mutableListOf<String>()
        val unknown = mutableListOf<String>()
        for (index in 0 until pets.length()) {
            val pet = pets.optJSONObject(index) ?: continue
            val id = pet.optString("conversationShortId")
            if (id.isBlank()) continue
            if (!pet.has("flameStatus")) {
                unknown += id
                continue
            }
            if (pet.optInt("flameStatus") > 0) withFlame += id
        }
        return (withFlame + unknown).distinct()
    }

    private fun mergePets(
        state: JSONObject,
        rawPets: JSONArray,
        preferred: String,
        displayNames: Map<String, String>,
    ): Boolean {
        val previousPets = state.optJSONArray("pets").objects().associateBy { it.optString("conversationShortId") }
        val out = JSONArray()
        val seen = mutableSetOf<String>()
        for (index in 0 until rawPets.length()) {
            val pet = rawPets.optJSONObject(index) ?: continue
            val cached = toCachedPet(pet, displayNames) ?: continue
            val id = cached.getString("conversationShortId")
            if (!seen.add(id)) continue
            previousPets[id]?.let { old ->
                for (key in listOf("name", "petName", "avatarUrl", "conversationFullId")) {
                    if (cached.optString(key).isBlank()) cached.put(key, old.optString(key))
                }
            }
            out.put(cached)
        }
        if (out.length() == 0) return false
        state.put("pets", out)
        val selected = selectCachedShortId(out, preferred)
        if (selected.isBlank()) return true
        select(state, selected)
        return true
    }

    private fun toCachedPet(
        pet: JSONObject,
        displayNames: Map<String, String>,
    ): JSONObject? {
        val shortId = pet.optString("conversation_short_id")
        if (shortId.isBlank()) return null
        val fullId = pet.optString("conversation_full_id")
        val image = pet.optJSONObject("image_info") ?: JSONObject()
        val friend = pet.optJSONObject("friend_info") ?: JSONObject()
        val nickname = friend.optString("nickname")
        val displayName =
            displayNames[fullId].orEmpty()
                .ifBlank { displayNames[shortId].orEmpty() }
                .ifBlank { nickname }
        val cached =
            JSONObject()
                .put("conversationShortId", shortId)
                .put("conversationFullId", fullId)
                .put("name", displayName)
                .put("petName", image.optString("pet_elf_name"))
                .put("avatarUrl", friend.optString("avatar_url"))
        fun copyNumber(source: String, target: String) {
            image.optInt(source, -1).takeIf { it >= 0 }?.let { cached.put(target, it) }
        }
        copyNumber("level_num", "level")
        copyNumber("total_spark", "totalSpark")
        copyNumber("balance_spark", "balanceSpark")
        copyNumber("level_target_spark", "levelTargetSpark")
        if (pet.has("flame_days")) cached.put("flameDays", pet.optInt("flame_days"))
        if (pet.has("flame_status")) cached.put("flameStatus", pet.optInt("flame_status"))
        return cached
    }

    private fun selectCachedShortId(
        pets: JSONArray,
        preferred: String,
    ): String {
        val ids = cachedIds(pets)
        if (ids.isEmpty()) return ""
        if (preferred.isNotBlank() && preferred in ids) {
            val preferredHasFull = petFullId(pets, preferred).isNotBlank()
            val anyHasFull = ids.any { petFullId(pets, it).isNotBlank() }
            if (preferredHasFull || !anyHasFull) return preferred
        }
        return ids.firstOrNull { petFullId(pets, it).isNotBlank() } ?: ids.first()
    }

    private fun cachedIds(pets: JSONArray): List<String> {
        val ids = mutableListOf<String>()
        for (index in 0 until pets.length()) {
            val id = pets.optJSONObject(index)?.optString("conversationShortId").orEmpty()
            if (id.isNotBlank() && id !in ids) ids += id
        }
        return ids
    }

    fun mergeHome(
        state: JSONObject,
        home: JSONObject,
        shortId: String,
    ): Boolean {
        if (shortId.isBlank()) return false
        val selected = selectedShortId(state).let { it.isBlank() || it == shortId }
        var changed = false
        home.optJSONObject("closeness")?.let { closeness ->
            val details = state.optJSONObject("closenessByPet") ?: JSONObject()
            val detail = details.optJSONObject(shortId) ?: JSONObject()
            for ((key, legacy) in listOf("total" to "closeness", "level_num" to "levelNum",
                "level_current" to "levelCurrent", "level_target" to "levelTarget")) {
                closeness.optInt(key, -1).takeIf { it >= 0 }?.let {
                    detail.put(key, it)
                    if (selected) state.put(legacy, it)
                    changed = true
                }
            }
            closeness.optJSONArray("behavior_closeness")?.let {
                detail.put("behaviors", it).put("behaviorsAt", System.currentTimeMillis())
                if (selected) state.put("behaviorCloseness", it).put("behaviorOwner", shortId)
                changed = true
            }
            if (changed) {
                detail.put("updatedAt", System.currentTimeMillis())
                state.put("closenessByPet", details.put(shortId, detail))
            }
        }
        home.optJSONObject("current_image")?.let { image ->
            pet(state, shortId)?.let {
                it.put("exquisite", image.optInt("quality") == 4)
                changed = true
            }
        }
        home.optJSONObject("spark")?.optInt("balance", -1)?.takeIf { it >= 0 }?.let {
            if (selected) state.put("sparkBalance", it)
            val pet = pet(state, shortId)
            pet?.put("balanceSpark", it)
            if (selected || pet != null) changed = true
        }
        return changed
    }

    fun pet(state: JSONObject, id: String): JSONObject? =
        state.optJSONArray("pets").objects().firstOrNull { it.optString("conversationShortId") == id }

    fun select(state: JSONObject, id: String) {
        val target = requireNotNull(pet(state, id)) { "精灵已不在名单，请刷新" }
        if (selectedShortId(state) != id) {
            for (key in listOf("closeness", "levelNum", "levelCurrent", "levelTarget", "sparkBalance",
                "behaviorCloseness", "behaviorOwner", "tasks", "taskHeadBanner", "flameWallet")) state.remove(key)
        }
        state.put("selectedConversationShortId", id)
        val fullId = target.optString("conversationFullId")
        if (fullId.isBlank()) state.remove("selectedConversationFullId") else state.put("selectedConversationFullId", fullId)
        state.optJSONObject("tasksByPet")?.optJSONObject(id)?.optJSONArray("items")?.let { state.put("tasks", it) }
    }

    fun taskOwner(state: JSONObject, conversationId: String): String? {
        if (conversationId.isBlank()) return null
        return state.optJSONArray("pets").objects().singleOrNull {
            conversationId == it.optString("conversationFullId") || conversationId == it.optString("conversationShortId")
        }?.optString("conversationShortId")?.takeIf { it.isNotBlank() }
    }

    fun storeTasks(state: JSONObject, id: String, tasks: JSONArray) {
        val items = JSONArray()
        for (task in tasks.objects()) {
            val reward = task.optJSONObject("reward") ?: continue
            if (reward.optString("reward_type") != "spark") continue
            val row = JSONObject().put("sparkReward", reward.getInt("reward_num"))
            for (key in listOf("task_id", "task_status", "current_times", "total_times")) row.put(key, task.opt(key))
            val title = task.optJSONObject("title_v2")
            var text = title?.optString("text").orEmpty().ifBlank { task.optJSONObject("title")?.optString("text").orEmpty() }
            title?.optJSONObject("template")?.let { values ->
                for (key in values.keys()) text = text.replace("{$key}", values.optString(key))
            }
            row.put("label", text.replace(Regex("""\{\w+\}"""), "").trim().ifBlank { "火星任务" })
            items.put(row)
        }
        val byPet = state.optJSONObject("tasksByPet") ?: JSONObject()
        val row = JSONObject().put("items", items).put("updatedAt", System.currentTimeMillis())
        val previous = byPet.optJSONObject(id)
        if (previous?.optJSONArray("items")?.toString() == items.toString() && previous.has("eventDay")) {
            row.put("eventDay", previous.getString("eventDay"))
        }
        byPet.put(id, row)
        state.put("tasksByPet", byPet)
        if (id == selectedShortId(state)) state.put("tasks", items)
    }

    private fun petFullId(
        pets: JSONArray,
        shortId: String,
    ): String {
        for (index in 0 until pets.length()) {
            val pet = pets.optJSONObject(index) ?: continue
            if (pet.optString("conversationShortId") == shortId) {
                return pet.optString("conversationFullId")
            }
        }
        return ""
    }
}

internal object PetNamePolicy {
    fun resolve(
        snapshots: List<ConversationSnapshot>,
        friendConversationIds: List<Pair<String, String>>,
        nicknames: Map<String, String> = emptyMap(),
    ): Map<String, String> {
        val byFullId = LinkedHashMap<String, String>()
        for (snapshot in snapshots) {
            if (snapshot.isGroup) continue
            val displayName = snapshot.remark.trim()
                .ifBlank { snapshot.name.trim().takeUnless { it == snapshot.peerUid }.orEmpty() }
                .ifBlank { nicknames[snapshot.peerUid].orEmpty() }
            if (displayName.isNotBlank()) byFullId[snapshot.conversationId] = displayName
        }
        val byConversationId = LinkedHashMap<String, String>()
        byConversationId.putAll(byFullId)
        for ((fullId, shortId) in friendConversationIds) {
            byFullId[fullId]?.let { byConversationId[shortId] = it }
        }
        return byConversationId
    }
}

internal object PetFoodPolicy {
    private const val PREFERRED_FOOD_ID = 88204
    private const val PREFERRED_FOOD_NAME = "辣条"

    fun isFree(food: JSONObject): Boolean = food.optInt("price", -1) == 0 &&
        (!food.has("is_free") || food.optBoolean("is_free"))

    fun catalog(data: JSONObject): List<JSONObject> =
        candidates(data).map { food ->
            val row = JSONObject().put("food_name", foodName(food))
            for (key in listOf("food_id", "price", "closeness", "label", "is_free", "is_duoshan_exclusive")) {
                if (!food.isNull(key)) row.put(key, food.opt(key))
            }
            row
        }

    fun validate(foods: List<JSONObject>, id: Int, price: Int, paidConfirmed: Boolean): JSONObject {
        val food = foods.singleOrNull { it.optInt("food_id") == id && id > 0 }
        require(food != null) { "食物已变更，请重新选择" }
        require(!food.optBoolean("is_duoshan_exclusive")) { "多闪专属食物不可用" }
        require(price >= 0 && food.optInt("price", -1) == price) { "价格已变化，请重新确认" }
        require(if (price == 0) isFree(food) else paidConfirmed) { "请先确认火星花费" }
        return food
    }

    fun selectFree(data: JSONObject): JSONObject? =
        candidates(data).firstOrNull {
            isFree(it) && !it.optBoolean("is_duoshan_exclusive", false)
        }

    fun selectBest(data: JSONObject): JSONObject? =
        selectFree(data)
            ?: candidates(data).firstOrNull { !it.optBoolean("is_duoshan_exclusive", false) }
            ?: candidates(data).firstOrNull()

    fun foodName(food: JSONObject): String {
        val cfg = runCatching { JSONObject(food.optString("cfg")) }.getOrNull()
        return cfg?.optString("foodName").orEmpty()
            .ifBlank { food.optString("food_name") }
            .ifBlank { food.optString("name") }
    }

    private fun candidates(data: JSONObject): List<JSONObject> {
        val list = data.optJSONObject("food_info")?.optJSONArray("list") ?: return emptyList()
        val foods = mutableListOf<JSONObject>()
        for (index in 0 until list.length()) {
            val food = list.optJSONObject(index) ?: continue
            if (food.optInt("food_id", 0) <= 0) continue
            foods += food
        }
        return foods.sortedBy(::preferenceRank)
    }

    private fun preferenceRank(food: JSONObject): Int =
        when {
            food.optInt("food_id", 0) == PREFERRED_FOOD_ID -> 0
            foodName(food) == PREFERRED_FOOD_NAME -> 0
            else -> 1
        }
}

internal data class FeedSummary(
    val success: Int,
    val total: Int,
    val completed: Boolean,
    val balanceNotEnough: Boolean,
    val error: String?,
    val succeededIds: Set<String> = emptySet(),
    val failedIds: Set<String> = emptySet(),
)

internal object PetFeedPolicy {
    fun eligibleTargets(state: JSONObject, day: String, targets: List<String>, available: List<String>): List<String> {
        val fed = state.takeIf { it.optString("feedDay") == day }?.optJSONObject("feedResults")
        return targets.intersect(available.toSet()).filterNot { fed?.optBoolean(it) == true }
    }

    fun singleBody(food: JSONObject, exquisite: Boolean): JSONObject =
        JSONObject()
            .put("food_id", food.getInt("food_id"))
            .put("food_price", food.getInt("price"))
            .put("same_food_id", "")
            .put("is_post_free", false)
            .put("skip_post_free_check", false)
            .put("is_exquisite_image", exquisite)

    fun recordSingle(state: JSONObject, day: String, id: String, data: JSONObject) {
        check(data.optJSONObject("info") != null) { "喂养结果缺少 info，请先刷新核对，勿重复提交" }
        record(state, day, FeedSummary(1, 1, true, false, null, setOf(id)))
        data.optInt("balance_spark", -1).takeIf { it >= 0 }?.let {
            PetStatePolicy.pet(state, id)?.put("balanceSpark", it)
            if (id == PetStatePolicy.selectedShortId(state)) state.put("sparkBalance", it)
        }
    }

    fun record(state: JSONObject, day: String, result: FeedSummary) {
        if (result.succeededIds.isEmpty() && result.failedIds.isEmpty()) return
        val records = if (state.optString("feedDay") == day) state.optJSONObject("feedResults") else null
        val today = records ?: JSONObject()
        for (id in result.failedIds) if (!today.optBoolean(id)) today.put(id, false)
        for (id in result.succeededIds) today.put(id, true)
        state.put("feedDay", day).put("feedResults", today)
    }

    fun summarize(
        ids: List<String>,
        data: JSONObject,
    ): FeedSummary {
        val rets = data.optJSONArray("rets")
            ?: return FeedSummary(0, ids.size, false, false, "响应缺少 rets")
        val targets = ids.toSet()
        val succeeded = mutableSetOf<String>()
        val failed = mutableSetOf<String>()
        var balanceNotEnough = false
        var firstError: String? = null
        for (index in 0 until rets.length()) {
            val item = rets.optJSONObject(index) ?: continue
            val code = item.optInt("code", Int.MIN_VALUE)
            val convId = item.optString("conv_id")
            val feedInfo = item.optJSONObject("feed_info")
            if (convId in targets && code != Int.MIN_VALUE && code != 0) failed += convId
            if (code == 0 && convId in targets && feedInfo != null) {
                succeeded += convId
            } else if (code == 996001) {
                balanceNotEnough = true
            } else if (firstError == null) {
                firstError = "喂养未确认（返回码 $code）"
            }
        }
        val completed = firstError == null && succeeded.size == ids.size
        val error =
            if (completed) {
                null
            } else {
                firstError
                    ?: when {
                        balanceNotEnough -> "火星余额不足"
                        succeeded.isNotEmpty() -> "仅成功 ${succeeded.size}/${ids.size}"
                        else -> "无成功项"
                    }
            }
        return FeedSummary(succeeded.size, ids.size, completed, balanceNotEnough, error, succeeded, failed - succeeded)
    }
}

internal fun JSONArray?.objects(): List<JSONObject> =
    if (this == null) emptyList() else (0 until length()).mapNotNull { optJSONObject(it) }
