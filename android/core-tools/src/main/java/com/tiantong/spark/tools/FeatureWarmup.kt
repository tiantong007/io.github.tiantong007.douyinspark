package com.tiantong.spark.tools

import com.tiantong.spark.tools.core.ToolHostRuntime
import com.tiantong.spark.tools.core.ToolModLog
import com.tiantong.spark.tools.core.ResolvedCache
import com.tiantong.spark.tools.features.account.resolver.AccountResolver
import com.tiantong.spark.tools.features.comment.resolver.CommentResolver
import com.tiantong.spark.tools.features.im.resolver.ImResolver
import com.tiantong.spark.tools.features.interact.resolver.InteractResolver
import com.tiantong.spark.tools.features.notice.resolver.NoticeResolver
import com.tiantong.spark.tools.features.publish.resolver.PublishResolver
import com.tiantong.spark.tools.features.search.resolver.SearchResolver
import com.tiantong.spark.tools.features.video.resolver.VideoResolver

object FeatureWarmup {

    private const val MARK = "__adapted__"

    private val targets: List<Pair<String, () -> Any?>> =
        listOf(
            "account_switch" to { AccountResolver.resolveSwitchMethod() },
            "profile_fetch" to { AccountResolver.resolveProfileFetchMethod() },
            "video_detail" to { VideoResolver.resolveDetailMethod() },
            "comment_reply" to { CommentResolver.resolveReplyFetcher() },
            "search_provider" to { SearchResolver.resolveApiProvider() },
            "search_call" to { SearchResolver.resolveGenericCall() },
            "im_user_fetch" to { ImResolver.resolveUserFetch() },
            "publish_create_caller" to { PublishResolver.resolvePublishCaller() },
            "notice_mine_comment" to { NoticeResolver.resolveMineCommentMethod() },
            "notice_fetch" to { NoticeResolver.resolveFetchNoticeMethod() },
            "notice_api_holder" to { NoticeResolver.resolveApiHolderClass() },
            "notice_group_map" to { NoticeResolver.resolveGroupMapMethod() },
            "interact_digg" to { InteractResolver.resolveDiggMethod() },
        )

    fun warmUpIfNeeded() {
        val context = ToolHostRuntime.context ?: return
        val versionCode = ToolHostRuntime.versionCode
        val markKey = ResolvedCache.versionedKey(versionCode, MARK)
        if (ResolvedCache.load(context, markKey) != null) {
            ToolModLog.i("适配：当前版本已有适配记录，跳过")
            return
        }

        ToolModLog.i("适配：开始全量定位（${targets.size} 项）")
        var failed = 0
        targets.forEach { (name, resolve) ->
            runCatching { resolve() }
                .onSuccess {
                    if (it == null) {
                        failed++
                        ToolModLog.w("适配：$name 未定位到")
                    }
                }.onFailure {
                    failed++
                    ToolModLog.e("适配：$name 定位异常", it)
                }
        }

        ResolvedCache.save(context, markKey, BuildConfig.VERSION_NAME)
        ToolModLog.i("适配：完成 ${targets.size - failed}/${targets.size} 项")
    }
}
