package cn.edu.sicnu.scnujw.ui.qqchannel

import android.content.Intent
import android.net.Uri
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.viewmodel.compose.viewModel
import androidx.navigation.NavController
import cn.edu.sicnu.scnujw.core.qqchannel.QqComment
import cn.edu.sicnu.scnujw.core.qqchannel.QqPost
import cn.edu.sicnu.scnujw.ui.common.ScnuBadge
import cn.edu.sicnu.scnujw.ui.common.ScnuButtonVariant
import cn.edu.sicnu.scnujw.ui.common.ScnuChip
import cn.edu.sicnu.scnujw.ui.common.ScnuDataCard
import cn.edu.sicnu.scnujw.ui.common.ScnuDialog
import cn.edu.sicnu.scnujw.ui.common.ScnuGroup
import cn.edu.sicnu.scnujw.ui.common.ScnuNotice
import cn.edu.sicnu.scnujw.ui.common.ScnuNoticeTone
import cn.edu.sicnu.scnujw.ui.common.ScnuOption
import cn.edu.sicnu.scnujw.ui.common.ScnuOptionDialog
import cn.edu.sicnu.scnujw.ui.common.ScnuPage
import cn.edu.sicnu.scnujw.ui.common.ScnuPickerChip
import cn.edu.sicnu.scnujw.ui.common.ScnuPrimaryButton
import cn.edu.sicnu.scnujw.ui.common.ScnuResizableSplit
import cn.edu.sicnu.scnujw.ui.common.ScnuSegmented
import cn.edu.sicnu.scnujw.ui.common.ScnuTextField
import cn.edu.sicnu.scnujw.ui.common.rememberTwoPane
import cn.edu.sicnu.scnujw.ui.common.scnuTopInset
import cn.edu.sicnu.scnujw.ui.theme.ScnuSpace
import cn.edu.sicnu.scnujw.ui.theme.ScnuType

/**
 * QQ 频道（route `qqchannel`，2.2.0）。
 *
 * 只读：看本人已加入频道的子频道时间线、帖子详情与评论、互动通知，并可复制官方分享短链。
 * 平板沿用「左导航 / 右内容」的 2:8 双栏；手机是单列 + 顶部分段。
 */
@Composable
fun QqChannelScreen(
    nav: NavController,
    vm: QqChannelViewModel = viewModel(),
) {
    val ctx = LocalContext.current
    val twoPane = rememberTwoPane()
    var showGuildPicker by rememberSaveable { mutableStateOf(false) }
    // 2.2.10：子频道选择器。平板左栏仍有一列 chip，手机只能用这个弹层。
    var showChannelPicker by rememberSaveable { mutableStateOf(false) }
    val selectedGuild = remember(vm.guilds, vm.selectedGuildId) { vm.selectedGuild }

    LaunchedEffect(Unit) { vm.load(ctx) }

    ScnuPage(
        title = "QQ 频道",
        largeTitle = false,
        onBack = { nav.navigateUp() },
    ) { padding ->
        val root = Modifier.fillMaxSize().padding(padding)
        when {
            !vm.authorized -> UnauthorizedPane(
                vm = vm,
                modifier = root.padding(top = scnuTopInset()),
            )

            twoPane -> ScnuResizableSplit(
                id = "qqchannel",
                defaultFraction = 0.20f,
                minFraction = 0.16f,
                maxFraction = 0.42f,
                modifier = root.padding(top = scnuTopInset()),
                left = { QqRail(vm, onPickGuild = { showGuildPicker = true }) },
                right = {
                    QqContent(
                        vm = vm,
                        section = vm.section,
                        onOpenDetail = { vm.openDetail(ctx, it) },
                        onShare = { vm.loadShareUrl(ctx) },
                        onPickChannel = { showChannelPicker = true },
                    )
                },
            )

            else -> Column(root.padding(top = scnuTopInset())) {
                Row(
                    Modifier.fillMaxWidth().padding(horizontal = ScnuSpace.m, vertical = ScnuSpace.xs),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    ScnuPickerChip(
                        value = selectedGuild?.name ?: "选择频道",
                        onClick = { showGuildPicker = true },
                        enabled = vm.guilds.isNotEmpty(),
                    )
                    Spacer(Modifier.width(ScnuSpace.xs))
                    ScnuSegmented(
                        options = QqSection.entries,
                        selected = vm.section,
                        onSelect = { vm.selectSection(ctx, it) },
                        label = { it.label },
                        modifier = Modifier.weight(1f),
                    )
                }
                QqContent(
                    vm = vm,
                    section = vm.section,
                    onOpenDetail = { vm.openDetail(ctx, it) },
                    onShare = { vm.loadShareUrl(ctx) },
                    onPickChannel = { showChannelPicker = true },
                )
            }
        }
    }

    if (showGuildPicker) {
        ScnuOptionDialog(
            visible = true,
            title = "选择已加入的频道",
            options = vm.guilds.map { ScnuOption(id = it.id, label = it.name) },
            selected = vm.selectedGuildId,
            onSelect = { vm.selectGuild(ctx, it) },
            onDismissRequest = { showGuildPicker = false },
            emptyText = "没有可访问的频道",
        )
    }

    if (showChannelPicker) {
        ScnuOptionDialog(
            visible = true,
            title = "选择子频道",
            options = vm.channels.map { ScnuOption(id = it.id, label = it.name) },
            selected = vm.selectedChannelId,
            onSelect = { vm.selectChannel(ctx, it) },
            onDismissRequest = { showChannelPicker = false },
            emptyText = "这个频道下没有可访问的子频道",
        )
    }

    vm.detail?.let { post ->
        QqPostDetailDialog(
            post = post,
            comments = vm.detailComments,
            loading = vm.detailLoading,
            shareUrl = vm.shareUrl,
            draftComment = vm.draftComment,
            onDraftComment = { vm.draftComment = it },
            onComment = { vm.askComment() },
            onReply = { vm.askReply(it) },
            onReplyToReply = { parent, reply -> vm.askReplyToReply(parent, reply) },
            onLike = { vm.askLike(true) },
            onUnlike = { vm.askLike(false) },
            onLikeComment = { c, like -> vm.askLikeComment(c, like) },
            onLikeReply = { c, r, like -> vm.askLikeReply(c, r, like) },
            submitting = vm.submitting,
            onLoadShare = { vm.loadShareUrl(ctx) },
            onCopy = { text ->
                runCatching {
                    ctx.getSystemService(android.content.ClipboardManager::class.java)
                        .setPrimaryClip(android.content.ClipData.newPlainText("QQ 频道分享", text))
                    vm.showError("分享链接已复制")
                }
            },
            onOpen = { link ->
                runCatching { ctx.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(link))) }
            },
            onDismiss = { vm.closeDetail() },
        )
    }

    if (vm.composing) {
        QqComposeDialog(
            title = vm.draftTitle,
            content = vm.draftContent,
            channelName = vm.channels.firstOrNull { it.id == vm.selectedChannelId }?.name.orEmpty(),
            onTitle = { vm.draftTitle = it.take(150) },
            onContent = { vm.draftContent = it.take(5000) },
            onConfirm = { vm.askPublish() },
            onDismiss = { vm.closeComposer() },
        )
    }

    vm.pending?.let { request ->
        QqWriteConfirmDialog(
            request = request,
            submitting = vm.submitting,
            onConfirm = { vm.confirmWrite(ctx) },
            onDismiss = { vm.cancelWrite() },
        )
    }

    vm.writeNotice?.let { notice ->
        LaunchedEffect(notice) {
            kotlinx.coroutines.delay(2_000)
            vm.clearWriteNotice()
        }
    }

}

/* ─────────────────────────── 未授权 ─────────────────────────── */

@Composable
private fun UnauthorizedPane(
    vm: QqChannelViewModel,
    modifier: Modifier,
) {
    val ctx = LocalContext.current
    LazyColumn(
        modifier,
        contentPadding = PaddingValues(
            start = ScnuSpace.m,
            end = ScnuSpace.m,
            top = ScnuSpace.s,
            bottom = ScnuSpace.xl,
        ),
        verticalArrangement = Arrangement.spacedBy(ScnuSpace.s),
    ) {
        item("qq-auth") {
            ScnuGroup {
                Text(
                    "查看并参与你已加入的 QQ 频道",
                    style = ScnuType.RowTitle,
                    color = MaterialTheme.colorScheme.onSurface,
                )
                Spacer(Modifier.height(ScnuSpace.xxs))
                Text(
                    "使用 QQ 官方设备码授权；玩转川狮不收集 QQ 密码。授权后可以看频道内容，" +
                        "也可以发帖、评论、回复、点赞 —— 每次发送之前都会再问一次。不做后台轮询。",
                    style = ScnuType.Description,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                Spacer(Modifier.height(ScnuSpace.s))
                ScnuPrimaryButton(
                    text = if (vm.authorizing && vm.deviceCode == null) "正在准备授权…" else "授权 QQ 频道",
                    onClick = vm::beginAuthorization,
                    enabled = !vm.authorizing,
                    modifier = Modifier.fillMaxWidth(),
                )
                vm.verificationUri?.let { link ->
                    Spacer(Modifier.height(ScnuSpace.s))
                    Text(
                        "设备码：${vm.deviceCode.orEmpty()}",
                        style = ScnuType.RowTitle,
                        color = MaterialTheme.colorScheme.onSurface,
                    )
                    Text(
                        link,
                        style = ScnuType.Caption,
                        color = MaterialTheme.colorScheme.primary,
                        modifier = Modifier
                            .clip(RoundedCornerShape(6.dp))
                            .clickable {
                                runCatching {
                                    ctx.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(link)))
                                }.onFailure { vm.showError("无法打开浏览器，请手动打开授权链接") }
                            }
                            .padding(vertical = ScnuSpace.xxs),
                    )
                    Spacer(Modifier.height(ScnuSpace.xs))
                    Row(horizontalArrangement = Arrangement.spacedBy(ScnuSpace.xs)) {
                        ScnuPrimaryButton(
                            text = if (vm.authorizing) "检查中…" else "检查授权",
                            onClick = { vm.checkAuthorization(ctx) },
                            enabled = !vm.authorizing,
                            modifier = Modifier.weight(1f),
                        )
                        ScnuPrimaryButton(
                            text = "重新授权",
                            onClick = vm::beginAuthorization,
                            variant = ScnuButtonVariant.Secondary,
                            enabled = !vm.authorizing,
                            modifier = Modifier.weight(1f),
                        )
                    }
                }
            }
        }
        vm.error?.let { item("qq-auth-error") { ScnuNotice(it, tone = ScnuNoticeTone.Warning) } }
    }
}

/* ─────────────────────────── 平板左栏 ─────────────────────────── */

@Composable
private fun QqRail(vm: QqChannelViewModel, onPickGuild: () -> Unit) {
    val ctx = LocalContext.current
    LazyColumn(
        Modifier.fillMaxSize(),
        contentPadding = PaddingValues(
            start = ScnuSpace.m,
            end = ScnuSpace.m,
            top = ScnuSpace.s,
            bottom = ScnuSpace.xl,
        ),
        verticalArrangement = Arrangement.spacedBy(ScnuSpace.xs),
    ) {
        item("qq-rail-account") {
            Column {
                Text(
                    vm.nickname.ifBlank { "已授权" },
                    style = ScnuType.RowTitle,
                    color = MaterialTheme.colorScheme.onSurface,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
                Spacer(Modifier.height(ScnuSpace.xxs))
                ScnuPickerChip(
                    value = vm.selectedGuild?.name ?: "选择频道",
                    onClick = onPickGuild,
                    enabled = vm.guilds.isNotEmpty(),
                    modifier = Modifier.fillMaxWidth(),
                )
            }
        }
        item("qq-rail-sections") {
            Column(verticalArrangement = Arrangement.spacedBy(ScnuSpace.xxs)) {
                QqSection.entries.forEach { section ->
                    ScnuChip(
                        selected = vm.section == section,
                        onClick = { vm.selectSection(ctx, section) },
                        label = section.label,
                        modifier = Modifier.fillMaxWidth(),
                    )
                }
            }
        }
        if (vm.section == QqSection.PLAZA) {
            item("qq-rail-channels-title") {
                Text(
                    "子频道",
                    style = ScnuType.Caption,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.padding(top = ScnuSpace.s),
                )
            }
            items(vm.channels, key = { "ch-${it.id}" }) { channel ->
                ScnuChip(
                    selected = vm.selectedChannelId == channel.id,
                    onClick = { vm.selectChannel(ctx, channel.id) },
                    label = channel.name,
                    modifier = Modifier.fillMaxWidth(),
                )
            }
        }
        item("qq-rail-account-actions") {
            Column(
                Modifier.padding(top = ScnuSpace.s),
                verticalArrangement = Arrangement.spacedBy(ScnuSpace.xxs),
            ) {
                ScnuPrimaryButton(
                    text = if (vm.loadingGuilds) "读取中…" else "刷新频道",
                    onClick = { vm.refreshAll(ctx) },
                    enabled = !vm.loadingGuilds,
                    variant = ScnuButtonVariant.Text,
                )
                ScnuPrimaryButton(
                    text = "取消授权",
                    onClick = { vm.clearAuthorization(ctx) },
                    variant = ScnuButtonVariant.Text,
                )
            }
        }
    }
}

/* ─────────────────────────── 右栏 / 手机正文 ─────────────────────────── */

@Composable
private fun QqContent(
    vm: QqChannelViewModel,
    section: QqSection,
    onOpenDetail: (QqPost) -> Unit,
    onShare: () -> Unit,
    onPickChannel: () -> Unit,
) {
    Column(Modifier.fillMaxSize()) {
        // 写操作成功的一句话提示（2.2.9）：与错误共用同一个位置，2 秒后自己消失
        val notice = vm.writeNotice ?: vm.error
        val noticeTone = if (vm.writeNotice != null) ScnuNoticeTone.Info else ScnuNoticeTone.Warning
        notice?.let { message ->
            ScnuNotice(
                message,
                tone = noticeTone,
                modifier = Modifier.padding(horizontal = ScnuSpace.m, vertical = ScnuSpace.xxs),
            )
        }
        when (section) {
            QqSection.PLAZA -> PlazaContent(vm, onOpenDetail, onShare, onPickChannel)
            QqSection.SEARCH -> SearchContent(vm, onOpenDetail, onShare)
            QqSection.NOTICES -> NoticeContent(vm)
        }
    }
}

@Composable
private fun PlazaContent(
    vm: QqChannelViewModel,
    onOpenDetail: (QqPost) -> Unit,
    onShare: () -> Unit,
    onPickChannel: () -> Unit,
) {
    val ctx = LocalContext.current
    LazyColumn(
        Modifier.fillMaxSize(),
        contentPadding = PaddingValues(
            start = ScnuSpace.m,
            end = ScnuSpace.m,
            top = ScnuSpace.xs,
            bottom = ScnuSpace.xl,
        ),
        verticalArrangement = Arrangement.spacedBy(ScnuSpace.s),
    ) {
        if (vm.guildIntro.isNotBlank() || vm.joinHint.isNotBlank()) {
            item("qq-guild-info") {
                Column {
                    if (vm.guildIntro.isNotBlank()) {
                        Text(
                            vm.guildIntro,
                            style = ScnuType.Description,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            maxLines = 3,
                            overflow = TextOverflow.Ellipsis,
                        )
                    }
                    if (vm.joinHint.isNotBlank()) {
                        Spacer(Modifier.height(ScnuSpace.xxs))
                        Text(
                            "加入方式：${vm.joinHint}",
                            style = ScnuType.Caption,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                }
            }
        }
        item("qq-timeline-actions") {
            Row(verticalAlignment = Alignment.CenterVertically) {
                // 2.2.10：子频道切换原来只做在平板左栏，手机上根本没有入口，
                // 只能看默认的第一个子频道。这里换成统一的选择器，两个版式共用。
                ScnuPickerChip(
                    value = vm.channels.firstOrNull { it.id == vm.selectedChannelId }?.name
                        ?: "选择子频道",
                    onClick = onPickChannel,
                    enabled = vm.channels.size > 1,
                    modifier = Modifier.weight(1f),
                )
                ScnuPrimaryButton(
                    text = "发帖",
                    onClick = { vm.showComposer() },
                    enabled = vm.selectedChannelId != null && !vm.submitting,
                    variant = ScnuButtonVariant.Text,
                )
                ScnuPrimaryButton(
                    text = if (vm.loadingTimeline) "读取中…" else "刷新",
                    onClick = { vm.refreshTimeline(ctx) },
                    enabled = !vm.loadingTimeline,
                    variant = ScnuButtonVariant.Text,
                )
            }
        }
        if (vm.channels.isEmpty() && !vm.loadingTimeline) {
            item("qq-channels-empty") { Hint("这个频道下没有可访问的子频道。") }
        }
        if (vm.loadingTimeline && vm.timeline.isEmpty()) {
            item("qq-timeline-loading") { Hint("正在读取频道时间线…") }
        } else if (vm.timeline.isEmpty()) {
            item("qq-timeline-empty") { Hint("这个子频道暂时没有帖子。") }
        }
        items(vm.timeline, key = { "tl-${it.id}" }) { post ->
            PostCard(post, onOpen = { onOpenDetail(post) }, onShare = onShare)
        }
    }
}

@Composable
private fun SearchContent(
    vm: QqChannelViewModel,
    onOpenDetail: (QqPost) -> Unit,
    onShare: () -> Unit,
) {
    val ctx = LocalContext.current
    LazyColumn(
        Modifier.fillMaxSize(),
        contentPadding = PaddingValues(
            start = ScnuSpace.m,
            end = ScnuSpace.m,
            top = ScnuSpace.xs,
            bottom = ScnuSpace.xl,
        ),
        verticalArrangement = Arrangement.spacedBy(ScnuSpace.s),
    ) {
        item("qq-search") {
            ScnuGroup {
                ScnuTextField(
                    value = vm.query,
                    onValueChange = { vm.query = it.take(80) },
                    label = "搜索当前频道",
                    placeholder = "输入关键词",
                    enabled = vm.authorized && !vm.searching,
                    keyboardOptions = KeyboardOptions(imeAction = ImeAction.Search),
                )
                Spacer(Modifier.height(ScnuSpace.s))
                ScnuPrimaryButton(
                    text = if (vm.searching) "搜索中…" else "搜索",
                    onClick = { vm.search(ctx) },
                    enabled = !vm.searching && vm.query.isNotBlank(),
                    modifier = Modifier.fillMaxWidth(),
                )
            }
        }
        if (vm.searching) {
            item("qq-search-loading") { Hint("正在搜索…") }
        } else if (vm.hasSearched && vm.posts.isEmpty() && vm.error == null) {
            item("qq-search-empty") { Hint("没有匹配的帖子。") }
        }
        items(vm.posts, key = { "s-${it.id}" }) { post ->
            PostCard(post, onOpen = { onOpenDetail(post) }, onShare = onShare)
        }
    }
}

@Composable
private fun NoticeContent(vm: QqChannelViewModel) {
    val ctx = LocalContext.current
    LazyColumn(
        Modifier.fillMaxSize(),
        contentPadding = PaddingValues(
            start = ScnuSpace.m,
            end = ScnuSpace.m,
            top = ScnuSpace.xs,
            bottom = ScnuSpace.xl,
        ),
        verticalArrangement = Arrangement.spacedBy(ScnuSpace.s),
    ) {
        item("qq-notice-actions") {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(
                    "互动通知",
                    style = ScnuType.RowTitle,
                    color = MaterialTheme.colorScheme.onSurface,
                    modifier = Modifier.weight(1f),
                )
                ScnuPrimaryButton(
                    text = if (vm.loadingNotices) "读取中…" else "刷新",
                    onClick = { vm.refreshNotices(ctx) },
                    enabled = !vm.loadingNotices,
                    variant = ScnuButtonVariant.Text,
                )
            }
        }
        if (vm.loadingNotices && vm.notices.isEmpty()) {
            item("qq-notice-loading") { Hint("正在读取互动通知…") }
        } else if (vm.notices.isEmpty()) {
            item("qq-notice-empty") { Hint("暂时没有新的互动通知。") }
        }
        items(vm.notices, key = { n -> "n-${n.hashCode()}" }) { notice ->
            ScnuDataCard {
                if (notice.title.isNotBlank()) {
                    ScnuBadge(notice.title)
                    Spacer(Modifier.height(ScnuSpace.xxs))
                }
                Text(
                    notice.text,
                    style = ScnuType.Body,
                    color = MaterialTheme.colorScheme.onSurface,
                    maxLines = 4,
                    overflow = TextOverflow.Ellipsis,
                )
                if (notice.time.isNotBlank()) {
                    Spacer(Modifier.height(ScnuSpace.xxs))
                    Text(
                        notice.time,
                        style = ScnuType.Caption,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
            }
        }
    }
}

/* ─────────────────────────── 组件 ─────────────────────────── */

@Composable
private fun PostCard(post: QqPost, onOpen: () -> Unit, onShare: () -> Unit) {
    ScnuDataCard(
        onClick = onOpen,
        header = {
            Text(
                post.title,
                style = ScnuType.RowTitle,
                color = MaterialTheme.colorScheme.onSurface,
                maxLines = 2,
                overflow = TextOverflow.Ellipsis,
            )
        },
    ) {
        if (post.excerpt.isNotBlank()) {
            Text(
                post.excerpt,
                style = ScnuType.Body,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                maxLines = 3,
                overflow = TextOverflow.Ellipsis,
            )
        }
        Spacer(Modifier.height(ScnuSpace.xs))
        FlowRow(
            horizontalArrangement = Arrangement.spacedBy(ScnuSpace.xxs),
            verticalArrangement = Arrangement.spacedBy(ScnuSpace.xxs),
        ) {
            listOfNotNull(
                post.channel.takeIf { it.isNotBlank() },
                post.board.takeIf { it.isNotBlank() },
                post.time.takeIf { it.isNotBlank() },
                post.commentCount.takeIf { it > 0 }?.let { "$it 条评论" },
            ).forEach { ScnuBadge(it) }
        }
        Spacer(Modifier.height(ScnuSpace.xs))
        ScnuPrimaryButton(
            text = "分享",
            onClick = onShare,
            variant = ScnuButtonVariant.Text,
        )
    }
}

@Composable
private fun QqPostDetailDialog(
    post: QqPost,
    comments: List<QqComment>,
    loading: Boolean,
    shareUrl: String?,
    draftComment: String,
    onDraftComment: (String) -> Unit,
    onComment: () -> Unit,
    onReply: (QqComment) -> Unit,
    /** 回复某条回复（2.2.17）：父评论 + 被回复的那一条。 */
    onReplyToReply: (QqComment, QqComment) -> Unit,
    onLike: () -> Unit,
    onLikeComment: (QqComment, Boolean) -> Unit,
    onLikeReply: (QqComment, QqComment, Boolean) -> Unit,
    onUnlike: () -> Unit,
    submitting: Boolean,
    onLoadShare: () -> Unit,
    onCopy: (String) -> Unit,
    onOpen: (String) -> Unit,
    onDismiss: () -> Unit,
) {
    ScnuDialog(
        visible = true,
        onDismissRequest = onDismiss,
        title = post.title,
        message = null,
        confirmText = "关闭",
        onConfirm = onDismiss,
        contentHorizontalPadding = ScnuSpace.m,
    ) {
        Column(
            Modifier
                .fillMaxWidth()
                .heightIn(max = 460.dp)
                .padding(horizontal = ScnuSpace.m),
        ) {
            LazyColumn(
                Modifier.fillMaxWidth(),
                verticalArrangement = Arrangement.spacedBy(ScnuSpace.xs),
            ) {
                if (post.excerpt.isNotBlank()) {
                    item("detail-body") {
                        Text(
                            post.excerpt,
                            style = ScnuType.Body,
                            color = MaterialTheme.colorScheme.onSurface,
                        )
                    }
                }
                if (post.channel.isNotBlank() || post.time.isNotBlank()) {
                    item("detail-meta") {
                        Text(
                            listOf(post.channel, post.board, post.time)
                                .filter { it.isNotBlank() }.joinToString(" · "),
                            style = ScnuType.Caption,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                }
                item("detail-comments-title") {
                    Text(
                        if (loading) "正在读取评论…" else "评论 ${comments.size}",
                        style = ScnuType.RowTitle,
                        color = MaterialTheme.colorScheme.onSurface,
                        modifier = Modifier.padding(top = ScnuSpace.xs),
                    )
                }
                if (!loading && comments.isEmpty()) {
                    item("detail-comments-empty") { Hint("还没有评论。") }
                }
                items(comments, key = { "c-${it.hashCode()}" }) { comment ->
                    Column(
                        Modifier
                            .fillMaxWidth()
                            .padding(vertical = ScnuSpace.xxs),
                    ) {
                        Text(
                            comment.text,
                            style = ScnuType.Body,
                            color = MaterialTheme.colorScheme.onSurface,
                        )
                        if (comment.time.isNotBlank()) {
                            Text(
                                comment.time,
                                style = ScnuType.Caption,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                        }
                        comment.replies.forEach { reply ->
                            Row(verticalAlignment = Alignment.CenterVertically) {
                                Text(
                                    "· ${reply.text}",
                                    style = ScnuType.Caption,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                    modifier = Modifier
                                        .weight(1f)
                                        .padding(start = ScnuSpace.m, top = ScnuSpace.xxs),
                                )
                                // 2.2.10：回复也能点赞（do_like 的 5/6 档）
                                if (reply.id.isNotBlank() || reply.replyId.isNotBlank()) {
                                    // 2.2.17：回复也能被回复。原来这条链路在 ViewModel 里是死代码
                                    // （targetReplyId 恒为 null），界面上也没有入口。
                                    ScnuPrimaryButton(
                                        text = "回复",
                                        onClick = { onReplyToReply(comment, reply) },
                                        enabled = !submitting && draftComment.isNotBlank(),
                                        variant = ScnuButtonVariant.Text,
                                    )
                                    ScnuPrimaryButton(
                                        text = "赞",
                                        onClick = { onLikeReply(comment, reply, true) },
                                        enabled = !submitting,
                                        variant = ScnuButtonVariant.Text,
                                    )
                                    ScnuPrimaryButton(
                                        text = "取消",
                                        onClick = { onLikeReply(comment, reply, false) },
                                        enabled = !submitting,
                                        variant = ScnuButtonVariant.Text,
                                    )
                                }
                            }
                        }
                        if (comment.id.isNotBlank()) {
                            // 2.2.10：评论的三个动作并排一行（回复 + 赞 + 取消赞）。
                            // 之前只有「回复」一个，且文案还按 replyId 猜「回复这条回复」，
                            // 那条分支现在挪到 replies 里由每条回复自己承担。
                            Row(
                                verticalAlignment = Alignment.CenterVertically,
                                modifier = Modifier.padding(start = ScnuSpace.m, top = ScnuSpace.xxs),
                            ) {
                                ScnuPrimaryButton(
                                    text = "回复",
                                    onClick = { onReply(comment) },
                                    enabled = !submitting && draftComment.isNotBlank(),
                                    variant = ScnuButtonVariant.Text,
                                )
                                ScnuPrimaryButton(
                                    text = "赞",
                                    onClick = { onLikeComment(comment, true) },
                                    enabled = !submitting,
                                    variant = ScnuButtonVariant.Text,
                                )
                                ScnuPrimaryButton(
                                    text = "取消赞",
                                    onClick = { onLikeComment(comment, false) },
                                    enabled = !submitting,
                                    variant = ScnuButtonVariant.Text,
                                )
                            }
                        }
                    }
                }
                item("detail-actions") {
                    Spacer(Modifier.height(ScnuSpace.xs))
                    Row(horizontalArrangement = Arrangement.spacedBy(ScnuSpace.xs)) {
                        ScnuPrimaryButton(
                            text = "点赞",
                            onClick = onLike,
                            enabled = !submitting,
                            variant = ScnuButtonVariant.Secondary,
                            modifier = Modifier.weight(1f),
                        )
                        ScnuPrimaryButton(
                            text = "取消点赞",
                            onClick = onUnlike,
                            enabled = !submitting,
                            variant = ScnuButtonVariant.Text,
                            modifier = Modifier.weight(1f),
                        )
                    }
                    Spacer(Modifier.height(ScnuSpace.xs))
                    ScnuTextField(
                        value = draftComment,
                        onValueChange = { onDraftComment(it.take(5000)) },
                        label = "写评论",
                        placeholder = "只发到当前频道",
                        enabled = !submitting,
                    )
                    Spacer(Modifier.height(ScnuSpace.xxs))
                    ScnuPrimaryButton(
                        text = if (submitting) "发送中…" else "发表评论",
                        onClick = onComment,
                        enabled = !submitting && draftComment.isNotBlank(),
                        modifier = Modifier.fillMaxWidth(),
                    )
                }
                item("detail-share") {
                    Spacer(Modifier.height(ScnuSpace.xs))
                    if (shareUrl != null) {
                        Text(
                            shareUrl,
                            style = ScnuType.Caption,
                            color = MaterialTheme.colorScheme.primary,
                            modifier = Modifier
                                .clip(RoundedCornerShape(6.dp))
                                .clickable { onOpen(shareUrl) }
                                .padding(vertical = ScnuSpace.xxs),
                        )
                        Row(horizontalArrangement = Arrangement.spacedBy(ScnuSpace.xs)) {
                            ScnuPrimaryButton(
                                text = "复制链接",
                                onClick = { onCopy(shareUrl) },
                                variant = ScnuButtonVariant.Secondary,
                            )
                            ScnuPrimaryButton(
                                text = "在浏览器打开",
                                onClick = { onOpen(shareUrl) },
                                variant = ScnuButtonVariant.Text,
                            )
                        }
                    } else {
                        ScnuPrimaryButton(
                            text = "生成官方分享链接",
                            onClick = onLoadShare,
                            variant = ScnuButtonVariant.Secondary,
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun Hint(text: String) {
    Box(Modifier.fillMaxWidth().padding(vertical = ScnuSpace.m)) {
        Text(text, style = ScnuType.Description, color = MaterialTheme.colorScheme.onSurfaceVariant)
    }
}

/* ─────────────────────────── 写操作（2.2.9） ─────────────────────────── */

/**
 * 发帖编辑器。
 *
 * 标题可空（空时按「纯正文」发，`feed_type = 1`）；正文必填。
 * 不提供附图 —— 腾讯的帖子附图要先把图片上传到他们的图床，本端没有做，
 * 发图请到 QQ 频道里发（参考实现也是这么处理的）。
 */
@Composable
private fun QqComposeDialog(
    title: String,
    content: String,
    channelName: String,
    onTitle: (String) -> Unit,
    onContent: (String) -> Unit,
    onConfirm: () -> Unit,
    onDismiss: () -> Unit,
) {
    val cs = MaterialTheme.colorScheme
    ScnuDialog(
        visible = true,
        onDismissRequest = onDismiss,
        title = "发布到「${channelName.ifBlank { "当前子频道" }}」",
        message = "纯文字帖子；附图请到 QQ 频道里发。",
        confirmText = "下一步",
        onConfirm = onConfirm,
        dismissText = "取消",
        onDismiss = onDismiss,
        contentHorizontalPadding = ScnuSpace.m,
    ) {
        Column(
            Modifier.fillMaxWidth().padding(horizontal = ScnuSpace.m),
            verticalArrangement = Arrangement.spacedBy(ScnuSpace.xs),
        ) {
            ScnuTextField(
                value = title,
                onValueChange = onTitle,
                label = "标题（可留空）",
                error = if (title.length > 150) "标题最多 150 字" else null,
            )
            ScnuTextField(
                value = content,
                onValueChange = onContent,
                label = "正文（${content.length}/5000）",
                placeholder = "写点什么…",
                singleLine = false,
                minLines = 4,
                error = if (content.length > 5000) "正文最多 5000 字" else null,
            )
            Text(
                "发出后不能在应用里撤回，请确认内容。",
                style = ScnuType.Caption,
                color = cs.onSurfaceVariant,
            )
        }
    }
}

/** 二次确认。发出去撤不回，所以每次都问一句。 */
@Composable
private fun QqWriteConfirmDialog(
    request: cn.edu.sicnu.scnujw.core.qqchannel.QqWriteRequest,
    submitting: Boolean,
    onConfirm: () -> Unit,
    onDismiss: () -> Unit,
) {
    val cs = MaterialTheme.colorScheme
    ScnuDialog(
        visible = true,
        onDismissRequest = { if (!submitting) onDismiss() },
        title = "确认发送",
        message = null,
        confirmText = if (submitting) "发送中…" else "发送",
        onConfirm = onConfirm,
        confirmEnabled = !submitting,
        dismissText = "取消",
        onDismiss = onDismiss,
        contentHorizontalPadding = ScnuSpace.m,
    ) {
        Column(
            Modifier.fillMaxWidth().padding(horizontal = ScnuSpace.m),
            verticalArrangement = Arrangement.spacedBy(ScnuSpace.xs),
        ) {
            Text(
                request.label,
                style = ScnuType.RowSummary,
                color = cs.onSurface,
            )
            val body = when (request) {
                is cn.edu.sicnu.scnujw.core.qqchannel.QqWriteRequest.Publish -> request.content
                is cn.edu.sicnu.scnujw.core.qqchannel.QqWriteRequest.Comment -> request.content
                is cn.edu.sicnu.scnujw.core.qqchannel.QqWriteRequest.Reply -> request.content
                is cn.edu.sicnu.scnujw.core.qqchannel.QqWriteRequest.LikeFeed,
                is cn.edu.sicnu.scnujw.core.qqchannel.QqWriteRequest.LikeComment,
                is cn.edu.sicnu.scnujw.core.qqchannel.QqWriteRequest.LikeReply,
                -> ""
            }
            if (body.isNotBlank()) {
                Text(
                    body.take(400) + if (body.length > 400) "…" else "",
                    style = ScnuType.Body,
                    color = cs.onSurfaceVariant,
                )
            }
            Text(
                "内容会直接发到腾讯频道，发出后无法在应用里撤回。",
                style = ScnuType.Caption,
                color = cs.onSurfaceVariant,
            )
        }
    }
}
