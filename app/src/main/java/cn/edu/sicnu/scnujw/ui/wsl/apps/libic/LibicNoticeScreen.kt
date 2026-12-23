package cn.edu.sicnu.scnujw.ui.wsl.apps.libic

import android.text.method.LinkMovementMethod
import android.util.TypedValue
import android.widget.TextView
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import com.itos.coui.scroll.couiVerticalScroll
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.core.text.HtmlCompat
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import androidx.lifecycle.viewmodel.compose.viewModel
import androidx.navigation.NavController
import cn.edu.sicnu.scnujw.core.wsl.libic.LibicClient
import cn.edu.sicnu.scnujw.core.wsl.libic.Notice
import cn.edu.sicnu.scnujw.core.wsl.libic.decodeNoticeHtml
import cn.edu.sicnu.scnujw.ui.common.ScnuBadge
import cn.edu.sicnu.scnujw.ui.common.ScnuBadgeTone
import cn.edu.sicnu.scnujw.ui.common.ScnuDataCard
import cn.edu.sicnu.scnujw.ui.common.ScnuDivider
import cn.edu.sicnu.scnujw.ui.common.ScnuNotice
import cn.edu.sicnu.scnujw.ui.common.ScnuNoticeTone
import cn.edu.sicnu.scnujw.ui.common.ScnuPage
import cn.edu.sicnu.scnujw.ui.common.scnuTopInset
import cn.edu.sicnu.scnujw.ui.common.ScnuStateView
import cn.edu.sicnu.scnujw.ui.theme.ScnuGeometry
import cn.edu.sicnu.scnujw.ui.theme.ScnuSpace
import cn.edu.sicnu.scnujw.ui.theme.ScnuType
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.launch

/**
 * 图书馆通知详情（原生页，route `libic/notice/{id}`）。
 *
 * 列表页已经把 15 条通知整份拿回来了（`/news` 分页参数服务端不生效），所以详情优先读
 * [LibicNoticeCache]，避免再打一次限流接口；只有直达详情（或进程重建后缓存为空）才回源。
 *
 * 正文是 `content` 字段：2026 年的两条是**部分字符 base64 转义**的 HTML（`PA==` → `<` 等
 * 四个 token），[decodeNoticeHtml] 先解码（对纯 HTML 幂等），再交给 [HtmlCompat] 渲染。
 * 不要直接把转义串当 HTML 显示，也不要用正则逐段 base64 解码——实测会吞掉相邻字符。
 */
@Composable
fun LibicNoticeScreen(uuid: String, nav: NavController) {
    val vm: LibicNoticeViewModel = viewModel()
    LaunchedEffect(uuid) { vm.load(uuid) }

    ScnuPage(
        title = "图书馆通知",
        wideMaxWidth = 820.dp,
        onBack = { nav.navigateUp() },
        largeTitle = false,
    ) { padding ->
        Column(Modifier.fillMaxSize().padding(padding).padding(top = scnuTopInset())) {
            // 缓存里有正文时刷新失败：保留已显示的正文，只在顶部提示这次没更新成功
            if (vm.error != null && vm.notice != null) {
                Column(Modifier.padding(horizontal = ScnuGeometry.PageMargin)) {
                    ScnuNotice(text = vm.error, tone = ScnuNoticeTone.Error)
                }
            }
            when {
                vm.loading && vm.notice == null -> ScnuStateView(
                    title = "正在读取通知",
                    loading = true,
                )

                vm.error != null && vm.notice == null -> ScnuStateView(
                    title = "通知读取失败",
                    body = vm.error,
                    isError = true,
                    actionLabel = "重试",
                    onAction = { vm.load(uuid, force = true) },
                )

                vm.notice == null -> ScnuStateView(
                    title = "通知不存在",
                    body = "这条通知可能已被图书馆删除，或链接不完整。",
                    actionLabel = "返回",
                    onAction = { nav.navigateUp() },
                )

                else -> {
                    val notice = vm.notice!!
                    // 外层 Column 已有一个可选提示条兄弟节点：滚动体必须 weight(1f)，
                    // fillMaxSize 会占满父高再叠加提示条，正文末尾溢出屏幕。
                    Column(
                        Modifier
                            .weight(1f)
                            .fillMaxWidth()
                            .couiVerticalScroll(rememberScrollState())
                            .padding(horizontal = ScnuGeometry.PageMargin),
                    ) {
                        Spacer(Modifier.height(ScnuSpace.xs))
                        ScnuDataCard {
                            Spacer(Modifier.height(ScnuSpace.m))
                            Text(
                                notice.title.ifBlank { "无标题通知" },
                                style = ScnuType.SectionTitle.copy(fontSize = 24.sp, lineHeight = 32.sp),
                                color = MaterialTheme.colorScheme.onSurface,
                            )
                            Spacer(Modifier.height(ScnuSpace.xs))
                            NoticeMeta(notice)
                            Spacer(Modifier.height(ScnuSpace.m))
                            ScnuDivider(startIndent = 0.dp)
                            Spacer(Modifier.height(ScnuSpace.m))
                            NoticeHtml(notice.content)
                        }
                        Spacer(Modifier.height(ScnuSpace.xl))
                    }
                }
            }
        }
    }
}

@Composable
private fun NoticeMeta(notice: Notice) {
    val time = noticeTime(notice.gmtCreate)
    if (!notice.top && time.isBlank()) return
    Row(verticalAlignment = Alignment.CenterVertically) {
        if (notice.top) {
            ScnuBadge("置顶", tone = ScnuBadgeTone.Accent)
            if (time.isNotBlank()) Spacer(Modifier.width(ScnuSpace.xs))
        }
        if (time.isNotBlank()) {
            Text(
                time,
                style = ScnuType.Description,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
    }
}

/**
 * 通知正文：`HtmlCompat` 解析成 Spanned 后交给原生 [TextView]。
 *
 * 用 TextView 而不是 Compose 的 `fromHtml`，是因为这里要严格走 [HtmlCompat] 的标签映射
 * （标题、列表、引用、链接都由它产出 Span）；同时 `setTextIsSelectable` 让正文可复制。
 * 本页不加载网络图片：`<img>` 没有 ImageGetter 会被忽略，不引图片库也符合项目约定。
 */
@Composable
private fun NoticeHtml(raw: String) {
    // 客户端解析时已解码过一次（LibicClient.parseNotices）；这里再跑一遍是幂等的，
    // 让本页对「调用方直接传原始 content」也成立。
    val html = remember(raw) { decodeNoticeHtml(raw).trim() }
    if (html.isEmpty()) {
        Text(
            "这条通知没有正文。",
            style = ScnuType.Body,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
        return
    }
    val cs = MaterialTheme.colorScheme
    val spanned = remember(html) { HtmlCompat.fromHtml(html, HtmlCompat.FROM_HTML_MODE_COMPACT) }
    val textColor = cs.onSurface.toArgb()
    val linkColor = cs.primary.toArgb()
    // 正文 15/22（§7.8）：字号取 Body，行高按 22sp 折算
    val bodySize = ScnuType.Body.fontSize.value

    AndroidView(
        modifier = Modifier.fillMaxWidth(),
        factory = { context ->
            TextView(context).apply {
                setTextIsSelectable(true)
                // 顺序不能反：setTextIsSelectable 会把 MovementMethod 换成自带的
                movementMethod = LinkMovementMethod.getInstance()
                linksClickable = true
                includeFontPadding = false
                setPadding(0, 0, 0, 0)
                setLineSpacing(0f, 22f / bodySize.coerceAtLeast(1f))
                text = spanned
            }
        },
        update = { view ->
            view.setTextSize(TypedValue.COMPLEX_UNIT_SP, bodySize)
            view.setTextColor(textColor)
            view.setLinkTextColor(linkColor)
            view.text = spanned
        },
    )
}

class LibicNoticeViewModel : ViewModel() {
    var notice by mutableStateOf<Notice?>(null)
        private set
    var loading by mutableStateOf(false)
        private set
    var error by mutableStateOf<String?>(null)
        private set
    var hint by mutableStateOf<String?>(null)
        private set

    private var loadedUuid: String? = null

    fun load(uuid: String, force: Boolean = false) {
        if (loading) return
        if (!force && loadedUuid == uuid) return
        loadedUuid = uuid

        val cached = LibicNoticeCache.find(uuid)
        if (cached != null) {
            notice = cached
            error = null
            hint = null
            // 列表页刚拿到的数据就是最新的（同一进程内），不重复请求限流接口
            if (!force) return
        } else if (notice?.uuid != uuid) {
            // VM 可能被同一 route 的另一个 id 复用：换 id 时先清掉上一条的正文
            notice = null
        }

        loading = true
        error = null
        hint = null
        viewModelScope.launch {
            try {
                val list = libicWithRateRetry { LibicClient.news() }
                LibicNoticeCache.notices = list
                val fresh = list.firstOrNull { it.uuid == uuid }
                when {
                    fresh != null -> {
                        notice = fresh
                        error = null
                        hint = null
                    }
                    // 这次没返回这条：已有同 id 正文就先留着，只提示可能已过期，不让正文凭空消失
                    notice?.uuid == uuid -> {
                        error = "这条通知已不在通知列表中，内容可能已过期。"
                    }
                    else -> notice = null
                }
            } catch (e: CancellationException) {
                throw e
            } catch (e: Throwable) {
                // 已有正文时只做行内提示，正文继续显示
                error = libicErrorText(e)
                hint = libicErrorHint(e)
            } finally {
                loading = false
            }
        }
    }
}
