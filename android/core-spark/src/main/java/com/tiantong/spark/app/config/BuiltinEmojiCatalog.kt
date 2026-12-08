package com.tiantong.spark.app.config

object BuiltinEmojiCatalog {

    private val CONTENT: Map<String, String> =
        mapOf(
            "续火花" to """{"danmaku_id":"","danmaku_text":"","display_name":"续火花","emoji_from":"lite","id":"0","emoji_source":"","emoji_type":"lite_emoji","height":100,"image_id":0,"image_type":"png","match_uid":"","message_reply_display_type":0,"package_id":0,"show_notice":false,"source_schema":"","resource_type":4,"sticker_type":12,"top_desc_scene_type":0,"top_desc_uid_match":"","updateConversationTime":true,"url":{"height":100,"data_size":0,"uri":"https://p11-sign.douyinpic.com/obj/im-resource/1687263281313-ts-e7bbade781abe88ab12e706e67?lk3s\u003d91c5b7cb\u0026x-expires\u003d1826161200\u0026x-signature\u003dMeMoJJnToGOJ%2BdDUy05x7wcKqB8%3D\u0026from\u003d2445653963\u0026s\u003dim_111\u0026se\u003dfalse\u0026sc\u003dimage\u0026biz_tag\u003daweme_im\u0026l\u003d202611141130529D44EC529AF2A0840C9D","url_list":["https://p11-sign.douyinpic.com/obj/im-resource/1687263281313-ts-e7bbade781abe88ab12e706e67?lk3s\u003d91c5b7cb\u0026x-expires\u003d1826161200\u0026x-signature\u003dMeMoJJnToGOJ%2BdDUy05x7wcKqB8%3D\u0026from\u003d2445653963\u0026s\u003dim_111\u0026se\u003dfalse\u0026sc\u003dimage\u0026biz_tag\u003daweme_im\u0026l\u003d202611141130529D44EC529AF2A0840C9D"],"width":100},"version":"2","width":100,"createdAt":0,"is_card":false,"msgHint":"","aweType":507}""",
        )

    fun content(name: String): String? = CONTENT[name.trim()]

    fun names(): List<String> = CONTENT.keys.toList()

    fun contentWithUrl(name: String, url: String): String? {
        if (name.isBlank() || url.isBlank()) return null
        val template = CONTENT.values.firstOrNull() ?: return null
        val root = runCatching { org.json.JSONObject(template) }.getOrNull() ?: return null
        val link = root.optJSONObject("url") ?: return null
        link.put("uri", url)
        link.put("url_list", org.json.JSONArray().put(url))
        root.put("display_name", name.trim())
        root.put("id", name.trim())
        return root.toString()
    }
}
