package cn.edu.sicnu.scnujw.ui.zhxg

import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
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
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Refresh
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
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import androidx.lifecycle.viewmodel.compose.viewModel
import androidx.navigation.NavController
import cn.edu.sicnu.scnujw.core.zhxg.*
import cn.edu.sicnu.scnujw.ui.common.RETRY
import cn.edu.sicnu.scnujw.ui.common.ScnuBadge
import cn.edu.sicnu.scnujw.ui.common.ScnuBadgeTone
import cn.edu.sicnu.scnujw.ui.common.ScnuButtonVariant
import cn.edu.sicnu.scnujw.ui.common.ScnuChip
import cn.edu.sicnu.scnujw.ui.common.ScnuDataCard
import cn.edu.sicnu.scnujw.ui.common.ScnuDivider
import cn.edu.sicnu.scnujw.ui.common.ScnuGroup
import cn.edu.sicnu.scnujw.ui.common.ScnuNotice
import cn.edu.sicnu.scnujw.ui.common.ScnuNoticeTone
import cn.edu.sicnu.scnujw.ui.common.ScnuPage
import cn.edu.sicnu.scnujw.ui.common.ScnuPrimaryButton
import cn.edu.sicnu.scnujw.ui.common.ScnuSectionTitle
import cn.edu.sicnu.scnujw.ui.common.ScnuStateView
import cn.edu.sicnu.scnujw.ui.common.ScnuTopBarAction
import cn.edu.sicnu.scnujw.ui.common.scnuTopInset
import cn.edu.sicnu.scnujw.ui.theme.ScnuGeometry
import cn.edu.sicnu.scnujw.ui.theme.ScnuSpace
import cn.edu.sicnu.scnujw.ui.theme.ScnuType
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import java.time.LocalDate
import java.time.LocalDateTime

/** 页面状态 */
enum class LoadState { Loading, Ready, Error, NeedLogin }

class HolidayViewModel : ViewModel() {
    var state by mutableStateOf(LoadState.Loading); private set
    var errorMsg by mutableStateOf<String?>(null); private set

    var batch by mutableStateOf<HolidayBatch?>(null); private set
    var names by mutableStateOf<List<HolidayBatch>>(emptyList()); private set
    var selectedBatchId by mutableStateOf<Long?>(null); private set
    var myHoliday by mutableStateOf<MyHoliday?>(null); private set
    var studentCode by mutableStateOf(""); private set

    /** 后台静默刷新中：已有数据继续显示，页面顶部用提示条说明 */
    var refreshing by mutableStateOf(false); private set
    /** 后台刷新失败提示（失败时保留旧数据，不切空态） */
    var refreshError by mutableStateOf<String?>(null); private set
    /** 后台刷新因身份失效失败：提示里给出「去验证」入口 */
    var refreshNeedLogin by mutableStateOf(false); private set

    /** 上次成功从 zhxg 拉到数据的时间戳；0 表示本次 ViewModel 生命周期内还没成功过 */
    var fetchedAt by mutableStateOf(0L); private set

    /* ── 登记表：草稿 + 提交状态 ── */
    /** 当前填写的登记草稿；换批次前由 [prepareDraft] 重建，避免串批次 */
    var draft by mutableStateOf(HolidayDraft()); private set
    var submitting by mutableStateOf(false); private set
    /** 表单校验 / 提交失败提示（人话，不透异常原文） */
    var submitError by mutableStateOf<String?>(null); private set
    /** 「暂未开放」等说明性提示 */
    var submitNotice by mutableStateOf<String?>(null); private set
    /** 写操作出口；默认实现如实返回暂未开放，接入真实接口时只换这里 */
    var submitter: HolidaySubmitter = UnavailableHolidaySubmitter

    /** 选中批次的登记（无记录时为 null） */
    val currentRegisters: List<HolidayRegister> get() = myHoliday?.registers.orEmpty()
    val currentReturns: List<HolidayReturn> get() = myHoliday?.returnRegisters.orEmpty()

    /** 一次全量读取的结果；先全部拉完再落地，避免刷新中途把页面改成半新半旧 */
    private data class Snapshot(
        val studentCode: String,
        val batch: HolidayBatch?,
        val names: List<HolidayBatch>,
        val targetBatchId: Long?,
        val myHoliday: MyHoliday?,
    )

    private var loadJob: Job? = null
    private var batchJob: Job? = null

    /**
     * 进入页面时调用：保证看到的是当前真实状态。
     *  - 还没有数据（首次进入 / 上次失败）→ 走加载态；
     *  - 已有数据但超过 [FRESH_WINDOW_MS] → 后台静默刷新（旧数据留在屏幕上）；
     *  - 60 秒内 → 不打网络，直接复用。
     * 已有请求在飞时不重复发起（例如旋转屏幕重新触发 LaunchedEffect）。
     */
    fun onEnter() {
        if (loadJob?.isActive == true || batchJob?.isActive == true) return
        when {
            state != LoadState.Ready -> load()
            System.currentTimeMillis() - fetchedAt > FRESH_WINDOW_MS -> refresh()
        }
    }

    /** 首次加载：显示加载态；失败按原逻辑切到错误 / 需要验证 */
    fun load() {
        if (loadJob?.isActive == true) return
        loadJob = viewModelScope.launch {
            state = LoadState.Loading
            errorMsg = null
            refreshError = null
            refreshNeedLogin = false
            refreshing = false
            try {
                applySnapshot(fetchSnapshot(preferredBatchId = null))
                fetchedAt = System.currentTimeMillis()
                state = LoadState.Ready
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                state = when (e) {
                    // AuthGuard 判定需要一次 MFA / 账密验证
                    is cn.edu.sicnu.scnujw.core.auth.AuthGuard.InteractiveAuthRequired -> LoadState.NeedLogin
                    is ZhxgClient.NotLoggedInException -> LoadState.NeedLogin
                    else -> LoadState.Error
                }
                errorMsg = e.message
            }
        }
    }

    /**
     * 后台静默刷新：不动 state（保持 Ready），旧数据继续显示，只置 [refreshing]。
     * 失败时保留旧数据并给出 [refreshError]；身份失效额外置 [refreshNeedLogin]。
     */
    fun refresh() {
        if (loadJob?.isActive == true || batchJob?.isActive == true) return
        if (state != LoadState.Ready) { load(); return }
        loadJob = viewModelScope.launch {
            refreshing = true
            refreshError = null
            refreshNeedLogin = false
            val selectedAtStart = selectedBatchId
            try {
                val snap = fetchSnapshot(preferredBatchId = selectedAtStart)
                // 刷新期间用户切了批次：批次列表照常更新，登记内容交给 selectBatch 落地，避免串批次
                batch = snap.batch
                names = snap.names
                studentCode = snap.studentCode
                if (selectedBatchId == selectedAtStart) {
                    selectedBatchId = snap.targetBatchId
                    myHoliday = snap.myHoliday
                }
                // 全量数据已是最新，之前「某个历史批次读取失败」的提示不再成立
                errorMsg = null
                fetchedAt = System.currentTimeMillis()
                state = LoadState.Ready
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                when (e) {
                    is cn.edu.sicnu.scnujw.core.auth.AuthGuard.InteractiveAuthRequired,
                    is ZhxgClient.NotLoggedInException -> {
                        refreshNeedLogin = true
                        refreshError = "身份验证已过期，下面显示的是上次读取的登记状态。"
                    }
                    else -> refreshError = "刷新失败，下面显示的是上次读取的登记状态。"
                }
            } finally {
                refreshing = false
            }
        }
    }

    private fun applySnapshot(snap: Snapshot) {
        studentCode = snap.studentCode
        batch = snap.batch
        names = snap.names
        selectedBatchId = snap.targetBatchId
        myHoliday = snap.myHoliday
    }

    /**
     * 全量读取：学号 → 当前批次 + 历史批次 → 我的登记。
     * [preferredBatchId] 用于刷新时保留用户正在看的历史批次（已不在列表则回落到默认批次）。
     */
    private suspend fun fetchSnapshot(preferredBatchId: Long?): Snapshot {
        // 1) 拿学号（同时触发 zhxg 换票建会话）
        val (code, _) = ZhxgClient.userInfo()
            ?: throw ZhxgClient.NotLoggedInException()
        // 2) 当前批次 + 历史批次列表
        val b = ZhxgClient.defaultBatch()
        val n = ZhxgClient.holidayNames()
        val keep = preferredBatchId?.takeIf { id -> b?.id == id || n.any { it.id == id } }
        val target = keep ?: b?.id
        // 3) 我的登记
        val mine = target?.let { ZhxgClient.myHoliday(it, code) }
        return Snapshot(code, b, n, target, mine)
    }

    /**
     * 切换历史批次，重新拉该批次的登记。
     * 并发保护：新请求取消旧请求；失败回滚选中项并给出提示，
     * 避免「选中新批次、内容还是旧批次」的错配。
     */
    fun selectBatch(id: Long) {
        if (id == selectedBatchId) return
        val previous = selectedBatchId
        batchJob?.cancel()
        selectedBatchId = id
        errorMsg = null
        // 本次是新的尝试：上一次的刷新失败提示与「去验证」入口不再适用
        refreshError = null
        refreshNeedLogin = false
        batchJob = viewModelScope.launch {
            try {
                myHoliday = ZhxgClient.myHoliday(id, studentCode)
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                selectedBatchId = previous
                when (e) {
                    // 会话/票据失效：给「去验证」入口，否则用户只能对着同一条提示反复重试
                    is cn.edu.sicnu.scnujw.core.auth.AuthGuard.InteractiveAuthRequired,
                    is ZhxgClient.NotLoggedInException -> {
                        refreshNeedLogin = true
                        refreshError = "身份验证已过期，这个历史批次没有读取成功。"
                    }
                    else -> errorMsg = "登记读取失败，请重试。"
                }
            }
        }
    }

    fun clearError() { errorMsg = null }

    /* ─────────────────────────── 登记表 ─────────────────────────── */

    /**
     * 为当前批次准备草稿：换批次时重建（手机号/日期给默认值），
     * 同一批次内保留用户已填内容（旋转、刷新都不清空）。
     */
    fun prepareDraft(b: HolidayBatch) {
        if (draft.batchId == b.id) return
        val types = holidayTypes(b)
        val now = LocalDateTime.now()
        val openType = types.firstOrNull { typeRegisterOpen(b, it, now) } ?: types.first()
        // 默认值不越界：离校取「可离校区间」，留校取假期区间；都从今天起算
        val today = LocalDate.now()
        val holidayEnd = parseHolidayDate(b.endDate)
        val start = if (openType == "离校") {
            parseHolidayDate(b.earliestLeaveDate)?.takeIf { it.isAfter(today) } ?: today
        } else {
            parseHolidayDate(b.startDate)?.takeIf { it.isAfter(today) } ?: today
        }
        val end = if (openType == "离校") {
            parseHolidayDate(b.latestLeaveDate) ?: holidayEnd ?: start
        } else {
            holidayEnd ?: start
        }
        draft = HolidayDraft(
            batchId = b.id,
            type = openType,
            startDate = start.toString(),
            endDate = end.toString(),
            phone = myHoliday?.phone.orEmpty(),
        )
        submitError = null
        submitNotice = null
    }

    fun updateDraft(d: HolidayDraft) {
        draft = d
        // 用户一开始改字段，就把上一次的校验/提交提示收掉
        if (submitError != null) submitError = null
    }

    /** 打开提交确认前先校验；返回 false 时错误已落到 [submitError]，不弹确认框 */
    fun checkDraft(b: HolidayBatch): Boolean {
        val problem = validateHolidayDraft(b, draft, LocalDateTime.now())
        submitError = problem
        if (problem == null) submitNotice = null
        return problem == null
    }

    /** 提交确认对话框里点「确认提交」后调用；校验不通过只给行内提示，不下发 */
    fun submit(b: HolidayBatch) {
        if (submitting) return
        val problem = validateHolidayDraft(b, draft, LocalDateTime.now())
        if (problem != null) {
            submitError = problem
            submitNotice = null
            return
        }
        submitError = null
        submitNotice = null
        submitting = true
        viewModelScope.launch {
            try {
                when (val r = submitter.submit(b, studentCode, draft)) {
                    HolidaySubmitResult.Success -> {
                        submitNotice = "登记已提交，等待审核。"
                        refresh()
                    }
                    HolidaySubmitResult.NeedLogin -> {
                        refreshNeedLogin = true
                        submitError = "身份验证已过期，登记没有提交。"
                    }
                    is HolidaySubmitResult.Unsupported -> submitNotice = r.message
                    is HolidaySubmitResult.Failed -> submitError = r.message
                }
            } finally {
                submitting = false
            }
        }
    }

    companion object {
        /** 数据保鲜期：进入页面时超过这个时长就静默重拉（保证看到的是当前真实状态） */
        const val FRESH_WINDOW_MS = 60_000L
    }
}

/**
 * 批次登记窗口是否开放：离校/留校各自有独立的开始与结束时间，
 * 只有落在**某个窗口内**（已开始且未结束）才算开放——未开始的批次不得显示「开放登记」。
 * 结束时间为空的窗口视为无效；开始时间为空时按「不限开始」处理，避免误报已截止。
 */
private fun registerOpen(b: HolidayBatch, now: LocalDateTime): Boolean =
    holidayTypes(b).any { typeRegisterOpen(b, it, now) }

/** 当前批次假期是否已结束（以返校登记结束时间为界） */
private fun holidayClosed(b: HolidayBatch, now: LocalDateTime): Boolean {
    val end = parseHolidayMinute(b.returnRegisterEndTime.ifBlank { b.endDate + " 23:59" })
        ?: return false
    return now.isAfter(end)
}

@Composable
fun HolidayRegisterScreen(nav: NavController, vm: HolidayViewModel = viewModel()) {
    // 每次进入页面都按「是否超过 60 秒」决定是否静默刷新：
    // ViewModel 存活（旋转 / 从验证页返回）时也不会把上次的旧状态当成当前状态。
    LaunchedEffect(Unit) { vm.onEnter() }

    ScnuPage(
        title = "假期登记",
        wideMaxWidth = 900.dp,
        onBack = { nav.navigateUp() },
        largeTitle = false,
        actions = {
            if (vm.state == LoadState.Ready) {
                ScnuTopBarAction(
                    icon = Icons.Filled.Refresh,
                    contentDescription = "刷新登记",
                    enabled = !vm.refreshing,
                    onClick = { vm.refresh() },
                )
            }
        },
    ) { padding ->
        Column(Modifier.fillMaxSize().padding(padding)) {
            when (vm.state) {
                LoadState.Loading -> HolidayCenter {
                    ScnuStateView(
                        title = "正在读取假期登记",
                        loading = true,
                    )
                }

                LoadState.NeedLogin -> HolidayCenter {
                    ScnuStateView(
                        title = "需要先验证身份",
                        body = "完成一次身份验证后即可查看。",
                        actionLabel = "去验证",
                        onAction = { nav.navigate("auth?system=zhxg&mode=reauth&ret=zhxg_holiday") },
                    )
                }

                LoadState.Error -> HolidayCenter {
                    ScnuStateView(
                        title = "假期登记读取失败",
                        body = "智慧学工暂时没有返回数据。",
                        isError = true,
                        actionLabel = RETRY,
                        onAction = { vm.load() },
                    )
                }

                LoadState.Ready -> HolidayContent(
                    vm = vm,
                    onReauth = { nav.navigate("auth?system=zhxg&mode=reauth&ret=zhxg_holiday") },
                )
            }
        }
    }
}

@Composable
private fun HolidayCenter(content: @Composable () -> Unit) {
    Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) { content() }
}

@Composable
private fun HolidayContent(vm: HolidayViewModel, onReauth: () -> Unit) {
    val cs = MaterialTheme.colorScheme
    // 页面停留期间每 30 秒推进一次「当前时间」：跨过登记开始/截止时刻时徽章与文案会自动翻转
    var tick by remember { mutableStateOf(0) }
    LaunchedEffect(Unit) {
        while (true) {
            delay(30_000)
            tick++
        }
    }
    // 每 30 秒一次（tick），以及每次成功拉到数据（fetchedAt 变化）时重算「当前时间」
    val now = remember(vm.fetchedAt, tick) { LocalDateTime.now() }
    // 当前批次来自 defaultBatch，带完整登记窗口时间；历史批次列表接口（queryHolidayName）
    // 不含任何窗口时间字段，所以只有「选中的不是当前批次」时才回落到列表条目。
    val current = vm.batch
    val batch = if (current != null && vm.selectedBatchId == current.id) {
        current
    } else {
        vm.names.firstOrNull { it.id == vm.selectedBatchId } ?: current
    }
    val registered = vm.currentRegisters.isNotEmpty()
    val open = batch != null && registerOpen(batch, now)
    val closed = batch != null && holidayClosed(batch, now)
    val formVisible = batch != null && open && !closed && !registered

    var confirm by remember(batch?.id) { mutableStateOf(false) }

    Box(Modifier.fillMaxSize()) {
        Column(
            Modifier
                .fillMaxSize()
                .couiVerticalScroll(rememberScrollState())
                .padding(horizontal = ScnuGeometry.PageMargin),
            verticalArrangement = Arrangement.spacedBy(ScnuSpace.m),
        ) {
            // 顶栏是浮层：首项前补栏高，滚动时内容从栏下穿过（模糊才有东西可糊）。
            Spacer(Modifier.height(scnuTopInset() + ScnuSpace.xs))
            ScnuNotice(
                text = if (vm.refreshing) "正在刷新登记" else null,
                tone = ScnuNoticeTone.Info,
            )
            // 历史批次切换失败的内联提示
            ScnuNotice(text = vm.errorMsg, tone = ScnuNoticeTone.Error)
            // 后台刷新失败的提示：保留旧数据，只说明「下面是上次读取的结果」
            ScnuNotice(
                text = vm.refreshError,
                tone = ScnuNoticeTone.Warning,
                action = {
                    ScnuPrimaryButton(
                        text = if (vm.refreshNeedLogin) "去验证" else RETRY,
                        onClick = {
                            if (vm.refreshNeedLogin) onReauth() else vm.refresh()
                        },
                        variant = ScnuButtonVariant.Text,
                    )
                },
            )

            if (batch == null) {
                ScnuGroup {
                    Text(
                        "当前学年没有登记批次",
                        style = ScnuType.RowSummary,
                        color = cs.onSurfaceVariant,
                        modifier = Modifier.padding(ScnuGeometry.CardInset),
                    )
                }
            } else {
                BatchCard(
                    batch = batch,
                    isCurrent = current != null && batch.id == current.id,
                    now = now,
                )

                // 历史批次切换（仅当有多批次）
                if (vm.names.size > 1) {
                    Column {
                        ScnuSectionTitle(title = "历史批次")
                        Spacer(Modifier.height(ScnuSpace.xs))
                        Row(
                            Modifier
                                .fillMaxWidth()
                                .horizontalScroll(rememberScrollState()),
                            horizontalArrangement = Arrangement.spacedBy(ScnuSpace.xs),
                        ) {
                            vm.names.take(4).forEach { n ->
                                ScnuChip(
                                    selected = n.id == vm.selectedBatchId,
                                    onClick = { vm.selectBatch(n.id) },
                                    label = n.holidayName,
                                )
                            }
                        }
                    }
                }

                // 当前批次开放且尚未登记时直接展开表单
                if (batch != null && formVisible) {
                    // 换批次时重建草稿（手机号/日期默认值），同批次内旋转不清空
                    LaunchedEffect(batch.id) { vm.prepareDraft(batch) }
                    HolidayFormCard(
                        batch = batch,
                        draft = vm.draft,
                        submitting = vm.submitting,
                        error = vm.submitError,
                        notice = vm.submitNotice,
                        onDraftChange = { vm.updateDraft(it) },
                    )
                }

                MyStatusCard(
                    vm = vm,
                    batch = batch,
                    registerOpen = open && !closed,
                    now = now,
                )
            }
            Spacer(Modifier.height(if (formVisible) 96.dp else ScnuSpace.l))
        }

        if (formVisible) {
            Box(
                Modifier
                    .align(Alignment.BottomCenter)
                    .fillMaxWidth()
                    .imePadding()
                    .padding(ScnuGeometry.PageMargin),
            ) {
                ScnuPrimaryButton(
                    text = if (vm.submitting) "提交中" else "核对提交",
                    onClick = { if (batch != null && vm.checkDraft(batch)) confirm = true },
                    enabled = !vm.submitting,
                    modifier = Modifier.fillMaxWidth(),
                )
            }
        }
    }

    if (confirm) {
        val target = batch
        if (target != null) {
            HolidayConfirmDialog(
                draft = vm.draft,
                submitting = vm.submitting,
                onDismiss = { if (!vm.submitting) confirm = false },
                onConfirm = {
                    vm.submit(target)
                    confirm = false
                },
            )
        }
    }
}

@Composable
private fun BatchCard(batch: HolidayBatch, isCurrent: Boolean, now: LocalDateTime) {
    val cs = MaterialTheme.colorScheme
    val open = registerOpen(batch, now)
    val closed = holidayClosed(batch, now)
    val phase = if (closed) "已结束" else registerPhaseLabel(batch, now)
    ScnuDataCard(
        header = {
            Text(
                batch.holidayName,
                style = ScnuType.RowTitle,
                color = cs.onSurface,
                modifier = Modifier.weight(1f),
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
            ScnuBadge(
                text = phase,
                tone = if (open && !closed) ScnuBadgeTone.Accent else ScnuBadgeTone.Neutral,
            )
        },
    ) {
        Column(verticalArrangement = Arrangement.spacedBy(ScnuSpace.xs)) {
            HolidayInfoLine("假期时间", "${batch.startDate} ~ ${batch.endDate}")
            // 倒计时只对当前批次有意义：历史批次没有窗口时间
            if (isCurrent) {
                activeWindow(batch, now)?.let { (label, at) ->
                    Column {
                        Text(
                            label,
                            style = ScnuType.Caption,
                            color = cs.onSurfaceVariant,
                        )
                        Text(
                            "剩 ${countdownText(at, now)}",
                            style = ScnuType.DataMetric,
                            color = cs.primary,
                        )
                    }
                }
            }
            if (batch.leaveRegisterStartTime.isNotBlank()) {
                HolidayInfoLine(
                    "离校登记",
                    "${batch.leaveRegisterStartTime} ~ ${batch.leaveRegisterEndTime}",
                )
            }
            if (batch.stayRegisterStartTime.isNotBlank() &&
                batch.stayRegisterStartTime != batch.leaveRegisterStartTime
            ) {
                HolidayInfoLine(
                    "留校登记",
                    "${batch.stayRegisterStartTime} ~ ${batch.stayRegisterEndTime}",
                )
            }
            if (batch.returnRegisterStartTime.isNotBlank()) {
                HolidayInfoLine(
                    "返校登记",
                    "${batch.returnRegisterStartTime} ~ ${batch.returnRegisterEndTime}",
                )
            }
            if (batch.description.isNotBlank()) {
                Text(
                    batch.description,
                    style = ScnuType.Caption,
                    color = cs.onSurfaceVariant,
                    maxLines = 3,
                    overflow = TextOverflow.Ellipsis,
                )
            }
        }
    }
}

/** 我的登记状态卡：未登记 / 已登记（离校|留校）/ 已返校 */
@Composable
private fun MyStatusCard(
    vm: HolidayViewModel,
    batch: HolidayBatch,
    registerOpen: Boolean,
    now: LocalDateTime,
) {
    val cs = MaterialTheme.colorScheme
    val registers = vm.currentRegisters
    val returns = vm.currentReturns
    val info = vm.myHoliday

    ScnuGroup(
        title = "我的登记",
        headerAction = {
            ScnuBadge(
                text = if (registers.isEmpty()) "未登记" else registers.first().scheduleTypeDesc,
                tone = if (registers.isEmpty()) ScnuBadgeTone.Neutral else ScnuBadgeTone.Accent,
            )
        },
    ) {
        if (registers.isEmpty()) {
            Column(Modifier.padding(ScnuGeometry.CardInset)) {
                Text(
                    "本批次暂未提交",
                    style = ScnuType.RowSummary,
                    color = cs.onSurface,
                )
                Text(
                    when {
                        registerOpen -> "可在上方登记表填写后提交"
                        holidayClosed(batch, now) -> "登记已截止"
                        else -> "当前不在登记时间内"
                    },
                    style = ScnuType.Caption,
                    color = cs.onSurfaceVariant,
                )
            }
        } else {
            registers.forEachIndexed { index, register ->
                if (index > 0) ScnuDivider()
                RegisterDetail(register)
            }
            returns.forEach { register ->
                ScnuDivider()
                ReturnDetail(register)
            }
        }

        info?.let { detail ->
            ScnuDivider()
            Column(
                Modifier.padding(ScnuGeometry.CardInset),
                verticalArrangement = Arrangement.spacedBy(ScnuSpace.xxs),
            ) {
                Text(
                    "学生信息",
                    style = ScnuType.GroupTitle,
                    color = cs.onSurfaceVariant,
                )
                HolidayInfoLine("姓名", detail.studentName)
                if (detail.orgName.isNotBlank()) HolidayInfoLine("学院", detail.orgName)
                if (detail.majorName.isNotBlank()) HolidayInfoLine("专业", detail.majorName)
                if (detail.classFName.isNotBlank()) HolidayInfoLine("班级", detail.classFName)
                if (detail.campusName.isNotBlank()) HolidayInfoLine("校区", detail.campusName)
                if (detail.dormInfo.isNotBlank()) HolidayInfoLine("宿舍", detail.dormInfo)
                if (detail.phone.isNotBlank()) HolidayInfoLine("联系电话", detail.phone)
            }
        }
    }
}

/** 单条去向登记详情 */
@Composable
private fun RegisterDetail(register: HolidayRegister) {
    val cs = MaterialTheme.colorScheme
    Column(
        Modifier
            .fillMaxWidth()
            .padding(horizontal = ScnuGeometry.CardInset, vertical = ScnuSpace.s),
        verticalArrangement = Arrangement.spacedBy(ScnuSpace.xxs),
    ) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text(
                register.scheduleTypeDesc,
                style = ScnuType.RowTitle,
                color = cs.onSurface,
                modifier = Modifier.weight(1f),
            )
            if (register.auditStatus.isNotBlank()) {
                ScnuBadge(
                    text = register.auditStatus,
                    tone = when (register.auditStatus) {
                        "已通过" -> ScnuBadgeTone.Accent
                        "已退回", "未通过" -> ScnuBadgeTone.Error
                        else -> ScnuBadgeTone.Neutral
                    },
                )
            }
        }
        if (register.reason.isNotBlank()) {
            HolidayInfoLine(
                if (register.scheduleTypeDesc == "留校") "留校原因" else "去向事由",
                register.reason,
            )
        }
        if (register.startDate.isNotBlank()) HolidayInfoLine("开始日期", register.startDate)
        if (register.endDate.isNotBlank()) HolidayInfoLine("结束日期", register.endDate)
        if (register.destination.isNotBlank()) {
            HolidayInfoLine("目的地", register.destination.replace(",", " / "))
        }
        if (register.travelType.isNotBlank()) HolidayInfoLine("出行方式", register.travelType)
        if (register.activityDefName.isNotBlank() && register.activityDefName != "结束") {
            HolidayInfoLine("流程节点", register.activityDefName)
        }
    }
}

/** 单条返校登记详情 */
@Composable
private fun ReturnDetail(register: HolidayReturn) {
    val cs = MaterialTheme.colorScheme
    Column(
        Modifier
            .fillMaxWidth()
            .padding(horizontal = ScnuGeometry.CardInset, vertical = ScnuSpace.s),
        verticalArrangement = Arrangement.spacedBy(ScnuSpace.xxs),
    ) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text(
                "返校登记",
                style = ScnuType.RowTitle,
                color = cs.onSurface,
                modifier = Modifier.weight(1f),
            )
            if (register.returnStatusDesc.isNotBlank()) {
                ScnuBadge(
                    text = register.returnStatusDesc,
                    tone = if (register.returnStatusDesc == "已返校") {
                        ScnuBadgeTone.Accent
                    } else {
                        ScnuBadgeTone.Neutral
                    },
                )
            }
        }
        if (register.returnTypeDesc.isNotBlank()) HolidayInfoLine("返校类型", register.returnTypeDesc)
        if (register.realReturnDate.isNotBlank()) {
            HolidayInfoLine(
                "实际返校",
                "${register.realReturnDate} ${register.realReturnTime}".trim(),
            )
        }
        if (register.confirmStatusDesc.isNotBlank()) {
            HolidayInfoLine("确认状态", register.confirmStatusDesc)
        }
    }
}

/** label/value 行：label 在左窄列，value 正文；不用中点分隔。 */
@Composable
private fun HolidayInfoLine(label: String, value: String) {
    val cs = MaterialTheme.colorScheme
    Row(
        Modifier.fillMaxWidth(),
        verticalAlignment = Alignment.Top,
    ) {
        Text(
            label,
            style = ScnuType.Caption,
            color = cs.onSurfaceVariant,
            modifier = Modifier.width(72.dp),
        )
        Text(
            value,
            style = ScnuType.RowSummary,
            color = cs.onSurface,
            modifier = Modifier.weight(1f),
        )
    }
}
