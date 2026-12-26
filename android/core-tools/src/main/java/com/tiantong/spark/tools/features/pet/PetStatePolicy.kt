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
                patch.put(key, after.opt(key) ?: JSONObject.NULL)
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
    ): Boolean {
        val food = PetFoodPolicy.selectBest(data) ?: return false
        val stored = JSONObject(food.toString())
        val name = PetFoodPolicy.foodName(food)
        if (name.isNotBlank()) stored.put("food_name", name)
        state.put("food", stored)
        return true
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
        val out = JSONArray()
        for (index in 0 until rawPets.length()) {
            val pet = rawPets.optJSONObject(index) ?: continue
            val cached = toCachedPet(pet, displayNames) ?: continue
            out.put(cached)
        }
        if (out.length() == 0) return false
        state.put("pets", out)
        val selected = selectCachedShortId(out, preferred)
        if (selected.isBlank()) return true
        val previous = state.optString("selectedConversationShortId")
        if (selected != previous) state.remove("selectedConversationFullId")
        state.put("selectedConversationShortId", selected)
        val fullId = petFullId(out, selected)
        if (fullId.isNotBlank()) {
            state.put("selectedConversationFullId", fullId)
        } else {
            state.remove("selectedConversationFullId")
        }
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
                .put("level", image.optInt("level_num"))
                .put("totalSpark", image.optInt("total_spark"))
                .put("balanceSpark", image.optInt("balance_spark"))
                .put("levelTargetSpark", image.optInt("level_target_spark"))
                .put("avatarUrl", friend.optString("avatar_url"))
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
    ): Boolean {
        var changed = false
        home.optJSONObject("closeness")?.let { closeness ->
            if (closeness.has("total") && !closeness.isNull("total")) {
                state.put("closeness", closeness.optInt("total"))
                changed = true
            }
            if (closeness.has("level_num") && !closeness.isNull("level_num")) {
                state.put("levelNum", closeness.optInt("level_num"))
                changed = true
            }
            if (closeness.has("level_current") && !closeness.isNull("level_current")) {
                state.put("levelCurrent", closeness.optInt("level_current"))
                changed = true
            }
            if (closeness.has("level_target") && !closeness.isNull("level_target")) {
                state.put("levelTarget", closeness.optInt("level_target"))
                changed = true
            }
            closeness.optJSONArray("behavior_closeness")?.let {
                state.put("behaviorCloseness", it)
                changed = true
            }
        }
        home.optJSONObject("spark")?.let { spark ->
            if (spark.has("balance") && !spark.isNull("balance")) {
                state.put("sparkBalance", spark.optInt("balance"))
                changed = true
            }
        }
        return changed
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
    ): Map<String, String> {
        val byFullId = LinkedHashMap<String, String>()
        for (snapshot in snapshots) {
            val displayName = snapshot.remark.ifBlank { snapshot.name }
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

    fun isFree(food: JSONObject): Boolean = food.optInt("price", -1) == 0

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
)

internal object PetFeedPolicy {
    fun summarize(
        ids: List<String>,
        data: JSONObject,
    ): FeedSummary {
        val rets = data.optJSONArray("rets")
            ?: return FeedSummary(0, ids.size, false, false, "响应缺少 rets")
        val targets = ids.toSet()
        val succeeded = mutableSetOf<String>()
        var balanceNotEnough = false
        var firstError: String? = null
        for (index in 0 until rets.length()) {
            val item = rets.optJSONObject(index) ?: continue
            val code = item.optInt("code", Int.MIN_VALUE)
            val convId = item.optString("conv_id")
            val feedInfo = item.optJSONObject("feed_info")
            if (code == 0 && convId in targets && feedInfo != null) {
                succeeded += convId
            } else if (code == 996001) {
                balanceNotEnough = true
            } else if (firstError == null) {
                firstError = "conv=$convId code=$code ${item.optString("msg")}"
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
        return FeedSummary(succeeded.size, ids.size, completed, balanceNotEnough, error)
    }
}
