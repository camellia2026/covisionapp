package cn.edu.sicnu.scnujw.ui.print

import android.content.ClipData
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.util.Log
import android.webkit.WebView
import android.widget.Toast
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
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
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import androidx.lifecycle.viewmodel.compose.viewModel
import androidx.navigation.NavController
import cn.edu.sicnu.scnujw.core.diag.Diag
import cn.edu.sicnu.scnujw.core.jw.JwClient
import cn.edu.sicnu.scnujw.core.jw.NoPrintableProofException
import cn.edu.sicnu.scnujw.core.jw.PrintFilter
import cn.edu.sicnu.scnujw.core.jw.ProofParseException
import cn.edu.sicnu.scnujw.core.jw.SchoolProof
import cn.edu.sicnu.scnujw.core.jw.fetchProofPage
import cn.edu.sicnu.scnujw.ui.common.DataIssue
import cn.edu.sicnu.scnujw.ui.common.ScnuButtonVariant
import cn.edu.sicnu.scnujw.ui.common.ScnuNotice
import cn.edu.sicnu.scnujw.ui.common.ScnuNoticeTone
import cn.edu.sicnu.scnujw.ui.common.ScnuOption
import cn.edu.sicnu.scnujw.ui.common.ScnuOptionDialog
import cn.edu.sicnu.scnujw.ui.common.ScnuPage
import cn.edu.sicnu.scnujw.ui.common.ScnuPickerChip
import cn.edu.sicnu.scnujw.ui.common.ScnuPrimaryButton
import cn.edu.sicnu.scnujw.ui.common.ScnuStateView
import cn.edu.sicnu.scnujw.ui.common.dataIssueOf
import cn.edu.sicnu.scnujw.ui.common.dataIssueShort
import cn.edu.sicnu.scnujw.ui.common.issueCopy
import cn.edu.sicnu.scnujw.ui.common.scnuTopInset
import cn.edu.sicnu.scnujw.ui.common.staleNotice
import cn.edu.sicnu.scnujw.ui.theme.ScnuGeometry
import cn.edu.sicnu.scnujw.ui.theme.ScnuSpace
import cn.edu.sicnu.scnujw.ui.theme.ScnuType
import com.itos.coui.effect.couiButtonFeedback
import com.itos.coui.theme.CouiTheme
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.launch

/**
 * 证明详情：筛选项切换 → 重新取页 → 离线预览 → 保存 PDF。
 *
 * 与按天缓存的数据页不同，证明页**不缓存**（正文含姓名/学号/身份证号等 PII），
 * 也不接 ScnuResumeRefresh：回前台自动重拉等于在用户不知情时重复请求个人数据。
 *
 * 预览就绪由 WebView 回调决定（[renderToken] 递增触发重新渲染），
 * 只有 previewReady 为 true 时才允许保存，避免截图到空白页。
 */
class ProofViewModel : ViewModel() {
    var proof by mutableStateOf<SchoolProof?>(null)
        private set

    var loading by mutableStateOf(false)
        private set

    /** 已完成一次加载（成功或已落到某种终态）；用于区分首屏整页加载与刷新条 */
    var loaded by mutableStateOf(false)
        private set

    var html by mutableStateOf("")
        private set
    var baseUrl by mutableStateOf("")
        private set
    var landscape by mutableStateOf(false)
        private set
    var filters by mutableStateOf<List<PrintFilter>>(emptyList())
        private set
    var selected by mutableStateOf<Map<String, String>>(emptyMap())
        private set
    var empty by mutableStateOf(false)
        private set
    var noProof by mutableStateOf(false)
        private set
    var templateChanged by mutableStateOf(false)
        private set
    var unknownProof by mutableStateOf(false)
        private set
    var issue by mutableStateOf<DataIssue?>(null)
        private set
    var notice by mutableStateOf<String?>(null)
        private set

    /** 离线 HTML 已在 WebView 中绘制完成（保存按钮的可用前提） */
    var previewReady by mutableStateOf(false)
        private set

    /** 每次成功取页递增，让 WebView 重新 loadDataWithBaseURL（同 html 也要重触发 ready） */
    var renderToken by mutableStateOf(0)
        private set

    var saving by mutableStateOf(false)
        private set
    var saveMessage by mutableStateOf<String?>(null)
        private set
    var saveError by mutableStateOf<String?>(null)
        private set

    /** 最近一次保存成功落盘的文件；只在本次页面存活期内有效，换筛选/重试即清空 */
    var savedUri by mutableStateOf<Uri?>(null)
        private set

    private var loadJob: Job? = null

    /** 请求代数：连续切换筛选时最后一次选择胜出，旧响应不得覆盖新选择 */
    private var loadGen = 0

    fun load(kind: String, selection: Map<String, String> = emptyMap()) {
        // 切换筛选项时旧的取页请求可能正在下载图片，直接取消，最后一次选择胜出
        loadJob?.cancel()
        val gen = ++loadGen
        loading = true
        issue = null
        notice = null
        noProof = false
        empty = false
        templateChanged = false
        unknownProof = false
        saveMessage = null
        saveError = null
        // 旧预览对应的文件可能已被替换/删除，「打开」不能跨内容存活
        savedUri = null
        previewReady = false

        val target = SchoolProof.ofName(kind)
        if (target == null) {
            unknownProof = true
            loaded = true
            loading = false
            return
        }
        // 换证明要清掉上一份正文与筛选项；同一证明重试则保留旧预览做「刷新失败」降级
        if (proof != target) {
            html = ""
            baseUrl = ""
            filters = emptyList()
            selected = emptyMap()
            landscape = false
            loaded = false
        }
        proof = target

        loadJob = viewModelScope.launch(Dispatchers.IO) {
            try {
                val page = JwClient.fetchProofPage(target, selection)
                if (gen != loadGen) return@launch
                html = page.html
                baseUrl = page.baseUrl
                filters = page.filters
                selected = page.selected
                landscape = page.landscape
                empty = page.empty
                loaded = true
                notice = page.notices.joinToString("；").ifBlank { null }
                renderToken++
                // 等 ProofWebView 的 postVisualStateCallback 回调，不能在这里就允许保存
                previewReady = false
            } catch (e: CancellationException) {
                throw e
            } catch (e: NoPrintableProofException) {
                if (gen != loadGen) return@launch
                // 保留 filters/selected：有筛选项时用户换一个学期可能就有内容
                html = ""
                noProof = true
                loaded = true
                previewReady = false
            } catch (e: ProofParseException) {
                if (gen != loadGen) return@launch
                html = ""
                templateChanged = true
                filters = emptyList()
                selected = emptyMap()
                loaded = true
                previewReady = false
                Diag.recordEvent("parse", "证明模板异常：${target.path}")
            } catch (e: Exception) {
                if (gen != loadGen) return@launch
                // 先分类成 DataIssue，别把 kind（路由参数）或异常原文塞进界面
                val issueNow = dataIssueOf(e)
                if (html.isNotBlank()) {
                    notice = staleNotice(dataIssueShort(issueNow), shown = "上次预览")
                    previewReady = true
                } else {
                    issue = issueNow
                    loaded = true
                    previewReady = false
                }
                Diag.recordEvent(
                    "parse",
                    "证明页加载失败：${target.path}（${e.javaClass.simpleName}）",
                )
            } finally {
                if (gen == loadGen) loading = false
            }
        }
    }

    fun select(name: String, value: String) {
        val p = proof ?: return
        if (selected[name] == value) return
        selected = selected + (name to value)
        load(p.name, selected)
    }

    fun retry() {
        val p = proof ?: return
        load(p.name, selected)
    }

    fun onPreviewReady() {
        if (html.isNotBlank()) previewReady = true
    }

    fun save(ctx: android.content.Context, webView: WebView) {
        val p = proof ?: return
        if (saving || !previewReady || html.isBlank()) return
        saving = true
        saveMessage = null
        saveError = null
        savedUri = null
        viewModelScope.launch {
            try {
                when (val r = ProofPdf.save(ctx, webView, p.title, landscape)) {
                    is ProofPdf.Result.Success -> {
                        savedUri = r.uri
                        saveMessage = r.message
                    }
                    is ProofPdf.Result.Failure -> saveError = r.message
                }
            } finally {
                saving = false
            }
        }
    }
}

@Composable
fun ProofDetailScreen(
    kind: String,
    nav: NavController? = null,
    vm: ProofViewModel = viewModel(),
) {
    val ctx = LocalContext.current
    // WebView 实例留在组合里：VM 持有视图会在返回后泄漏，且 ProofPdf 需要的是当前实例
    var webView by remember { mutableStateOf<WebView?>(null) }
    // 显式给期望类型，让 { n.navigateUp() } 按 () -> Unit 处理（navigateUp 返回 Boolean）
    val navigateUp: (() -> Unit)? = if (nav != null) ({ nav.navigateUp() }) else null

    LaunchedEffect(kind) { vm.load(kind) }

    ScnuPage(
        title = vm.proof?.title ?: "打印证明",
        wideMaxWidth = 900.dp,
        onBack = navigateUp,
        actions = {
            TopTextAction(
                text = "保存 PDF",
                enabled = webView != null && vm.previewReady && !vm.saving &&
                    !vm.loading && !vm.empty && !vm.noProof && !vm.templateChanged &&
                    vm.issue == null,
                onClick = { webView?.let { vm.save(ctx, it) } },
            )
        },
    ) { padding ->
        Column(Modifier.fillMaxSize().padding(padding).padding(top = scnuTopInset())) {
            if (vm.loading && vm.loaded) {
                ScnuNotice(
                    text = "正在加载证明",
                    tone = ScnuNoticeTone.Info,
                    modifier = Modifier.padding(horizontal = ScnuGeometry.PageMargin, vertical = ScnuSpace.xxs),
                )
            }
            if (vm.saving) {
                ScnuNotice(
                    text = "正在生成 PDF",
                    tone = ScnuNoticeTone.Info,
                    modifier = Modifier.padding(horizontal = ScnuGeometry.PageMargin, vertical = ScnuSpace.xxs),
                )
            }
            ScnuNotice(
                text = vm.notice,
                tone = ScnuNoticeTone.Warning,
                modifier = Modifier.padding(horizontal = ScnuGeometry.PageMargin, vertical = ScnuSpace.xxs),
            )
            ScnuNotice(
                text = vm.saveError,
                tone = ScnuNoticeTone.Error,
                modifier = Modifier.padding(horizontal = ScnuGeometry.PageMargin, vertical = ScnuSpace.xxs),
            )
            // 成功提示右侧给「打开」；只在有落盘文件时组合整行，避免提示收起后按钮独自撑高
            val savedUri = vm.savedUri
            if (savedUri != null) {
                ScnuNotice(
                    text = vm.saveMessage,
                    tone = ScnuNoticeTone.Info,
                    modifier = Modifier.padding(horizontal = ScnuGeometry.PageMargin, vertical = ScnuSpace.xxs),
                    action = {
                        ScnuPrimaryButton(
                            text = "打开",
                            onClick = { openSavedPdf(ctx, savedUri) },
                            variant = ScnuButtonVariant.Text,
                            modifier = Modifier.semantics {
                                contentDescription = "打开已保存的 PDF"
                            },
                        )
                    },
                )
            } else {
                ScnuNotice(
                    text = vm.saveMessage,
                    tone = ScnuNoticeTone.Info,
                    modifier = Modifier.padding(horizontal = ScnuGeometry.PageMargin, vertical = ScnuSpace.xxs),
                )
            }

            // 筛选项来自服务端真实控件；无筛选项的证明不占一行高度
            if (vm.filters.isNotEmpty()) {
                Row(
                    Modifier
                        .fillMaxWidth()
                        .horizontalScroll(rememberScrollState())
                        .padding(
                            start = ScnuGeometry.PageMargin,
                            end = ScnuGeometry.PageMargin,
                            top = ScnuSpace.xxs,
                            bottom = ScnuSpace.xxs,
                        ),
                    horizontalArrangement = Arrangement.spacedBy(ScnuSpace.xs),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    vm.filters.forEach { filter ->
                        ProofFilterPicker(filter) { value -> vm.select(filter.name, value) }
                    }
                }
            }

            when {
                vm.unknownProof -> ProofStateBox(Modifier.weight(1f)) {
                    ScnuStateView(
                        title = "暂不支持该证明",
                        body = "入口与校方证明清单不一致，请从证明列表重新进入。",
                        actionLabel = if (nav != null) "返回" else null,
                        onAction = navigateUp,
                    )
                }

                vm.templateChanged -> ProofStateBox(Modifier.weight(1f)) {
                    ScnuStateView(
                        title = "校方打印模板已变化",
                        body = "校方打印页结构与预期不符，当前版本无法解析。",
                        actionLabel = "重新加载",
                        onAction = { vm.retry() },
                    )
                }

                vm.issue != null -> {
                    // 面板动作依赖分类：登录失效去重新认证，其余原地重试
                    val issueNow = vm.issue ?: DataIssue.SERVER
                    val copy = issueCopy(issueNow, subject = vm.proof?.title ?: "证明")
                    ProofStateBox(Modifier.weight(1f)) {
                        ScnuStateView(
                            title = copy.title,
                            body = copy.body,
                            isError = copy.isError,
                            actionLabel = copy.action,
                            onAction = {
                                if (issueNow == DataIssue.AUTH_EXPIRED && nav != null) {
                                    nav.navigate(
                                        "auth?system=zf&mode=reauth&ret=proof/${vm.proof?.name ?: "GRADES"}"
                                    )
                                } else {
                                    vm.retry()
                                }
                            },
                        )
                    }
                }

                vm.noProof -> ProofStateBox(Modifier.weight(1f)) {
                    ScnuStateView(title = "校方暂未提供此证明。")
                }

                !vm.loaded -> ProofStateBox(Modifier.weight(1f)) {
                    ScnuStateView(
                        title = "正在读取证明",
                        loading = true,
                    )
                }

                vm.empty -> ProofStateBox(Modifier.weight(1f)) {
                    ScnuStateView(
                        title = "校方暂无可打印记录",
                        body = "当前筛选条件下没有可打印内容，可切换筛选后重试。",
                        actionLabel = "重新加载",
                        onAction = { vm.retry() },
                    )
                }

                vm.html.isBlank() -> ProofStateBox(Modifier.weight(1f)) {
                    ScnuStateView(
                        title = "证明内容为空",
                        body = "校方返回的证明页没有正文。",
                        actionLabel = "重新加载",
                        onAction = { vm.retry() },
                    )
                }

                else -> ProofPreviewCard(
                    modifier = Modifier.fillMaxWidth().weight(1f),
                ) {
                    ProofWebView(
                        html = vm.html,
                        baseUrl = vm.baseUrl,
                        renderToken = vm.renderToken,
                        modifier = Modifier.fillMaxSize(),
                        onPageReady = { vm.onPreviewReady() },
                        onWebViewChanged = { webView = it },
                    )
                }
            }
        }
    }
}

/** 预览卡：CardMuted 底 + 8dp 内距 + Card 纸面，模拟一张纸 */
@Composable
private fun ProofPreviewCard(modifier: Modifier, content: @Composable () -> Unit) {
    val cs = MaterialTheme.colorScheme
    Box(
        modifier.padding(
            start = ScnuGeometry.PageMargin,
            end = ScnuGeometry.PageMargin,
            top = ScnuSpace.xxs,
            bottom = ScnuSpace.xs,
        ),
    ) {
        Box(
            Modifier
                .fillMaxSize()
                .clip(ScnuGeometry.CardShape)
                .background(cs.surfaceVariant)
                .padding(8.dp),
        ) {
            Box(
                Modifier
                    .fillMaxSize()
                    .clip(ScnuGeometry.InnerShape)
                    .background(cs.surface),
            ) { content() }
        }
    }
}

/** 状态面板统一居中在剩余高度里，避免加载/空态吸在筛选项下方 */
@Composable
private fun ProofStateBox(modifier: Modifier, content: @Composable () -> Unit) {
    Box(modifier.fillMaxWidth(), contentAlignment = Alignment.Center) { content() }
}

/** 顶栏文字动作：40dp 胶囊，主色文字；不可用时降为次要色。 */
@Composable
private fun TopTextAction(text: String, enabled: Boolean, onClick: () -> Unit) {
    val cs = MaterialTheme.colorScheme
    val dark = CouiTheme.isDark
    val source = remember { MutableInteractionSource() }
    Box(
        Modifier
            .heightIn(min = 40.dp)
            .clip(ScnuGeometry.CapsuleShape)
            .couiButtonFeedback(dark, source, enabled)
            .clickable(
                interactionSource = source,
                indication = null,
                enabled = enabled,
                role = Role.Button,
                onClick = onClick,
            )
            .padding(horizontal = ScnuSpace.s),
        contentAlignment = Alignment.Center,
    ) {
        Text(
            text,
            style = ScnuType.RowValue,
            color = if (enabled) cs.primary else cs.onSurfaceVariant,
            maxLines = 1,
        )
    }
}

/** 学期名里的学年段（2025-2026学年度第二学期） */
private val ProofTermYearPattern = Regex("""(\d{4})\s*[-–—]\s*(\d{4})""")

/** 学期筛选的分组标题：优先取选项文字，其次 5 位学期码前两位（25262 → 2025） */
private fun proofTermYearGroup(code: String, label: String): String? {
    ProofTermYearPattern.find(label)?.let { m ->
        return "${m.groupValues[1]}-${m.groupValues[2]}学年"
    }
    val yy = if (code.length == 5) code.take(2).toIntOrNull() else null
    return yy?.let { "${2000 + it}-${2001 + it}学年" }
}

/** 单个筛选项：`类别：值` + 选择弹窗；展开态按控件名分开记，多个筛选互不影响 */
@Composable
private fun ProofFilterPicker(filter: PrintFilter, onSelect: (String) -> Unit) {
    var open by remember(filter.name) { mutableStateOf(false) }
    val current = filter.options.firstOrNull { it.value == filter.selected }
    // 只有「学期」筛选有学年层级；考试类型等选项按服务端原顺序平铺
    val isTerm = filter.label.contains("学期")
    val options = remember(filter) {
        filter.options.map { option ->
            ScnuOption(
                id = option.value,
                label = option.label,
                group = if (isTerm) proofTermYearGroup(option.value, option.label) else null,
            )
        }
    }
    ScnuPickerChip(
        value = current?.label ?: filter.selected.ifBlank { "选择" },
        label = filter.label,
        onClick = { open = true },
        enabled = filter.options.isNotEmpty(),
    )
    ScnuOptionDialog(
        visible = open,
        title = filter.label,
        options = options,
        selected = filter.selected,
        onSelect = { value -> onSelect(value) },
        onDismissRequest = { open = false },
        emptyText = "没有匹配的${filter.label}",
    )
}

/**
 * 用系统查看器打开刚保存的 PDF。
 *
 * 不预检 `resolveActivity`：Android 11+ 的包可见性会把它判成 null，而隐式
 * ACTION_VIEW 本身不受限制；失败（无查看器/授权失败）统一收口成一句固定文案。
 */
private fun openSavedPdf(ctx: Context, uri: Uri) {
    val intent = Intent(Intent.ACTION_VIEW).apply {
        setDataAndType(uri, "application/pdf")
        addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
        // 部分查看器只从 ClipData 取授信 uri，补一份更稳
        clipData = ClipData.newRawUri("", uri)
    }
    runCatching { ctx.startActivity(intent) }
        .onFailure {
            // 异常原文可能是英文/空串，只记类型
            Log.w("ProofOpen", "无法打开 PDF：${it.javaClass.simpleName}")
            Toast.makeText(ctx, "没有可用的 PDF 阅读器", Toast.LENGTH_SHORT).show()
        }
}
