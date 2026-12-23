package cn.edu.sicnu.scnujw.ui.qqchannel

import android.content.Context
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import cn.edu.sicnu.scnujw.core.qqchannel.QqChannelApi
import cn.edu.sicnu.scnujw.core.qqchannel.QqChannelException
import cn.edu.sicnu.scnujw.core.qqchannel.QqChannelRef
import cn.edu.sicnu.scnujw.core.qqchannel.QqChannelStore
import cn.edu.sicnu.scnujw.core.qqchannel.QqComment
import cn.edu.sicnu.scnujw.core.qqchannel.QqGuild
import cn.edu.sicnu.scnujw.core.qqchannel.QqNotice
import cn.edu.sicnu.scnujw.core.qqchannel.QqPost
import cn.edu.sicnu.scnujw.core.qqchannel.QqLikeTarget
import cn.edu.sicnu.scnujw.core.qqchannel.QqWritePlanner
import cn.edu.sicnu.scnujw.core.qqchannel.QqWriteRequest
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Job
import kotlinx.coroutines.launch
import java.util.UUID

/** QQ 频道页的三个工作区。 */
enum class QqSection(val label: String) {
    PLAZA("广场"),
    SEARCH("搜索"),
    NOTICES("通知"),
}

/**
 * QQ 频道的状态（2.2.0 只读；2.2.9 起可写）。
 *
 * **读**：本人已加入的频道、子频道时间线、帖子详情、评论、互动通知、官方分享短链。
 * **写**（2.2.9）：发帖、评论、回复、点赞 —— 只做这四种。
 * 删除、置顶、精华、禁言、加入/退出、改频道资料一律不做，也不做后台轮询。
 *
 * 写操作两段式：先 [askPublish] / [askComment] / [askReply] / [askLike] 生成
 * [pending]，界面弹确认；用户点确认才 [confirmWrite]。理由与 AI 的写工具相同 ——
 * 发出去就撤不回，不能因为手滑就发到几十人的频道里。
 */
class QqChannelViewModel : ViewModel() {
    var authorized by mutableStateOf(false)
        private set
    var authorizing by mutableStateOf(false)
        private set
    var loadingGuilds by mutableStateOf(false)
        private set
    var searching by mutableStateOf(false)
        private set
    var section by mutableStateOf(QqSection.PLAZA)
        private set

    var nickname by mutableStateOf("")
        private set
    var guilds by mutableStateOf<List<QqGuild>>(emptyList())
        private set
    var selectedGuildId by mutableStateOf<String?>(null)
        private set
    var guildIntro by mutableStateOf("")
        private set
    var channels by mutableStateOf<List<QqChannelRef>>(emptyList())
        private set
    var selectedChannelId by mutableStateOf<String?>(null)
        private set
    var timeline by mutableStateOf<List<QqPost>>(emptyList())
        private set
    var loadingTimeline by mutableStateOf(false)
        private set

    var query by mutableStateOf("")
    var posts by mutableStateOf<List<QqPost>>(emptyList())
        private set
    var hasSearched by mutableStateOf(false)
        private set

    var notices by mutableStateOf<List<QqNotice>>(emptyList())
        private set
    var loadingNotices by mutableStateOf(false)
        private set
    var noticesLoaded by mutableStateOf(false)
        private set

    var detail by mutableStateOf<QqPost?>(null)
        private set
    var detailComments by mutableStateOf<List<QqComment>>(emptyList())
        private set
    var detailLoading by mutableStateOf(false)
        private set
    var shareUrl by mutableStateOf<String?>(null)
        private set
    var joinHint by mutableStateOf("")
        private set

    /** 待确认的写操作（2.2.9）。null 表示没有弹窗。 */
    var pending by mutableStateOf<QqWriteRequest?>(null)
        private set
    var submitting by mutableStateOf(false)
        private set

    /** 发帖草稿（标题与正文）。 */
    var draftTitle by mutableStateOf("")
    var draftContent by mutableStateOf("")
    var composing by mutableStateOf(false)
        private set

    /** 评论 / 回复草稿（同一个输入框，按 [replyTarget] 区分）。 */
    var draftComment by mutableStateOf("")

    /** 正在回复的那条评论；null 表示发一级评论。 */
    var replyTarget by mutableStateOf<QqComment?>(null)
        private set

    /**
     * 详情弹层里那条帖子实际所属的子频道（2.2.10）。
     *
     * 与 [selectedChannelId] 不一定相同：搜索是全频道的，结果里任何一条都可能来自
     * 别的子频道。评论 / 回复 / 点赞都以它为目标，而不是「当前选中的那个」。
     */
    var detailChannelId by mutableStateOf<String?>(null)
        private set

    /** 写操作成功后的提示（一次性，界面上弹一条 Notice）。 */
    var writeNotice by mutableStateOf<String?>(null)
        private set

    var error by mutableStateOf<String?>(null)
        private set
    var verificationUri by mutableStateOf<String?>(null)
        private set
    var deviceCode by mutableStateOf<String?>(null)
        private set
    var pollReadyAtMillis by mutableStateOf(0L)
        private set

    private var token: String? = null
    private var deviceId: String? = null
    private var deviceExpiresAtMillis = 0L
    private var pollIntervalSeconds = 5
    private var loaded = false
    private var authJob: Job? = null

    val selectedGuild: QqGuild?
        get() = guilds.firstOrNull { it.id == selectedGuildId }

    val canCheckAuthorization: Boolean
        get() = deviceCode != null && System.currentTimeMillis() >= pollReadyAtMillis &&
            System.currentTimeMillis() < deviceExpiresAtMillis && !authorizing

    fun load(ctx: Context) {
        if (loaded) return
        loaded = true
        viewModelScope.launch {
            token = QqChannelStore.loadToken(ctx)
            authorized = !token.isNullOrBlank()
            if (authorized) refreshAll(ctx)
        }
    }

    fun selectSection(ctx: Context, next: QqSection) {
        section = next
        // 通知只在用户第一次切过去时拉一次，不做轮询。
        if (next == QqSection.NOTICES && authorized && !noticesLoaded) loadNotices(ctx)
    }

    /* ─────────────────────────── 授权 ─────────────────────────── */

    fun beginAuthorization() {
        if (authorizing) return
        authJob?.cancel()
        authJob = viewModelScope.launch {
            authorizing = true
            error = null
            posts = emptyList()
            hasSearched = false
            try {
                val id = UUID.randomUUID().toString()
                val code = QqChannelApi.requestDeviceCode(id)
                deviceId = code.deviceId
                deviceCode = code.deviceCode
                verificationUri = code.verificationUri
                pollIntervalSeconds = code.intervalSeconds
                deviceExpiresAtMillis = code.expiresAtMillis
                pollReadyAtMillis = System.currentTimeMillis() + pollIntervalSeconds * 1000L
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                error = safeMessage(e, "QQ 授权暂不可用")
            } finally {
                authorizing = false
            }
        }
    }

    fun checkAuthorization(ctx: Context) {
        val id = deviceId ?: return
        val code = deviceCode ?: return
        if (!canCheckAuthorization) {
            error = if (System.currentTimeMillis() >= deviceExpiresAtMillis) {
                "设备码已过期，请重新发起授权"
            } else {
                "请稍后再检查授权状态"
            }
            return
        }
        authJob?.cancel()
        authJob = viewModelScope.launch {
            authorizing = true
            error = null
            try {
                val result = QqChannelApi.pollDeviceToken(id, code)
                val value = result.token
                if (value.isNullOrBlank()) {
                    pollReadyAtMillis = System.currentTimeMillis() + pollIntervalSeconds * 1000L
                    error = if (result.status.contains("expired", ignoreCase = true)) {
                        "设备码已过期，请重新发起授权"
                    } else {
                        "尚未完成授权；在浏览器确认后再检查"
                    }
                } else if (!QqChannelStore.saveToken(ctx, value)) {
                    token = null
                    authorized = false
                    error = "设备安全存储不可用，未保存 QQ 授权"
                } else {
                    token = value
                    authorized = true
                    deviceCode = null
                    verificationUri = null
                    deviceId = null
                    deviceExpiresAtMillis = 0L
                    refreshAll(ctx)
                }
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                handleError(ctx, e)
            } finally {
                authorizing = false
            }
        }
    }

    fun clearAuthorization(ctx: Context) {
        QqChannelStore.clear(ctx)
        token = null
        authorized = false
        nickname = ""
        guilds = emptyList()
        selectedGuildId = null
        guildIntro = ""
        channels = emptyList()
        selectedChannelId = null
        timeline = emptyList()
        posts = emptyList()
        notices = emptyList()
        noticesLoaded = false
        detail = null
        detailComments = emptyList()
        shareUrl = null
        joinHint = ""
        query = ""
        hasSearched = false
        verificationUri = null
        deviceCode = null
        deviceId = null
        deviceExpiresAtMillis = 0L
        error = null
    }

    /* ─────────────────────────── 读取 ─────────────────────────── */

    fun refreshAll(ctx: Context) {
        val active = token ?: return
        viewModelScope.launch {
            loadingGuilds = true
            error = null
            try {
                nickname = runCatching { QqChannelApi.userInfo(active) }.getOrDefault("")
                guilds = QqChannelApi.listMyGuilds(active)
                val keep = selectedGuildId?.takeIf { id -> guilds.any { it.id == id } }
                selectedGuildId = keep ?: guilds.firstOrNull()?.id
                selectedGuildId?.let { loadGuild(ctx, it) }
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                handleError(ctx, e)
            } finally {
                loadingGuilds = false
            }
        }
    }

    fun selectGuild(ctx: Context, guildId: String) {
        if (guilds.none { it.id == guildId } || guildId == selectedGuildId) return
        selectedGuildId = guildId
        channels = emptyList()
        selectedChannelId = null
        timeline = emptyList()
        guildIntro = ""
        joinHint = ""
        posts = emptyList()
        notices = emptyList()
        noticesLoaded = false
        hasSearched = false
        viewModelScope.launch { loadGuild(ctx, guildId) }
    }

    private suspend fun loadGuild(ctx: Context, guildId: String) {
        val active = token ?: return
        loadingTimeline = true
        try {
            guildIntro = runCatching { QqChannelApi.guildInfo(active, guildId) }.getOrDefault("")
            joinHint = runCatching { QqChannelApi.joinSetting(active, guildId) }.getOrDefault("")
            channels = QqChannelApi.listChannels(active, guildId)
            val keep = selectedChannelId?.takeIf { id -> channels.any { it.id == id } }
            selectedChannelId = keep ?: channels.firstOrNull()?.id
            selectedChannelId?.let { loadTimeline(ctx, guildId, it) }
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            handleError(ctx, e)
        } finally {
            loadingTimeline = false
        }
    }

    fun selectChannel(ctx: Context, channelId: String) {
        val guildId = selectedGuildId ?: return
        if (channels.none { it.id == channelId }) return
        selectedChannelId = channelId
        viewModelScope.launch { loadTimeline(ctx, guildId, channelId) }
    }

    private suspend fun loadTimeline(ctx: Context, guildId: String, channelId: String) {
        val active = token ?: return
        loadingTimeline = true
        try {
            timeline = QqChannelApi.timeline(active, guildId, channelId)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            handleError(ctx, e)
        } finally {
            loadingTimeline = false
        }
    }

    fun refreshTimeline(ctx: Context) {
        val guildId = selectedGuildId ?: return
        val channelId = selectedChannelId ?: return
        viewModelScope.launch { loadTimeline(ctx, guildId, channelId) }
    }

    fun search(ctx: Context) {
        val activeToken = token
        val guildId = selectedGuildId
        val text = query.trim()
        if (activeToken.isNullOrBlank()) {
            authorized = false
            error = "请先授权 QQ 频道"
            return
        }
        if (guildId.isNullOrBlank()) {
            error = "请选择你已加入的频道"
            return
        }
        if (text.isBlank()) {
            error = "请输入搜索内容"
            return
        }
        if (searching) return
        viewModelScope.launch {
            searching = true
            hasSearched = true
            posts = emptyList()
            error = null
            try {
                posts = QqChannelApi.search(activeToken, guildId, text)
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                handleError(ctx, e)
            } finally {
                searching = false
            }
        }
    }

    private fun loadNotices(ctx: Context) {
        val active = token ?: return
        val guildId = selectedGuildId ?: return
        if (loadingNotices) return
        viewModelScope.launch {
            loadingNotices = true
            error = null
            try {
                notices = QqChannelApi.notices(active, guildId)
                noticesLoaded = true
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                handleError(ctx, e)
            } finally {
                loadingNotices = false
            }
        }
    }

    fun refreshNotices(ctx: Context) {
        noticesLoaded = false
        loadNotices(ctx)
    }

    fun openDetail(ctx: Context, post: QqPost) {
        val active = token ?: return
        val guildId = selectedGuildId ?: return
        detail = post
        // 2.2.10：帖子可能不属于「当前选中的子频道」—— 搜索是全频道的，
        // 结果里任何一条都可能来自别的子频道。写操作必须用帖子自己那一份，
        // 否则评论/点赞会被发到另一个子频道（服务端不报错，只是找不到目标）。
        detailChannelId = post.channelId.takeIf { id ->
            id.isNotBlank() && channels.any { it.id == id }
        } ?: selectedChannelId
        detailComments = emptyList()
        shareUrl = null
        error = null
        viewModelScope.launch {
            detailLoading = true
            try {
                detail = runCatching { QqChannelApi.feedDetail(active, guildId, post.feedId) }.getOrNull()
                    ?: post
                detailComments = runCatching { QqChannelApi.comments(active, guildId, post.feedId) }
                    .getOrDefault(emptyList())
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                error = safeMessage(e, "帖子详情读取失败")
            } finally {
                detailLoading = false
            }
        }
    }

    fun closeDetail() {
        detail = null
        detailChannelId = null
        detailComments = emptyList()
        shareUrl = null
    }

    fun loadShareUrl(ctx: Context) {
        val active = token ?: return
        val guildId = selectedGuildId ?: return
        val feedId = detail?.feedId ?: return
        viewModelScope.launch {
            error = null
            try {
                shareUrl = QqChannelApi.shareUrl(active, guildId, feedId)
                if (shareUrl == null) error = "这条帖子暂时没有可用的分享链接"
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                error = safeMessage(e, "分享链接生成失败")
            }
        }
    }

    /* ─────────────────────────── 写（2.2.9） ─────────────────────────── */

    fun showComposer() {
        composing = true
    }

    fun closeComposer() {
        composing = false
    }

    fun askPublish() {
        val guildId = selectedGuildId ?: return run { error = "请选择你已加入的频道" }
        val channelId = selectedChannelId ?: return run { error = "请选择一个子频道" }
        val title = draftTitle.trim()
        val content = draftContent.trim()
        val request = QqWriteRequest.Publish(
            guildId = guildId,
            channelId = channelId,
            title = title,
            content = content,
            channelName = channels.firstOrNull { it.id == channelId }?.name.orEmpty(),
        )
        QqWritePlanner.validate(request)?.let { error = it; return }
        pending = request
    }

    fun askComment() {
        val guildId = selectedGuildId ?: return
        val channelId = detailChannelId ?: return
        val post = detail ?: return
        val request = QqWriteRequest.Comment(
            guildId = guildId,
            channelId = channelId,
            feedId = post.feedId,
            content = draftComment.trim(),
            postTitle = post.title,
        )
        QqWritePlanner.validate(request)?.let { error = it; return }
        replyTarget = null
        pending = request
    }

    /**
     * 回复某条**顶层评论**（2.2.17 修）。
     *
     * 原来的写法「`comment.replyId` 非空且不等于 `comment.id` 时作为 targetReplyId」
     * **恒为 null**：解析器给每条回复设的是 `id = replyId = <回复 id>`，两者永远相等；
     * 而能点「回复」的只有顶层评论，它的 `replyId` 是空串。所以那个三元表达式
     * 一次也没生效过，「回复某条回复」形同虚设。
     *
     * 现在拆成两个入口：本函数回父评论（`targetReplyId = null`），
     * [askReplyToReply] 回某条回复。
     */
    fun askReply(comment: QqComment) = askReplyInternal(comment, targetReply = null)

    /**
     * 回复某条**回复**（2.2.17 补上的入口）。
     *
     * @param parent 这条回复所属的顶层评论 —— `commentId` 要填它，不是回复自己
     * @param reply 被回复的那一条
     */
    fun askReplyToReply(parent: QqComment, reply: QqComment) =
        askReplyInternal(parent, targetReply = reply)

    private fun askReplyInternal(parent: QqComment, targetReply: QqComment?) {
        val guildId = selectedGuildId ?: return
        val channelId = detailChannelId ?: return
        val post = detail ?: return
        if (parent.id.isBlank()) {
            error = "这条评论缺少 id，暂时无法回复"
            return
        }
        val request = QqWriteRequest.Reply(
            guildId = guildId,
            channelId = channelId,
            feedId = post.feedId,
            // 回复的回复也要挂回顶层评论：腾讯的 comment 引用认这条
            commentId = parent.id,
            content = draftComment.trim(),
            targetReplyId = targetReply?.id?.takeIf { it.isNotBlank() },
            targetUserId = (targetReply ?: parent).authorId.takeIf { it.isNotBlank() },
            postTitle = post.title,
        )
        QqWritePlanner.validate(request)?.let { error = it; return }
        replyTarget = targetReply ?: parent
        pending = request
    }

    /** 点赞帖子（2.2.10：走 `do_feed_prefer`）。 */
    fun askLike(like: Boolean) {
        val guildId = selectedGuildId ?: return
        val channelId = detailChannelId ?: return
        val post = detail ?: return
        val request = QqWriteRequest.LikeFeed(
            guildId = guildId,
            channelId = channelId,
            feedId = post.feedId,
            like = like,
            postTitle = post.title,
        )
        QqWritePlanner.validate(request)?.let { error = it; return }
        pending = request
    }

    /** 点赞某条评论（`do_like`，likeType 3/4）。 */
    fun askLikeComment(comment: QqComment, like: Boolean) {
        val guildId = selectedGuildId ?: return
        val channelId = detailChannelId ?: return
        val post = detail ?: return
        if (comment.id.isBlank()) {
            error = "这条评论缺少 id，暂时不能点赞"
            return
        }
        val request = QqWriteRequest.LikeComment(
            guildId = guildId,
            channelId = channelId,
            feedId = post.feedId,
            commentId = comment.id,
            like = like,
        )
        QqWritePlanner.validate(request)?.let { error = it; return }
        pending = request
    }

    /**
     * 点赞某条回复（`do_like`，likeType 5/6）。
     *
     * [comment] 是这条回复所属的一级评论 —— `do_like` 的 `comment` 与 `reply` 两路都要带。
     */
    fun askLikeReply(comment: QqComment, reply: QqComment, like: Boolean) {
        val guildId = selectedGuildId ?: return
        val channelId = detailChannelId ?: return
        val post = detail ?: return
        val replyId = reply.replyId.ifBlank { reply.id }
        if (comment.id.isBlank() || replyId.isBlank()) {
            error = "这条回复缺少 id，暂时不能点赞"
            return
        }
        val request = QqWriteRequest.LikeReply(
            guildId = guildId,
            channelId = channelId,
            feedId = post.feedId,
            commentId = comment.id,
            replyId = replyId,
            like = like,
        )
        QqWritePlanner.validate(request)?.let { error = it; return }
        pending = request
    }

    fun cancelWrite() {
        pending = null
        replyTarget = null
    }

    fun clearWriteNotice() {
        writeNotice = null
    }

    /**
     * 确认并执行。
     *
     * 提交前重算一次指纹：确认卡开着的这段时间里学生可能切了子频道、换了帖子，
     * 那时再按旧目标发出去就等于「发错了地方」。对不上就作废这次操作。
     */
    fun confirmWrite(ctx: Context) {
        val request = pending ?: return
        val active = token
        if (active.isNullOrBlank()) {
            pending = null
            authorized = false
            error = "请先授权 QQ 频道"
            return
        }
        // 目标必须仍可达：频道没被切走，子频道仍在列表里。
        //
        // 2.2.10：不再要求 channelId == selectedChannelId —— 详情弹层里的帖子可能来自
        // 另一个子频道（搜索是全频道的），那条才是正确的写入目标。真正该防的是
        // 「确认卡开着的这段时间里，目标从可写变成不可写」。
        if (request.guildId != selectedGuildId || channels.none { it.id == request.channelId }) {
            pending = null
            error = "频道已切换，这次操作没有发出去"
            return
        }
        if (submitting) return
        viewModelScope.launch {
            submitting = true
            error = null
            try {
                QqChannelApi.execute(active, request)
                writeNotice = successText(request)
                pending = null
                // 就地刷新：发帖回到时间线、评论刷新弹层，点赞不刷新（计数由下一次读取更新）
                when (request) {
                    is QqWriteRequest.Publish -> {
                        draftTitle = ""
                        draftContent = ""
                        composing = false
                        selectedChannelId?.let { loadTimeline(ctx, request.guildId, it) }
                    }

                    is QqWriteRequest.Comment, is QqWriteRequest.Reply -> {
                        draftComment = ""
                        replyTarget = null
                        detail?.let { post ->
                            detailComments = runCatching {
                                QqChannelApi.comments(active, request.guildId, post.feedId)
                            }.getOrDefault(detailComments)
                        }
                    }

                    is QqWriteRequest.LikeFeed, is QqWriteRequest.LikeComment, is QqWriteRequest.LikeReply -> Unit
                }
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                // 写失败不要把 pending 留着：学生会以为再点一次就好，实际会发两遍
                pending = null
                handleError(ctx, e)
            } finally {
                submitting = false
            }
        }
    }

    private fun successText(request: QqWriteRequest): String = when (request) {
        is QqWriteRequest.Publish -> "已发布到频道"
        is QqWriteRequest.Comment -> "评论已发出"
        is QqWriteRequest.Reply -> "回复已发出"
        // 三个点赞分支要分开写：Kotlin 不会为「多个 is 合在一支」做智能转换
        is QqWriteRequest.LikeFeed -> if (request.like) "已点赞" else "已取消点赞"
        is QqWriteRequest.LikeComment -> if (request.like) "已点赞这条评论" else "已取消点赞"
        is QqWriteRequest.LikeReply -> if (request.like) "已点赞这条回复" else "已取消点赞"
    }

    fun showError(message: String) {
        error = message
    }

    private fun handleError(ctx: Context, throwable: Throwable) {
        val qqError = throwable as? QqChannelException
        if (qqError?.authorizationRequired == true) {
            QqChannelStore.clear(ctx)
            token = null
            authorized = false
            guilds = emptyList()
            selectedGuildId = null
            posts = emptyList()
            timeline = emptyList()
            error = qqError.message ?: "QQ 授权已失效，请重新授权"
        } else {
            error = safeMessage(throwable, "QQ 频道查询失败")
        }
    }

    private fun safeMessage(throwable: Throwable, fallback: String): String =
        throwable.message?.takeIf { it.isNotBlank() && it.length <= 120 } ?: fallback
}
