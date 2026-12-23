package cn.edu.sicnu.scnujw.ui.wsl.apps

import android.content.Context
import android.widget.Toast
import androidx.compose.foundation.background
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import com.itos.coui.scroll.couiVerticalScroll
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import androidx.lifecycle.viewmodel.compose.viewModel
import androidx.navigation.NavController
import cn.edu.sicnu.scnujw.core.wsl.WslSessionStore
import cn.edu.sicnu.scnujw.core.wsl.supervision.SupervisionClient
import cn.edu.sicnu.scnujw.core.wsl.supervision.SupervisionDetail
import cn.edu.sicnu.scnujw.core.wsl.supervision.SupervisionException
import cn.edu.sicnu.scnujw.core.wsl.supervision.SupervisionPost
import cn.edu.sicnu.scnujw.core.wsl.supervision.SupervisionReply
import cn.edu.sicnu.scnujw.core.wsl.supervision.SupervisionType
import cn.edu.sicnu.scnujw.ui.common.CANCEL
import cn.edu.sicnu.scnujw.ui.common.NETWORK_HINT
import cn.edu.sicnu.scnujw.ui.common.RETRY
import cn.edu.sicnu.scnujw.ui.common.ScnuBadge
import cn.edu.sicnu.scnujw.ui.common.ScnuBadgeTone
import cn.edu.sicnu.scnujw.ui.common.ScnuButtonVariant
import cn.edu.sicnu.scnujw.ui.common.ScnuChip
import cn.edu.sicnu.scnujw.ui.common.ScnuCouiSwitch
import cn.edu.sicnu.scnujw.ui.common.ScnuDataCard
import cn.edu.sicnu.scnujw.ui.common.ScnuDialog
import cn.edu.sicnu.scnujw.ui.common.ScnuDivider
import cn.edu.sicnu.scnujw.ui.common.ScnuGroup
import cn.edu.sicnu.scnujw.ui.common.ScnuNotice
import cn.edu.sicnu.scnujw.ui.common.ScnuNoticeTone
import cn.edu.sicnu.scnujw.ui.common.ScnuPage
import cn.edu.sicnu.scnujw.ui.common.scnuTopInset
import cn.edu.sicnu.scnujw.ui.common.ScnuPrimaryButton
import cn.edu.sicnu.scnujw.ui.common.ScnuRow
import cn.edu.sicnu.scnujw.ui.common.ScnuSectionTitle
import cn.edu.sicnu.scnujw.ui.common.ScnuSegmented
import cn.edu.sicnu.scnujw.ui.common.ScnuStateView
import cn.edu.sicnu.scnujw.ui.common.ScnuTextField
import cn.edu.sicnu.scnujw.ui.common.ScnuTopTextAction
import cn.edu.sicnu.scnujw.ui.common.WSL_UNBOUND_HINT
import cn.edu.sicnu.scnujw.ui.theme.ScnuGeometry
import cn.edu.sicnu.scnujw.ui.theme.ScnuSpace
import cn.edu.sicnu.scnujw.ui.theme.ScnuType
import kotlinx.coroutines.launch

private const val PAGE_SIZE = 20

/** 服务不可用失败提示的统一句头：网络类尾接「请检查网络后重试」/ 服务端类尾接「请稍后重试」 */
private const val SERVICE_UNAVAILABLE_HEAD = "服务暂时不可用，"

/**
 * 服务监督（route `wsl/supervision`）：后勤投诉建议信息流。
 *
 * 版式：一级分类 chip → 意见流卡片（性质 / 分类 / 状态 / 正文两行 / 缩略图 / 作者时间）。
 * 全站 7000+ 条，服务端只支持「分类 + 页码」，**不支持关键词/性质/状态筛选**（传了也被忽略），
 * 所以筛选只能在当前页本地做，这里就只给一级分类 + 我的发布两个开关。
 *
 * 分页有坑：`page` 超过末页会被钳制到末页（返回同一页），不能靠「空数组」判断结束——
 * 用「本页首条 id 与上一页相同」来收尾。
 *
 * 逆向依据：工作区 `scnu-wsl/apps/supervision/API.md`。
 */
@Composable
fun SupervisionScreen(nav: NavController) {
    val ctx = LocalContext.current
    val vm: SupervisionViewModel = viewModel()
    val newPost: () -> Unit = { nav.navigate("wsl/supervision/new") }
    LaunchedEffect(Unit) { vm.load(ctx) }
    // 发帖成功返回时刷新列表（popBackStack 前写入 savedStateHandle）
    val refreshFlag by (nav.currentBackStackEntry?.savedStateHandle
        ?.getStateFlow("supervision_refresh", false)?.collectAsState() ?: remember { mutableStateOf(false) })
    LaunchedEffect(refreshFlag) {
        if (refreshFlag) {
            nav.currentBackStackEntry?.savedStateHandle?.set("supervision_refresh", false)
            vm.reloadNow(ctx)
        }
    }

    ScnuPage(
        title = "服务监督",
        subtitle = "后勤意见与回复",
        onBack = { nav.navigateUp() },
        actions = {
            ScnuTopTextAction(text = if (vm.mine) "看全部" else "我的发布", onClick = { vm.toggleMine(ctx) })
            ScnuTopTextAction(text = "发帖", onClick = newPost)
        },
    ) { padding ->
        Column(Modifier.fillMaxSize().padding(padding).padding(top = scnuTopInset())) {
            if (vm.topTypes.isNotEmpty()) {
                Row(
                    Modifier
                        .fillMaxWidth()
                        .horizontalScroll(rememberScrollState())
                        .padding(horizontal = ScnuGeometry.PageMargin),
                    horizontalArrangement = Arrangement.spacedBy(ScnuSpace.xs),
                ) {
                    vm.topTypes.forEach { type ->
                        ScnuChip(
                            selected = vm.typeId == type.id,
                            onClick = { vm.pickType(ctx, type.id) },
                            label = type.name,
                        )
                    }
                }
            }
            Box(Modifier.weight(1f).fillMaxWidth()) {
                when {
                    vm.loading && vm.posts.isEmpty() -> ScnuStateView(
                        title = "正在读取信息流",
                        loading = true,
                    )

                    vm.error != null && vm.posts.isEmpty() -> ScnuStateView(
                        title = "信息流读取失败",
                        body = listOfNotNull(vm.error, vm.hint).joinToString("\n"),
                        isError = true,
                        actionLabel = RETRY,
                        onAction = { vm.load(ctx, force = true) },
                    )

                    else -> SupervisionFeed(vm, ctx, newPost) { post ->
                        nav.navigate("wsl/supervision/${post.id}")
                    }
                }
            }
        }
    }
}

@Composable
private fun SupervisionFeed(
    vm: SupervisionViewModel,
    ctx: Context,
    newPost: () -> Unit,
    onOpen: (SupervisionPost) -> Unit,
) {
    Column(
        Modifier
            .fillMaxSize()
            .couiVerticalScroll(rememberScrollState())
            .padding(horizontal = ScnuGeometry.PageMargin),
        verticalArrangement = Arrangement.spacedBy(ScnuSpace.xs),
    ) {
        if (vm.loading && vm.posts.isNotEmpty()) {
            ScnuNotice("正在刷新信息流", tone = ScnuNoticeTone.Info)
        }
        if (vm.error != null && vm.posts.isNotEmpty()) {
            ScnuNotice(
                text = "刷新失败，下面是上次内容。",
                tone = ScnuNoticeTone.Warning,
                action = {
                    ScnuPrimaryButton(
                        text = RETRY,
                        onClick = { vm.reloadNow(ctx) },
                        variant = ScnuButtonVariant.Text,
                    )
                },
            )
        }
        if (vm.posts.isEmpty()) {
            ScnuStateView(
                title = if (vm.mine) "还没有发帖" else "这个分类暂时没有内容",
                body = if (vm.mine) "写下你的意见或建议。" else null,
                actionLabel = "发帖".takeIf { vm.mine },
                onAction = newPost.takeIf { vm.mine },
            )
        } else {
            Spacer(Modifier.height(ScnuSpace.xxs))
            vm.posts.forEach { post ->
                PostCard(post) { onOpen(post) }
            }
            if (!vm.reachedEnd) {
                ScnuPrimaryButton(
                    text = if (vm.loadingMore) "加载中" else "加载更多",
                    onClick = { vm.loadMore(ctx) },
                    enabled = !vm.loadingMore,
                    variant = ScnuButtonVariant.Secondary,
                    modifier = Modifier.fillMaxWidth(),
                )
            }
            Spacer(Modifier.height(ScnuSpace.l))
        }
    }
}

/** 意见流卡片：性质 / 分类 + 状态徽章 → 正文两行 → 缩略图 → 作者、时间、回复数。 */
@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun PostCard(post: SupervisionPost, onClick: () -> Unit) {
    val cs = MaterialTheme.colorScheme
    val meta = listOf(post.kind, post.topType, post.typeName)
        .filter { it.isNotBlank() }
        .joinToString(" / ")
    ScnuDataCard(
        onClick = onClick,
        header = {
            Text(
                meta,
                style = ScnuType.Caption,
                color = cs.onSurfaceVariant,
                modifier = Modifier.weight(1f),
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
            if (post.statusDesc.isNotBlank()) {
                Spacer(Modifier.width(ScnuSpace.xs))
                ScnuBadge(post.statusDesc, tone = statusTone(post.status))
            }
        },
    ) {
        Text(
            post.content,
            style = ScnuType.Body,
            color = cs.onSurface,
            maxLines = 2,
            overflow = TextOverflow.Ellipsis,
        )
        if (post.images.isNotEmpty()) {
            Spacer(Modifier.height(ScnuSpace.xs))
            FlowRow(
                Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(ScnuSpace.xs),
                verticalArrangement = Arrangement.spacedBy(ScnuSpace.xs),
            ) {
                post.images.take(3).forEach { url -> RemoteThumb(url, size = 72.dp) }
            }
        }
        Spacer(Modifier.height(ScnuSpace.xs))
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text(
                post.author,
                style = ScnuType.Caption,
                color = cs.onSurfaceVariant,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
            if (post.time.isNotBlank()) {
                Spacer(Modifier.width(ScnuSpace.xs))
                Text(post.time, style = ScnuType.Caption, color = cs.onSurfaceVariant, maxLines = 1)
            }
            Spacer(Modifier.weight(1f))
            if (post.comments > 0) {
                Text(
                    "${post.comments} 条回复",
                    style = ScnuType.Caption,
                    color = cs.onSurfaceVariant,
                    maxLines = 1,
                )
            }
        }
    }
}

/** 待回复（4）用 Accent，已回复 / 已办结与未知状态保持中性 */
private fun statusTone(status: Int): ScnuBadgeTone = when (status) {
    4 -> ScnuBadgeTone.Accent
    2, 5 -> ScnuBadgeTone.Neutral
    else -> ScnuBadgeTone.Neutral
}

@Composable
fun SupervisionDetailScreen(id: Int, nav: NavController) {
    val ctx = LocalContext.current
    val vm: SupervisionDetailViewModel = viewModel()
    LaunchedEffect(id) { vm.load(ctx, id) }

    ScnuPage(
        title = "意见详情",
        subtitle = "服务监督",
        onBack = { nav.navigateUp() },
    ) { padding ->
        Box(Modifier.fillMaxSize().padding(padding).padding(top = scnuTopInset())) {
            when {
                vm.loading && vm.detail == null -> ScnuStateView(
                    title = "正在读取详情",
                    loading = true,
                )

                vm.error != null && vm.detail == null -> ScnuStateView(
                    title = "详情读取失败",
                    body = vm.error,
                    isError = true,
                    actionLabel = RETRY,
                    onAction = { vm.load(ctx, id, force = true) },
                )

                vm.detail == null -> ScnuStateView(title = "没有详情数据")

                else -> SupervisionDetailContent(vm.detail!!)
            }
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun SupervisionDetailContent(detail: SupervisionDetail) {
    val cs = MaterialTheme.colorScheme
    val post = detail.post
    val official = detail.replies.count { it.isAdmin }
    val userReplies = detail.replies.size - official
    Column(
        Modifier
            .fillMaxSize()
            .couiVerticalScroll(rememberScrollState())
            .padding(horizontal = ScnuGeometry.PageMargin),
    ) {
        Spacer(Modifier.height(ScnuSpace.xs))
        ScnuGroup {
            Column(Modifier.padding(ScnuGeometry.CardInset)) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text(
                        listOf(post.kind, post.topType, post.typeName)
                            .filter { it.isNotBlank() }
                            .joinToString(" / "),
                        style = ScnuType.Caption,
                        color = cs.onSurfaceVariant,
                        modifier = Modifier.weight(1f),
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                    if (post.statusDesc.isNotBlank()) {
                        Spacer(Modifier.width(ScnuSpace.xs))
                        ScnuBadge(post.statusDesc, tone = statusTone(post.status))
                    }
                }
                Spacer(Modifier.height(ScnuSpace.xs))
                Text(post.content, style = ScnuType.Body, color = cs.onSurface)
                if (post.images.isNotEmpty()) {
                    Spacer(Modifier.height(ScnuSpace.xs))
                    FlowRow(
                        Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(ScnuSpace.xs),
                        verticalArrangement = Arrangement.spacedBy(ScnuSpace.xs),
                    ) {
                        post.images.forEach { url -> RemoteThumb(url, size = 96.dp) }
                    }
                }
                Spacer(Modifier.height(ScnuSpace.xs))
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text(post.author, style = ScnuType.Caption, color = cs.onSurfaceVariant, maxLines = 1)
                    if (post.time.isNotBlank()) {
                        Spacer(Modifier.width(ScnuSpace.xs))
                        Text(post.time, style = ScnuType.Caption, color = cs.onSurfaceVariant, maxLines = 1)
                    }
                    Spacer(Modifier.weight(1f))
                    if (post.comments > 0) {
                        Text(
                            "${post.comments} 条回复",
                            style = ScnuType.Caption,
                            color = cs.onSurfaceVariant,
                            maxLines = 1,
                        )
                    }
                }
            }
        }

        Spacer(Modifier.height(ScnuSpace.m))
        ScnuSectionTitle(
            title = "回复",
            count = when {
                detail.replies.isEmpty() -> "0 条"
                official > 0 && userReplies > 0 -> "${detail.replies.size} 条 · 官方 $official"
                official > 0 -> "${detail.replies.size} 条 · 官方"
                else -> "${detail.replies.size} 条"
            },
        )
        Spacer(Modifier.height(ScnuSpace.xs))
        ScnuGroup {
            if (detail.replies.isEmpty()) {
                Text(
                    "还没有回复，处理进展会在这里更新。",
                    style = ScnuType.RowSummary,
                    color = cs.onSurfaceVariant,
                    modifier = Modifier.padding(ScnuGeometry.CardInset),
                )
            } else {
                detail.replies.forEachIndexed { index, reply ->
                    if (index > 0) ScnuDivider()
                    ReplyRow(reply)
                }
            }
        }
        Spacer(Modifier.height(ScnuSpace.l))
    }
}

/**
 * 单条回复：官方回复用 AccentSoft 底 + 「官方回复」徽章，用户回复保持中性。
 * 回复按服务端 `processList` 的时间正序展示，不改变对话先后。
 */
@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun ReplyRow(reply: SupervisionReply) {
    val cs = MaterialTheme.colorScheme
    Column(
        Modifier
            .fillMaxWidth()
            .background(if (reply.isAdmin) cs.primaryContainer else cs.surface)
            .padding(horizontal = ScnuGeometry.CardInset, vertical = ScnuSpace.s),
    ) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            if (reply.isAdmin) {
                ScnuBadge("官方回复", tone = ScnuBadgeTone.Accent)
                Spacer(Modifier.width(ScnuSpace.xs))
            }
            Text(
                reply.name.ifBlank { if (reply.isAdmin) "后勤部门" else "匿名" },
                style = ScnuType.Label,
                color = if (reply.isAdmin) cs.primary else cs.onSurfaceVariant,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.weight(1f),
            )
            if (reply.time.isNotBlank()) {
                Spacer(Modifier.width(ScnuSpace.xs))
                Text(reply.time, style = ScnuType.Caption, color = cs.onSurfaceVariant, maxLines = 1)
            }
        }
        Spacer(Modifier.height(ScnuSpace.xxs))
        Text(reply.content, style = ScnuType.Body, color = cs.onSurface)
        if (reply.images.isNotEmpty()) {
            Spacer(Modifier.height(ScnuSpace.xs))
            FlowRow(
                Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(ScnuSpace.xs),
                verticalArrangement = Arrangement.spacedBy(ScnuSpace.xs),
            ) {
                reply.images.forEach { url -> RemoteThumb(url, size = 80.dp) }
            }
        }
    }
}

/* ─────────────────────── VM ─────────────────────── */

/**
 * 服务端异常 → 界面文案。
 *
 * `SupervisionException` 的 message 是后端给的中文（「投诉不存在」等），可以直出；
 * 但 §7.2 记录过服务端会把 .NET 空引用异常原文塞进 `Error`，所以这两类统一按登录态失效处理，
 * 其它 IO / 解析异常一律不外露英文原文。
 */
private fun supervisionErrorMessage(e: Throwable): String {
    if (e !is SupervisionException) return "${SERVICE_UNAVAILABLE_HEAD}请检查网络后重试。"
    val msg = e.message.orEmpty()
    return when {
        e.needReauth || "未登录" in msg || "未将对象" in msg ->
            "登录状态失效，请回到「川师微生活」重新检测。"
        msg.isBlank() -> "${SERVICE_UNAVAILABLE_HEAD}请稍后重试。"
        else -> msg
    }
}

private fun supervisionErrorHint(e: Throwable): String =
    if (e is SupervisionException && (e.needReauth || "未登录" in e.message.orEmpty())) {
        "需要在微信里打开一次「川师微生活 → 服务监督」。"
    } else {
        NETWORK_HINT
    }

class SupervisionViewModel : ViewModel() {
    var posts by mutableStateOf<List<SupervisionPost>>(emptyList())
        private set
    var topTypes by mutableStateOf<List<SupervisionType>>(emptyList())
        private set
    var loading by mutableStateOf(false)
        private set
    var loadingMore by mutableStateOf(false)
        private set
    var error by mutableStateOf<String?>(null)
        private set
    var hint by mutableStateOf<String?>(null)
        private set
    var typeId by mutableStateOf(0)
        private set
    var mine by mutableStateOf(false)
        private set
    var reachedEnd by mutableStateOf(false)
        private set

    private var token: Pair<String, Int>? = null
    private var page = 1
    private var lastFirstId = -1
    private var started = false
    private var reloadPending = false

    fun load(ctx: Context, force: Boolean = false) {
        if (loading) return
        if (started && !force) return
        started = true
        val session = WslSessionStore.load(ctx)
        if (session == null) {
            error = WSL_UNBOUND_HINT
            hint = "回到「川师微生活」页点「重新检测」。"
            return
        }
        loading = true
        error = null
        hint = null
        viewModelScope.launch {
            runCatching {
                val user = SupervisionClient.login(session.tenantCode, session.userCode)
                token = session.userCode to user.userId
                val types = SupervisionClient.types(session.userCode, user.userId)
                // 类型字典第一项是「全部」(id=0)，后面还跟着一条空名脏数据，必须过滤
                val first = SupervisionClient.posts(session.userCode, user.userId, typeId, 1, PAGE_SIZE, mine)
                types to first
            }.onSuccess { (allTypes, firstPage) ->
                topTypes = allTypes.filter { it.name.isNotBlank() }
                posts = firstPage
                page = 1
                lastFirstId = firstPage.firstOrNull()?.id ?: -1
                reachedEnd = firstPage.size < PAGE_SIZE
            }.onFailure { e ->
                error = supervisionErrorMessage(e)
                hint = supervisionErrorHint(e)
            }
            loading = false
            // 首次加载期间用户切了分类/范围：用最新筛选补一次
            if (reloadPending) {
                reloadPending = false
                reload(ctx)
            }
        }
    }

    fun pickType(ctx: Context, id: Int) {
        if (typeId == id) return
        typeId = id
        // 换分类时清掉旧列表，避免加载中新分类标题下还挂着上一分类的内容
        posts = emptyList()
        reload(ctx)
    }

    fun toggleMine(ctx: Context) {
        mine = !mine
        posts = emptyList()
        reload(ctx)
    }

    /** 供外部（发帖成功 / 行内重试）按当前分类与范围重拉第一页 */
    fun reloadNow(ctx: Context) {
        reload(ctx)
    }

    private fun reload(ctx: Context) {
        if (loading) {
            reloadPending = true
            return
        }
        val (openId, userId) = token ?: run {
            // 首次加载还没拿到 user_id 时，切分类/切范围不能静默失效
            load(ctx, force = true)
            return
        }
        loading = true
        error = null
        hint = null
        viewModelScope.launch {
            runCatching { SupervisionClient.posts(openId, userId, typeId, 1, PAGE_SIZE, mine) }
                .onSuccess {
                    posts = it
                    page = 1
                    lastFirstId = it.firstOrNull()?.id ?: -1
                    reachedEnd = it.size < PAGE_SIZE
                }
                .onFailure { e ->
                    error = supervisionErrorMessage(e)
                    hint = supervisionErrorHint(e)
                }
            loading = false
            if (reloadPending) {
                reloadPending = false
                reload(ctx)
            }
        }
    }

    fun loadMore(ctx: Context) {
        val (openId, userId) = token ?: return
        if (loadingMore || loading || reachedEnd) return
        loadingMore = true
        val next = page + 1
        viewModelScope.launch {
            runCatching { SupervisionClient.posts(openId, userId, typeId, next, PAGE_SIZE, mine) }
                .onSuccess { list ->
                    error = null
                    hint = null
                    // 越界会被钳制到末页：首条 id 与上一次相同 = 到底了
                    val duplicate = list.isNotEmpty() && list.first().id == lastFirstId
                    if (duplicate || list.isEmpty()) {
                        reachedEnd = true
                    } else {
                        posts = posts + list
                        lastFirstId = list.first().id
                        page = next
                        reachedEnd = list.size < PAGE_SIZE
                    }
                }
                .onFailure { e ->
                    // 翻页失败不清空已上屏内容，只把原因交给行内提示
                    error = supervisionErrorMessage(e)
                    hint = supervisionErrorHint(e)
                }
            loadingMore = false
        }
    }
}

class SupervisionDetailViewModel : ViewModel() {
    var detail by mutableStateOf<SupervisionDetail?>(null)
        private set
    var loading by mutableStateOf(false)
        private set
    var error by mutableStateOf<String?>(null)
        private set

    private var started = false

    fun load(ctx: Context, id: Int, force: Boolean = false) {
        if (loading) return
        if (started && !force) return
        started = true
        val session = WslSessionStore.load(ctx)
        if (session == null) {
            error = WSL_UNBOUND_HINT
            return
        }
        loading = true
        error = null
        viewModelScope.launch {
            runCatching {
                val user = SupervisionClient.login(session.tenantCode, session.userCode)
                SupervisionClient.detail(session.userCode, user.userId, id)
            }.onSuccess { detail = it }
                .onFailure { e -> error = supervisionErrorMessage(e) }
            loading = false
        }
    }
}

/* ─────────────────────── 发帖（纯文字） ─────────────────────── */

/**
 * 发帖（route `wsl/supervision/new`）。
 *
 * 版式：性质 / 分类 → 匿名 → 内容计数 → 发布确认。
 * 只做纯文字：带图要走微信 `wx.chooseImage → wx.uploadImage` 拿素材 serverId，原生端拿不到。
 * 性质只给「投诉 / 建议」——H5 也是硬编码这两个（数据里的「表扬」是后台分类，发帖页没这个选项）。
 */
@OptIn(ExperimentalLayoutApi::class)
@Composable
fun SupervisionComposeScreen(nav: NavController) {
    val ctx = LocalContext.current
    val vm: SupervisionComposeViewModel = viewModel()
    LaunchedEffect(Unit) { vm.load(ctx) }
    var confirm by remember { mutableStateOf(false) }

    ScnuPage(
        title = "发帖",
        subtitle = "服务监督",
        onBack = { nav.navigateUp() },
        largeTitle = false,
        bottomAction = {
            Box(Modifier.fillMaxWidth().imePadding()) {
                ScnuPrimaryButton(
                    text = if (vm.sending) "发布中" else "发布",
                    onClick = { confirm = true },
                    enabled = vm.canSubmit && !vm.sending,
                    modifier = Modifier.fillMaxWidth(),
                )
            }
        },
    ) { padding ->
        Column(
            Modifier
                .fillMaxSize()
                .padding(padding)
                .couiVerticalScroll(rememberScrollState()),
        ) {
            Column(Modifier.padding(horizontal = ScnuGeometry.PageMargin)) {
                Spacer(Modifier.height(scnuTopInset() + ScnuSpace.xs))
                ScnuNotice("发布后所有师生可见", tone = ScnuNoticeTone.Info)
                Spacer(Modifier.height(ScnuSpace.xs))
                ScnuNotice("暂时只收文字，不能配图", tone = ScnuNoticeTone.Warning)

                Spacer(Modifier.height(ScnuSpace.m))
                ScnuSectionTitle(title = "性质")
                Spacer(Modifier.height(ScnuSpace.xs))
                ScnuSegmented(
                    options = listOf(1, 2),
                    selected = vm.kind,
                    onSelect = { vm.pickKind(it) },
                    label = { if (it == 1) "投诉" else "建议" },
                )

                Spacer(Modifier.height(ScnuSpace.m))
                ScnuSectionTitle(title = "分类")
                Spacer(Modifier.height(ScnuSpace.xs))
                FlowRow(
                    Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(ScnuSpace.xs),
                    verticalArrangement = Arrangement.spacedBy(ScnuSpace.xxs),
                ) {
                    vm.topTypes.filter { it.name.isNotBlank() }.forEach { type ->
                        ScnuChip(
                            selected = vm.typeId == type.id,
                            onClick = { vm.pickType(type) },
                            label = type.name,
                        )
                    }
                }
                if (vm.secondTypes.isNotEmpty()) {
                    Spacer(Modifier.height(ScnuSpace.s))
                    Text(
                        "二级分类",
                        style = ScnuType.GroupTitle,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                    Spacer(Modifier.height(ScnuSpace.xxs))
                    FlowRow(
                        Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(ScnuSpace.xs),
                        verticalArrangement = Arrangement.spacedBy(ScnuSpace.xxs),
                    ) {
                        vm.secondTypes.filter { it.name.isNotBlank() }.forEach { type ->
                            ScnuChip(
                                selected = vm.secondId == type.id,
                                onClick = { vm.pickSecond(type) },
                                label = type.name,
                            )
                        }
                    }
                }

                Spacer(Modifier.height(ScnuSpace.m))
                ScnuGroup {
                    ScnuRow(
                        title = "匿名发布",
                        trailing = {
                            ScnuCouiSwitch(
                                checked = vm.anonymous,
                                onCheckedChange = { vm.anonymous = it },
                            )
                        },
                    )
                }

                Spacer(Modifier.height(ScnuSpace.m))
                ScnuTextField(
                    value = vm.content,
                    onValueChange = { if (it.length <= 300) vm.content = it },
                    label = "内容",
                    placeholder = "写清时间、地点和具体问题",
                    singleLine = false,
                    minLines = 5,
                )
                Text(
                    "${vm.content.length}/300",
                    style = ScnuType.Caption,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    textAlign = TextAlign.End,
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(top = ScnuSpace.xxs),
                )

                if (vm.error != null) {
                    Spacer(Modifier.height(ScnuSpace.xs))
                    ScnuNotice(vm.error, tone = ScnuNoticeTone.Error)
                }
                // 底部固定按钮占位
                Spacer(Modifier.height(96.dp))
            }
        }
    }

    if (confirm) {
        ScnuDialog(
            visible = true,
            onDismissRequest = { confirm = false },
            title = "确认发布",
            message = "分类：${vm.topName}${if (vm.secondName.isNotBlank()) " / ${vm.secondName}" else ""}\n" +
                "性质：${if (vm.kind == 1) "投诉" else "建议"}${if (vm.anonymous) "（匿名）" else ""}\n\n" +
                "发布后所有师生可见，应用内不能撤回。",
            confirmText = "发布",
            onConfirm = {
                confirm = false
                vm.submit(
                    onSuccess = {
                        Toast.makeText(ctx, "发布成功", Toast.LENGTH_SHORT).show()
                        nav.previousBackStackEntry?.savedStateHandle?.set("supervision_refresh", true)
                        nav.popBackStack()
                    },
                    onError = { message ->
                        Toast.makeText(ctx, message, Toast.LENGTH_SHORT).show()
                    },
                )
            },
            dismissText = CANCEL,
            onDismiss = { confirm = false },
            confirmEnabled = !vm.sending,
        )
    }
}

class SupervisionComposeViewModel : ViewModel() {
    var kind by mutableStateOf(1)
        private set
    var topTypes by mutableStateOf<List<SupervisionType>>(emptyList())
        private set
    var secondTypes by mutableStateOf<List<SupervisionType>>(emptyList())
        private set
    var typeId by mutableStateOf(0)
        private set
    var secondId by mutableStateOf(0)
        private set
    var anonymous by mutableStateOf(false)
    var content by mutableStateOf("")
    var sending by mutableStateOf(false)
        private set
    var error by mutableStateOf<String?>(null)
        private set

    val topName: String get() = topTypes.firstOrNull { it.id == typeId }?.name.orEmpty()
    val secondName: String get() = secondTypes.firstOrNull { it.id == secondId }?.name.orEmpty()
    val canSubmit: Boolean
        get() = typeId != 0 && content.trim().isNotEmpty() &&
            (secondTypes.isEmpty() || secondId != 0)

    private var token: Pair<String, Int>? = null

    fun load(ctx: Context) {
        val session = WslSessionStore.load(ctx) ?: run {
            error = WSL_UNBOUND_HINT
            return
        }
        viewModelScope.launch {
            runCatching {
                val user = SupervisionClient.login(session.tenantCode, session.userCode)
                token = session.userCode to user.userId
                SupervisionClient.types(session.userCode, user.userId)
            }.onSuccess { all ->
                // 「全部」是 id=0 的伪分类，发帖不能选；空名脏节点也过滤掉
                topTypes = all.filter { it.id != 0 && it.name.isNotBlank() }
            }.onFailure { error = supervisionErrorMessage(it) }
        }
    }

    fun pickKind(value: Int) { kind = value }

    fun pickType(type: SupervisionType) {
        typeId = type.id
        secondTypes = type.children.filter { it.name.isNotBlank() }
        secondId = 0
    }

    fun pickSecond(type: SupervisionType) { secondId = type.id }

    fun submit(onSuccess: () -> Unit, onError: (String) -> Unit) {
        val (openId, userId) = token ?: run {
            val message = "登录状态失效，请返回重试。"
            error = message
            onError(message)
            return
        }
        if (sending) return
        sending = true
        error = null
        viewModelScope.launch {
            runCatching {
                SupervisionClient.post(
                    openId = openId,
                    userId = userId,
                    categoryId = kind,
                    typeId = typeId,
                    secondTypeId = secondId,
                    content = content.trim(),
                    anonymous = anonymous,
                )
            }.onSuccess { onSuccess() }
                .onFailure { e ->
                    val message = supervisionErrorMessage(e)
                    error = message
                    onError(message)
                }
            sending = false
        }
    }
}
