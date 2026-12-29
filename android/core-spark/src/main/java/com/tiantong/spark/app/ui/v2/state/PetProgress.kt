package com.tiantong.spark.app.ui.v2.state

import com.tiantong.spark.core.TimeFmt
import org.json.JSONObject
import java.util.Date

data class PetProgress(val fed: Boolean?, val played: Boolean?, val waiting: Int?) {
    companion object {
        fun read(state: JSONObject, id: String, today: String): PetProgress {
            val fed = if (state.optString("feedDay") == today) state.optJSONObject("feedResults")?.opt(id) as? Boolean else null
            val detail = state.optJSONObject("closenessByPet")?.optJSONObject(id)
            val at = detail?.optLong("behaviorsAt") ?: 0
            val rows = detail?.optJSONArray("behaviors")
            if (rows == null || rows.length() == 0 || at <= 0 || TimeFmt.fmt("yyyy-MM-dd", Date(at)) != today) {
                return PetProgress(fed, null, null)
            }
            val items = (0 until rows.length()).mapNotNull { rows.optJSONObject(it) }
            val played = items.firstOrNull { it.optInt("behavior_id") == 102 }?.let {
                it.optBoolean("is_claimable") || it.optLong("reward_ts") > 0
            }
            val waiting = if (items.size == rows.length() && items.all { it.opt("is_claimable") is Boolean })
                items.count { it.optBoolean("is_claimable") } else null
            return PetProgress(fed, played, waiting)
        }
    }
}
