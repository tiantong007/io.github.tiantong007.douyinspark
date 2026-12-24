package com.tiantong.spark.host.aweme

import android.annotation.SuppressLint
import android.content.Context
import android.location.Location
import android.location.LocationManager
import com.tiantong.spark.core.HostRuntime
import com.tiantong.spark.core.ModLog
import com.tiantong.spark.core.Reflect
import org.json.JSONArray
import org.json.JSONObject
import java.util.Locale
import kotlin.math.roundToInt

object CurrentAwemeBridge {
    private const val CENTER = "com.ss.android.ugc.aweme.detail.arch.DetailFeedSingletonCenter"
    private const val VIDEO_URL_MODEL = "com.ss.android.ugc.aweme.feed.model.VideoUrlModel"
    private const val URL_MODEL = "com.ss.android.ugc.aweme.base.model.UrlModel"

    fun currentAwemeJson(): String {
        val aweme =
            findCurrentAweme()
                ?: return JSONObject()
                    .put("ok", false)
                    .put("error", "当前没有打开的作品详情页（请先点开一个作品再调用）")
                    .toString()
        return runCatching { toJson(aweme) }.getOrElse {
            ModLog.e("读取当前作品失败：${it.message}")
            JSONObject().put("ok", false).put("error", "读取失败：${it.message}").toString()
        }
    }

    private fun findCurrentAweme(): Any? {
        val center = runCatching { HostRuntime.hostClass(CENTER) }.getOrNull() ?: return null
        val outer =
            runCatching { center.getField("b").get(null) as? Map<*, *> }
                .getOrNull() ?: return null
        for (inner in outer.values) {
            val map = inner as? Map<*, *> ?: continue
            map["fake_cover_aweme"]?.let { return it }
        }
        return null
    }

    private fun toJson(aweme: Any): String = summaryOf(aweme).toString()

    fun summaryOf(aweme: Any): JSONObject {
        val out = JSONObject()
        out.put("ok", true)
        out.put("aid", Reflect.field(aweme, "aid")?.toString() ?: "")
        out.put("awemeId", (Reflect.field(aweme, "awemeId") ?: Reflect.field(aweme, "aid"))?.toString() ?: "")
        out.put("desc", Reflect.field(aweme, "desc")?.toString() ?: "")
        out.put("createTime", (Reflect.field(aweme, "createTime") as? Number)?.toLong() ?: 0L)
        out.put("awemeType", (Reflect.field(aweme, "awemeType") as? Number)?.toInt() ?: 0)
        (Reflect.field(aweme, "userDigg") as? Number)?.let { out.put("userDigg", it.toInt()) }
        (Reflect.field(aweme, "duration") as? Number)?.let { out.put("duration", it.toInt()) }
        (Reflect.field(aweme, "isAd") as? Boolean)?.let { if (it) out.put("isAd", true) }
        (Reflect.field(aweme, "shareUrl") as? String)?.takeIf { it.isNotEmpty() }?.let { out.put("shareUrl", it) }
        (Reflect.field(aweme, "distance") as? String)?.takeIf { it.isNotEmpty() }?.let { out.put("distance", it) }

        (Reflect.field(aweme, "author") as? Any)?.let { u ->
            val uid = Reflect.field(u, "uid")?.toString() ?: ""
            val secUid = Reflect.field(u, "secUid")?.toString() ?: ""
            val nickname = Reflect.field(u, "nickname")?.toString() ?: ""
            val author = JSONObject().put("uid", uid).put("secUid", secUid).put("nickname", nickname)
            (Reflect.field(u, "followerCount") as? Number)?.let { author.put("followerCount", it.toLong()) }
            (Reflect.field(u, "awemeCount") as? Number)?.let { author.put("awemeCount", it.toInt()) }
            (Reflect.field(u, "totalFavorited") as? Number)?.let { author.put("totalFavorited", it.toLong()) }
            out.put("author", author)
            out.put("uid", uid)
            out.put("secUid", secUid)
            out.put("nickname", nickname)
        }
        (Reflect.field(aweme, "statistics") as? Any)?.let { st -> statisticsOf(st)?.let { out.put("statistics", it) } }
        poiOf(aweme)?.let { out.put("poi", it) }
        musicOf(aweme)?.let { out.put("music", it) }
        textExtraOf(aweme)?.let { out.put("textExtra", it) }
        mediaOf(aweme)?.let { out.put("video", it) }
        imagesOf(aweme)?.let { out.put("images", it) }
        return out
    }

    private fun statisticsOf(target: Any): JSONObject? {
        val text = target.toString()
        val s = text.indexOf('{')
        val e = text.lastIndexOf('}')
        if (s < 0 || e <= s) return null
        val out = JSONObject()
        for (seg in text.substring(s + 1, e).split(",")) {
            val eq = seg.indexOf('=')
            if (eq <= 0) continue
            val key = seg.substring(0, eq).trim()
            val raw = seg.substring(eq + 1).trim().trim('\'')
            if (key.isEmpty() || raw.isEmpty() || raw == "null" || raw.contains('{')) continue
            val lv = raw.toLongOrNull()
            if (lv != null) out.put(key, lv) else out.put(key, raw)
        }
        return if (out.length() > 0) out else null
    }

    private fun parseDistanceMeters(raw: String): Int? {
        val s = raw.trim().lowercase()
        if (s.isEmpty()) return null
        val m = Regex("([0-9]+(?:\\.[0-9]+)?)\\s*(km|公里|千米|m|米)?").find(s) ?: return null
        val value = m.groupValues[1].toDoubleOrNull() ?: return null
        val km = m.groupValues[2] in setOf("km", "公里", "千米")
        val meters = if (km) value * 1000.0 else value
        return meters.roundToInt().takeIf { it >= 0 }
    }

    private fun serializedField(holder: Any, serializedName: String): Any? {
        val annName = "com.google.gson.annotations.SerializedName"
        for (f in Reflect.fieldsOf(holder.javaClass).values) {
            val ann = f.annotations.firstOrNull { a ->
                a.javaClass.name == annName || a.javaClass.interfaces.any { it.name == annName }
            } ?: continue
            val name = runCatching { ann.javaClass.getMethod("value").invoke(ann) as? String }.getOrNull()
            if (name == serializedName) return runCatching { f.get(holder) }.getOrNull()
        }
        return null
    }

    @SuppressLint("MissingPermission")
    private fun lastKnownLocation(): Location? {
        val ctx = HostRuntime.context ?: return null
        val lm = ctx.getSystemService(Context.LOCATION_SERVICE) as? LocationManager ?: return null
        var best: Location? = null
        for (provider in listOf(LocationManager.GPS_PROVIDER, LocationManager.NETWORK_PROVIDER, LocationManager.PASSIVE_PROVIDER, "fused")) {
            val loc = runCatching { lm.getLastKnownLocation(provider) }.getOrNull() ?: continue
            if (best == null || loc.time > best.time) best = loc
        }
        return best
    }

    private fun distanceFromCurrentLocation(latitude: Double, longitude: Double): Pair<Int, String>? {
        val loc = lastKnownLocation() ?: return null
        val results = FloatArray(1)
        Location.distanceBetween(loc.latitude, loc.longitude, latitude, longitude, results)
        val metersFloat = results[0]
        if (!metersFloat.isFinite() || metersFloat < 0f) return null
        val meters = metersFloat.roundToInt()
        val text = if (meters >= 1000) String.format(Locale.US, "%.1fkm", meters / 1000.0) else "${meters}m"
        return meters to text
    }

    private fun poiOf(aweme: Any): JSONObject? {
        val poi =
            Reflect.field(aweme, "poiStruct")
                ?: Reflect.field(aweme, "poiInfo")
                ?: Reflect.field(aweme, "poiAnchorStruct")
                ?: return null

        fun str(vararg names: String): String {
            for (n in names) {
                val v = Reflect.field(poi, n)?.toString()
                if (!v.isNullOrEmpty()) return v
            }
            return ""
        }

        val name = str("poiName", "name")
        val poiId = str("poiId", "id")
        val latitude = (Reflect.field(poi, "poiLatitude") as? Number)?.toDouble()
        val longitude = (Reflect.field(poi, "poiLongitude") as? Number)?.toDouble()
        var distance = str("distance")
        if (distance.isEmpty()) {
            distance = (Reflect.field(aweme, "distance") as? String)?.trim().orEmpty()
        }
        var distanceMeters = parseDistanceMeters(distance)
        if (distance.isEmpty() && latitude != null && longitude != null) {
            distanceFromCurrentLocation(latitude, longitude)?.let { (meters, text) ->
                distance = text
                distanceMeters = meters
            }
        }
        val city = str("poiBusinessAreaName", "city", "cityName")
        val area = str("poiOptionName")
        val addressObj = Reflect.field(poi, "address")
        val address = when (addressObj) {
            null -> str("address")
            is String -> addressObj
            else -> serializedField(addressObj, "address")?.toString()
                ?: serializedField(addressObj, "simple_addr")?.toString()
                ?: ""
        }
        if (name.isEmpty() && distance.isEmpty() && city.isEmpty() && poiId.isEmpty() && address.isEmpty()) return null

        return JSONObject().apply {
            put("poiName", name)
            put("poiId", poiId)
            put("distance", distance)
            distanceMeters?.let { put("distanceMeters", it) }
            put("city", city)
            if (area.isNotEmpty()) put("area", area)
            put("address", address)
            latitude?.let { put("latitude", it) }
            longitude?.let { put("longitude", it) }
            (Reflect.field(poi, "poiType") as? Number)?.toInt()?.takeIf { it != 0 }?.let { put("poiType", it) }
            (Reflect.field(poi, "poiRating") as? Number)?.toDouble()?.takeIf { it > 0 }?.let { put("rating", it) }
        }
    }

    private fun musicOf(aweme: Any): JSONObject? {
        val m = Reflect.field(aweme, "music") ?: return null
        val j = JSONObject()
        (Reflect.field(m, "id") as? Number)?.let { j.put("musicId", it.toLong()) }
        (Reflect.field(m, "mid") as? String)?.takeIf { it.isNotEmpty() }?.let { j.put("mid", it) }
        ((Reflect.field(m, "musicTitle") as? String)?.takeIf { it.isNotEmpty() }
            ?: (Reflect.field(m, "musicName") as? String))?.let { j.put("title", it) }
        (Reflect.field(m, "duration") as? Number)?.let { j.put("duration", it.toInt()) }
        (Reflect.field(m, "isOriginalSound") as? Boolean)?.let { j.put("isOriginalSound", it) }
        (Reflect.field(m, "authorName") as? String)?.takeIf { it.isNotEmpty() }?.let { j.put("authorName", it) }
        (Reflect.field(m, "ownerNickName") as? String)?.takeIf { it.isNotEmpty() }?.let { j.put("ownerNickName", it) }
        (Reflect.field(m, "playUrl") as? Any)?.let { u -> urlListOf(u)?.firstOrNull()?.let { j.put("playUrl", it) } }
        (Reflect.field(m, "coverLarge") as? Any)?.let { u -> urlListOf(u)?.firstOrNull()?.let { j.put("cover", it) } }
        (Reflect.field(m, "lrcUrl") as? String)?.takeIf { it.isNotEmpty() }?.let { j.put("lrcUrl", it) }
        return if (j.length() > 0) j else null
    }

    private fun textExtraOf(aweme: Any): JSONArray? {
        val list = Reflect.field(aweme, "textExtra") as? List<*> ?: return null
        val arr = JSONArray()
        for (item in list) {
            item ?: continue
            val tag = (Reflect.field(item, "hashTagName") as? String)?.takeIf { it.isNotEmpty() }
                ?: (Reflect.field(item, "hashtagname") as? String)?.takeIf { it.isNotEmpty() }
            val atUid = Reflect.field(item, "userId")?.toString()?.takeIf { it.isNotEmpty() }
            if (tag == null && atUid == null) continue
            val o = JSONObject()
            (Reflect.field(item, "type") as? Number)?.toInt()?.let { o.put("type", it) }
            tag?.let { o.put("hashtag", it) }
            atUid?.let {
                o.put("userId", it)
                (Reflect.field(item, "secUid") as? String)?.takeIf { s -> s.isNotEmpty() }?.let { s -> o.put("secUid", s) }
            }
            arr.put(o)
        }
        return if (arr.length() > 0) arr else null
    }

    private fun mediaOf(aweme: Any): JSONObject? {
        val video = Reflect.field(aweme, "video") ?: return null
        val play = JSONArray()
        val cover = JSONArray()
        val seenPlay = HashSet<String>()
        val seenCover = HashSet<String>()
        var cur: Class<*>? = video.javaClass
        while (cur != null && cur != Any::class.java) {
            for (f in cur.declaredFields) {
                if (java.lang.reflect.Modifier.isStatic(f.modifiers)) continue
                val tn = f.type.name
                val isPlay = tn == VIDEO_URL_MODEL
                val isCover = tn == URL_MODEL
                if (!isPlay && !isCover) continue
                f.isAccessible = true
                val holder = runCatching { f.get(video) }.getOrNull() ?: continue
                val urls = urlListOf(holder) ?: continue
                val target = if (isPlay) play else cover
                val seen = if (isPlay) seenPlay else seenCover
                for (u in urls) if (seen.add(u)) target.put(u)
            }
            cur = cur.superclass
        }
        val j = JSONObject()
        if (play.length() > 0) j.put("playUrls", play)
        if (cover.length() > 0) j.put("coverUrls", cover)
        return if (j.length() > 0) j else null
    }

    private fun imagesOf(aweme: Any): JSONArray? {
        val list = Reflect.field(aweme, "images") as? List<*> ?: return null
        val arr = JSONArray()
        for (img in list) {
            img ?: continue
            urlListOf(img)?.firstOrNull()?.let { arr.put(it) }
        }
        return if (arr.length() > 0) arr else null
    }

    private fun urlListOf(target: Any): List<String>? {
        val list = Reflect.field(target, "urlList") as? List<*> ?: return null
        return list.mapNotNull { it?.toString()?.takeIf { s -> s.isNotEmpty() } }.takeIf { it.isNotEmpty() }
    }
}
