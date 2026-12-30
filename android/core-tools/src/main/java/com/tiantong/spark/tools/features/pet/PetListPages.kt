package com.tiantong.spark.tools.features.pet

import org.json.JSONArray
import org.json.JSONObject

internal object PetListPages {
    const val SIZE = 20
    class Incomplete : IllegalStateException("精灵名单分页未确认，保留原名单")

    fun load(fetch: (Int) -> JSONObject): JSONObject {
        val first = fetch(0)
        val rows = first.optJSONArray("pet_list") ?: return first
        if (rows.length() < SIZE) return first
        val ids = PetStatePolicy.petShortIds(rows).toMutableSet()
        val result = JSONArray(rows.toString())
        var offset = rows.length()
        while (true) {
            if (offset > 2000) throw Incomplete()
            val next = runCatching { fetch(offset).getJSONArray("pet_list") }.getOrElse { throw Incomplete() }
            if (next.length() == 0) break
            val before = ids.size
            for (row in next.objects()) {
                val id = row.optString("conversation_short_id")
                if (id.isNotBlank() && ids.add(id)) result.put(row)
            }
            if (before == ids.size) throw Incomplete()
            if (next.length() < SIZE) break
            offset += next.length()
        }
        return first.put("pet_list", result)
    }
}
