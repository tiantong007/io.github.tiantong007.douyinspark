package com.tiantong.spark.tools.features.publish.bridge

import com.tiantong.spark.tools.features.publish.model.PublishMention
import org.json.JSONArray
import org.json.JSONObject

object PublishFieldKit {
    private const val TYPE_MENTION = 0
    private const val TYPE_HASHTAG = 1
    private const val EMPTY_ARRAY = "[]"

    private val HASHTAG = Regex("#([^\\s#@]+)")

    private const val HASHTAG_SHAPE =
        """{"brand_status":0,"caption_end":0,"caption_start":0,"color":0,"custom_span_size":0,"is_hide_icon":false,"icon_horizontal_position":0,"icon_length":0,"icon_vertical_position":0,"extraParams":{"tag_source":"search"},"isBoldText":false,"isClickable":true,"is_commerce":false,"isIndexModified":false,"isInsertedLocally":false,"is_prior_hashtag":false,"star_atlas_tag":false,"music_id":0,"search_hide_words":0,"search_rank":0,"sticker_source":0,"sub_type":0,"tag_mention_need_fold":0,"type":1,"user_follow_status":0}"""

    private const val MENTION_SHAPE =
        """{"at_user_type":"","brand_status":0,"caption_end":0,"caption_start":0,"color":0,"custom_span_size":0,"is_hide_icon":false,"icon_horizontal_position":0,"icon_length":0,"icon_vertical_position":0,"isBoldText":false,"isClickable":true,"is_commerce":false,"isIndexModified":false,"isInsertedLocally":false,"is_prior_hashtag":false,"star_atlas_tag":false,"music_id":0,"search_hide_words":0,"search_rank":0,"sticker_source":0,"sub_type":0,"tag_mention_need_fold":0,"type":0,"user_follow_status":0}"""

    fun applyText(
        fields: MutableMap<String, String>,
        text: String,
        title: String,
        mentions: List<PublishMention>,
    ) {
        val fullText = if (title.isBlank()) text else "$title $text"
        fields["text"] = fullText
        fields["create_aweme_text"] = text
        fields["caption"] = text

        fields["create_aweme_title"] = title
        fields["item_title"] = title
        fields["text_extra"] = buildTextExtra(fullText, mentions)
    }

    fun applyStory(
        fields: MutableMap<String, String>,
        isStory: Boolean,
    ) {
        if (!isStory) {
            fields.remove("is_story")
            fields.remove("is_25_story")
            fields.remove("story_comment_permission")
            return
        }
        fields["is_story"] = "1"
        fields["is_25_story"] = "1"
        fields["story_comment_permission"] = "1"
        fields["download_type"] = "3"
        fields["item_duet"] = "1"
        fields["item_share"] = "1"
        fields["publish_insert_tab"] = "2"
    }

    fun applyMusic(
        fields: MutableMap<String, String>,
        musicId: String?,
    ) {
        if (musicId.isNullOrBlank()) {
            fields.remove("music_id")
            fields["music_selected_from"] = "original"
            fields["music_edited_from"] = "none"
            fields["music_begin_time"] = "0"
            fields["music_end_time"] = "0"
            fields["is_music_looped"] = "0"
            fields["image_album_music_info"] = """{"begin_time":0,"end_time":0,"volume":0}"""
            fields.remove("music_volume")
            fields.remove("real_music_volume")
            fields.remove("origin_volume")
            fields.remove("real_origin_volume")
            return
        }
        fields["music_id"] = musicId
        fields["music_selected_from"] = "edit_page_auto_load"
    }

    private fun buildTextExtra(
        fullText: String,
        mentions: List<PublishMention>,
    ): String {
        val located = ArrayList<Pair<Int, JSONObject>>()
        for (match in HASHTAG.findAll(fullText)) {
            val entity = JSONObject(HASHTAG_SHAPE)
            entity.put("hashtag_name", match.groupValues[1])
            entity.put("start", match.range.first)
            entity.put("end", match.range.last + 1)
            located.add(match.range.first to entity)
        }
        for (mention in mentions) {
            val token = "@${mention.nickname}"
            val start = fullText.indexOf(token)
            if (start < 0) continue
            val entity = JSONObject(MENTION_SHAPE)
            entity.put("user_id", mention.uid)
            entity.put("sec_uid", mention.secUid)
            entity.put("start", start)
            entity.put("end", start + token.length)
            located.add(start to entity)
        }

        if (located.isEmpty()) return EMPTY_ARRAY
        located.sortBy { it.first }
        val result = JSONArray()
        for ((_, entity) in located) result.put(entity)
        return result.toString()
    }
}
