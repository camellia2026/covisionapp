package cn.edu.sicnu.scnujw.ui.aiservice

import cn.edu.sicnu.scnujw.ui.common.AdminGate
import cn.edu.sicnu.scnujw.ui.common.quiet
import androidx.compose.ui.platform.LocalContext
import cn.edu.sicnu.scnujw.core.cloud.CloudSessionStore
import androidx.compose.material3.Icon
import androidx.compose.foundation.layout.size
import androidx.compose.ui.text.style.TextAlign
import cn.edu.sicnu.scnujw.ui.common.AiIcons
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Badge
import androidx.compose.material.icons.filled.BarChart
import androidx.compose.material.icons.filled.Cloud
import androidx.compose.material.icons.filled.DeleteSweep
import androidx.compose.material.icons.filled.EditNote
import androidx.compose.material.icons.filled.Face
import androidx.compose.material.icons.filled.NotificationsActive
import androidx.compose.material.icons.filled.EmojiEmotions
import androidx.compose.material.icons.filled.Key
import androidx.compose.material.icons.filled.MarkEmailRead
import androidx.compose.material.icons.filled.List
import cn.edu.sicnu.scnujw.ui.common.ScnuChip
import cn.edu.sicnu.scnujw.ui.common.ScnuOption
import cn.edu.sicnu.scnujw.ui.common.ScnuOptionDialog
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.unit.dp
import androidx.lifecycle.viewmodel.compose.viewModel
import androidx.navigation.NavController
import cn.edu.sicnu.scnujw.core.ai.AiProviders
import cn.edu.sicnu.scnujw.ui.common.BarPoint
import cn.edu.sicnu.scnujw.ui.common.LocalScnuNavBarInset
import cn.edu.sicnu.scnujw.ui.common.ScnuBarChart
import cn.edu.sicnu.scnujw.ui.common.ScnuCouiSwitch
import cn.edu.sicnu.scnujw.ui.common.ScnuDivider
import cn.edu.sicnu.scnujw.ui.common.ScnuGroup
import cn.edu.sicnu.scnujw.ui.common.ScnuNotice
import cn.edu.sicnu.scnujw.ui.common.ScnuNoticeTone
import cn.edu.sicnu.scnujw.ui.common.ScnuTextField
import cn.edu.sicnu.scnujw.ui.common.QuotaRemainingBar
import cn.edu.sicnu.scnujw.ui.common.ScnuButtonVariant
import cn.edu.sicnu.scnujw.ui.common.ScnuPage
import cn.edu.sicnu.scnujw.ui.common.ScnuPrimaryButton
import cn.edu.sicnu.scnujw.ui.common.ScnuRow
import cn.edu.sicnu.scnujw.ui.common.TabPrefs
import cn.edu.sicnu.scnujw.ui.openFeatureRoute
import cn.edu.sicnu.scnujw.ui.common.ScnuSectionTitle
import cn.edu.sicnu.scnujw.ui.common.scnuTopInset
import cn.edu.sicnu.scnujw.ui.theme.ScnuGeometry
import cn.edu.sicnu.scnujw.ui.theme.ScnuSpace
import cn.edu.sicnu.scnujw.ui.theme.ScnuType
import com.itos.coui.scroll.couiVerticalScroll

/**
 * 「AI 服务」（route `ai_service`，从「我的 → 个性化」进入。2.2.12）。
 *
 * ## 这一页解决什么问题
 *
 * 之前 AI 的设置散在四个地方：接口配置在 `ai_config`、取件码解析开关在取件码页、
 * 头像开关在助手抽屉里、用量干脆没有。用户想知道「我到底在用哪个 AI、花了多少」，
 * 得跑三个页面还拼不出答案。
 *
 * 这里把「用哪个服务 + 用量 + 相关开关」收在一页，具体某一份自建配置的编辑
 * 仍然跳回 `ai_config` —— 那里有完整表单，硬塞进这一页只会让两处都变难用。
 *
 * ## 官方服务的前提
 *
 * 官方服务 = 我们自己的后端中转。它要求先登录 Dreamcamellia 账号，因为中转要认人
 * （谁用了多少 token、有没有超额）。没登录时这一页给的是「去登录」，
 * 而不是让用户对着一个必然 401 的开关猜原因。
 */
@Composable
fun AiServiceScreen(
    nav: NavController,
    vm: AiServiceViewModel = viewModel(),
) {
    // 2.2.13：从账号页登录后返回本页要能立刻反映登录态。
    // `LaunchedEffect(Unit)` 只跑一次，登录回来仍是「未登录」的引导页 —— 用户会以为没登上。
    // 用会话 token 当作 key：登录/登出/换账号都会变，其余情况不重复加载。
    val sessionKey = CloudSessionStore.load(LocalContext.current).token.orEmpty()
    LaunchedEffect(sessionKey) { vm.load() }

    ScnuPage(
        title = "AI 服务",
        wideMaxWidth = 720.dp,
        onBack = { nav.popBackStack() },
        largeTitle = false,
    ) { padding ->
        Column(
            Modifier
                .fillMaxSize()
                .padding(padding)
                .couiVerticalScroll(rememberScrollState())
                .padding(
                    PaddingValues(
                        start = ScnuSpace.m,
                        end = ScnuSpace.m,
                        top = scnuTopInset() + ScnuSpace.s,
                        bottom = ScnuSpace.xl + LocalScnuNavBarInset.current,
                    ),
                ),
            verticalArrangement = Arrangement.spacedBy(ScnuSpace.m),
        ) {
            vm.notice?.let { text ->
                ScnuNotice(
                    text = text,
                    tone = ScnuNoticeTone.Info,
                    action = {
                        Text(
                            "知道了",
                            style = ScnuType.Caption,
                            color = MaterialTheme.colorScheme.primary,
                            modifier = Modifier.quiet(onClick = vm::clearNotice),
                        )
                    },
                )
            }

            if (!vm.cloudLoggedIn) {
                // 2.2.13：AI 一律要求登录，所以未登录时本页不给任何配置入口 ——
                // 否则用户会看到「我有配置但用不了」，然后去猜为什么。
                SignedOutGuide(nav)
            } else {
                ServiceSourceGroup(nav, vm)
                UsageGroup(vm)
                SelfConfigGroup(nav, vm)
                BehaviourGroup(vm)
            }
            FooterGroup(nav, vm)
        }
    }
}

/**
 * 未登录时的整页引导（2.2.13）。
 *
 * 与 AI 助手页同一套卖点：先说「登录能得到什么」，再给一个按钮。
 * 不讲 Base URL、不讲 Key —— 会自己配接口的人是极少数。
 */
@Composable
private fun SignedOutGuide(nav: NavController) {
    val cs = MaterialTheme.colorScheme
    Column(
        Modifier.fillMaxWidth().padding(top = ScnuSpace.l, bottom = ScnuSpace.m),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        Icon(
            AiIcons.Sparkles,
            contentDescription = null,
            tint = cs.primary,
            modifier = Modifier.size(56.dp),
        )
        Spacer(Modifier.height(ScnuSpace.m))
        Text(
            "登录后即可使用 AI 服务",
            style = ScnuType.RowTitle,
            color = cs.onSurface,
            textAlign = TextAlign.Center,
        )
        Spacer(Modifier.height(ScnuSpace.xxs))
        Text(
            "登录 Dreamcamellia 账号后默认就能用官方模型，不需要自己申请接口或填 Key。" +
                "需要的话，登录后也可以在这里换成自己的模型服务。",
            style = ScnuType.RowSummary,
            color = cs.onSurfaceVariant,
            textAlign = TextAlign.Center,
            modifier = Modifier.padding(horizontal = ScnuSpace.l),
        )
        Spacer(Modifier.height(ScnuSpace.m))
        ScnuPrimaryButton(
            text = "去登录 / 注册",
            onClick = { nav.navigate("account") },
        )
    }
}

/* ─────────────────────────── 服务来源 ─────────────────────────── */

@Composable
private fun ServiceSourceGroup(nav: NavController, vm: AiServiceViewModel) {
    val cs = MaterialTheme.colorScheme
    ScnuSectionTitle("服务来源")

    ScnuGroup {
        ScnuRow(
            title = "官方服务",
            // 2.2.14：不再写「每天 10 万 token」。额度只在我们后台算，
            // 界面上只体现为「有免费额度」+ 剩余百分比。
            summary = when {
                !vm.cloudLoggedIn -> "登录后即可使用"
                vm.usingOfficial -> "正在使用 · 每天有免费额度"
                else -> "由 Dreamcamellia 提供，每天有免费额度"
            },
            icon = Icons.Filled.Cloud,
            iconTint = cs.primary,
            trailing = {
                RadioDot(selected = vm.usingOfficial, enabled = vm.cloudLoggedIn)
            },
            enabled = vm.cloudLoggedIn,
            onClick = { if (vm.cloudLoggedIn) vm.useOfficial() },
        )
        if (!vm.cloudLoggedIn) {
            ScnuDivider(startIndent = IconRowIndent)
            ScnuRow(
                title = "去登录",
                summary = vm.cloudAccount.ifBlank { "登录后即可使用官方服务，不用自己填 Key" },
                icon = Icons.Filled.Key,
                iconTint = cs.primary,
                // 2.2.13：账号页是身份入口；云同步页只管同步，没登录时进去是空的。
                onClick = { nav.navigate("account") },
            )
        }
    }

    if (!vm.cloudLoggedIn) {
        ScnuNotice(
            text = "官方服务需要 Dreamcamellia 账号。它和学校教务的登录是两回事，" +
                "在「账号管理」里登录即可。",
            tone = ScnuNoticeTone.Info,
        )
    }
}

/* ─────────────────────────── 用量 ─────────────────────────── */

/**
 * 用量：**只看用户自己配置的接口**（2.2.18）。
 *
 * 官方服务那一半整段删掉了 —— 那笔账是服务器在算的运营数据，不该出现在学生页面上。
 * 剩下的三块：今天的自配消耗、近 7/30 天、最近 14 天单色柱图；
 * 再加上官方服务的**额度剩余比例条**（只有百分比，没有 token 数，也没有限额总额）。
 * 那条不是「用量」，是「今天还能不能问」，所以要留。
 */
@Composable
private fun UsageGroup(vm: AiServiceViewModel) {
    val cs = MaterialTheme.colorScheme
    val quota = vm.cloudQuota

    ScnuSectionTitle("用量")

    ScnuGroup(title = "今天") {
        Column(Modifier.fillMaxWidth().padding(ScnuGeometry.CardInset)) {
            if (vm.todaySelf.requests > 0) {
                Text(
                    formatTokens(vm.todaySelf.total),
                    style = ScnuType.PageTitleExpanded,
                    color = cs.onSurface,
                )
                Text(
                    "自己配置的接口 · 输入 ${formatTokens(vm.todaySelf.tokensIn)}" +
                        " · 输出 ${formatTokens(vm.todaySelf.tokensOut)}",
                    style = ScnuType.Caption,
                    color = cs.onSurfaceVariant,
                )
            } else {
                Text(
                    "今天还没用自己的接口。",
                    style = ScnuType.RowSummary,
                    color = cs.onSurfaceVariant,
                )
            }
            if (quota != null) {
                Spacer(Modifier.height(ScnuSpace.m))
                QuotaRemainingBar(
                    percent = quota.percent,
                    resetText = if (quota.unlimited) "不限额度，每天 0 点重置"
                    else "${quota.resetText} 重置",
                    unlimited = quota.unlimited,
                )
            }
        }
    }

    ScnuGroup {
        UsageRow(title = "近 7 天", day = vm.weekTotal)
        ScnuDivider(startIndent = IconRowIndent)
        UsageRow(title = "近 30 天", day = vm.monthTotal)
    }

    val selfColor = MaterialTheme.colorScheme.primary
    ScnuGroup {
        Column(Modifier.fillMaxWidth().padding(ScnuGeometry.CardInset)) {
            ScnuBarChart(
                points = vm.trend.map { (day, total) ->
                    BarPoint(
                        label = day.takeLast(2),
                        value = total,
                        highlighted = day == vm.trend.lastOrNull()?.first,
                    )
                },
                title = "最近 14 天",
                emptyText = "还没有用量。发一条消息试试。",
            )
        }
    }

    when {
        quota == null && vm.quotaError != null -> ScnuNotice(
            text = "拿不到今日剩余的额度（${vm.quotaError}）。本机记的用量仍然准确。",
            tone = ScnuNoticeTone.Warning,
        )
        quota != null && !quota.available -> ScnuNotice(
            text = "服务端还没有配置可用的 AI 上游，官方服务暂时不可用。",
            tone = ScnuNoticeTone.Error,
        )
    }

    Text(
        "用量由本机统计，不记录对话内容。官方服务的剩余额度以服务端为准。",
        style = ScnuType.Caption,
        color = cs.onSurfaceVariant,
    )
}

/** 一行「近 N 天」用量。2.2.18 起只有自配一份 —— 官方那一行删掉了。 */
@Composable
private fun UsageRow(title: String, day: cn.edu.sicnu.scnujw.core.ai.AiUsageStore.Day) {
    ScnuRow(
        title = title,
        summary = "${formatTokens(day.total)} token · ${day.requests} 次",
        icon = Icons.Filled.BarChart,
        iconTint = MaterialTheme.colorScheme.primary,
    )
}

/* ─────────────────────────── 自己配置的接口 ─────────────────────────── */

/**
 * 自己配置的接口 —— **主容器包办单接口的全部配置**（2.2.18）。
 *
 * 2.2.14 这里是「三格简表 + 一行『更多配置项』跳页」。用户的原话是「那个容器太简略了，
 * 常用供应商、拉取模型列表、检测连接相关的也全部放到页面的主容器，『更多配置项』直接删了」。
 *
 * 现在这一组按顺序给：常用供应商（点一下预填地址）→ 接口地址 / 模型 / Key →
 * 拉取模型列表 + 候选 → 测试连接 / 保存并启用。多份配置的增删仍去 `ai_config`
 * （那是另一件事：一个人通常只有一个自己的 Key）。
 */
@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun SelfConfigGroup(nav: NavController, vm: AiServiceViewModel) {
    val cs = MaterialTheme.colorScheme
    ScnuSectionTitle("自己配置的接口")

    val mine = vm.selfConfigs.firstOrNull { it.usable }
    if (mine == null) {
        ScnuGroup {
            Column(Modifier.fillMaxWidth().padding(ScnuGeometry.CardInset)) {
                Text(
                    "想用别的模型？选一个常用供应商，或直接填下面三项。",
                    style = ScnuType.RowSummary,
                    color = cs.onSurface,
                )
                Spacer(Modifier.height(ScnuSpace.s))

                // ── 常用供应商：点一下预填接口地址，模型候选跟着换 ──
                FlowRow(
                    Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(ScnuSpace.xs),
                    verticalArrangement = Arrangement.spacedBy(ScnuSpace.xs),
                ) {
                    AiProviders.all
                        .filterNot { it.id == AiProviders.OFFICIAL_ID }
                        .take(QUICK_PROVIDER_COUNT)
                        .forEach { p ->
                            ScnuChip(
                                selected = vm.selfProviderId == p.id,
                                onClick = { vm.applySelfProvider(p.id) },
                                label = p.label,
                            )
                        }
                }
                Spacer(Modifier.height(ScnuSpace.s))

                ScnuTextField(
                    value = vm.selfBaseUrl,
                    onValueChange = vm::editSelfBaseUrl,
                    label = "接口地址（Base URL）",
                    placeholder = "https://api.deepseek.com/v1",
                    modifier = Modifier.fillMaxWidth(),
                )
                Spacer(Modifier.height(ScnuSpace.xs))
                // 模型名 + 右侧「选择」（2.2.19）。
                //
                // 之前候选是一排 chip，最多只画 6 个（`QUICK_MODEL_COUNT`）——
                // 一个网关动辄上百个模型，chip 那条路注定只露冰山一角。
                // 现在与 `ai_config` 页同一形态：输入框照旧可填，右边一个按钮打开
                // 可搜索的单选弹窗（`ScnuOptionDialog`，超过 12 条自动带搜索）。
                var modelPicker by remember { mutableStateOf(false) }
                Row(
                    Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(ScnuSpace.s),
                    verticalAlignment = Alignment.Bottom,
                ) {
                    ScnuTextField(
                        value = vm.selfModel,
                        onValueChange = vm::editSelfModel,
                        label = "模型名",
                        placeholder = "deepseek-chat",
                        modifier = Modifier.weight(1f),
                    )
                    ScnuPrimaryButton(
                        text = "选择",
                        onClick = { modelPicker = true },
                        enabled = vm.models.isNotEmpty(),
                        variant = ScnuButtonVariant.Secondary,
                    )
                }
                if (modelPicker) {
                    ScnuOptionDialog(
                        visible = true,
                        title = "选择模型",
                        options = vm.models.map { m ->
                            ScnuOption(id = m, label = m, subtitle = vm.modelSource.label)
                        },
                        selected = vm.selfModel,
                        searchable = vm.models.size > 12,
                        onSelect = {
                            vm.selectModel(it)
                            modelPicker = false
                        },
                        onDismissRequest = { modelPicker = false },
                    )
                }
                Spacer(Modifier.height(ScnuSpace.xs))
                ScnuTextField(
                    value = vm.selfKey,
                    onValueChange = vm::editSelfKey,
                    label = "API Key",
                    placeholder = "sk-...",
                    // Key 走密码掩码：这一行会被旁人看到，而它是唯一「泄露即真金白银」的东西
                    visualTransformation = PasswordVisualTransformation(),
                    modifier = Modifier.fillMaxWidth(),
                )

                // ── 拉取模型列表 + 候选 ──
                // 「候选」是本地已有的（24h 缓存 / 供应商预置），「拉取」是真发一次请求。
                // 两个入口分开，是因为代价差一个数量级：前者零网络，后者要一次往返。
                Spacer(Modifier.height(ScnuSpace.xs))
                Row(
                    Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(ScnuSpace.xs),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    ScnuPrimaryButton(
                        text = if (vm.fetchingModels) "拉取中…" else "拉取模型列表",
                        onClick = vm::fetchSelfModels,
                        enabled = !vm.fetchingModels && vm.selfBaseUrl.isNotBlank(),
                        variant = ScnuButtonVariant.Text,
                    )
                    Text(
                        if (vm.models.isEmpty()) "" else "${vm.models.size} 个候选 · ${vm.modelSource.label}",
                        style = ScnuType.Caption,
                        color = cs.onSurfaceVariant,
                    )
                }
                vm.modelsError?.let {
                    Spacer(Modifier.height(ScnuSpace.xs))
                    ScnuNotice(text = it, tone = ScnuNoticeTone.Warning)
                }

                // ── 测试连接 / 保存并启用 ──
                Spacer(Modifier.height(ScnuSpace.s))
                Row(
                    Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(ScnuSpace.xs),
                ) {
                    ScnuPrimaryButton(
                        text = "保存并启用",
                        onClick = vm::saveSelf,
                        enabled = vm.canSaveSelf,
                        modifier = Modifier.weight(1f),
                    )
                    ScnuPrimaryButton(
                        text = if (vm.testingSelf) "测试中…" else "测试连接",
                        onClick = vm::testSelf,
                        variant = ScnuButtonVariant.Secondary,
                        enabled = vm.canSaveSelf && !vm.testingSelf,
                        modifier = Modifier.weight(1f),
                    )
                }
                vm.selfTestResult?.let {
                    Spacer(Modifier.height(ScnuSpace.xs))
                    Text(
                        it,
                        style = ScnuType.Caption,
                        color = if (vm.selfTestOk) cs.primary else cs.error,
                    )
                }
                Spacer(Modifier.height(ScnuSpace.xs))
                Text(
                    "不填也没关系 —— 登录后默认就用官方服务。想用别的模型再填这里。",
                    style = ScnuType.Caption,
                    color = cs.onSurfaceVariant,
                )
            }
        }
    } else {
        ScnuGroup {
            Column(Modifier.fillMaxWidth().padding(ScnuGeometry.CardInset)) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Icon(Icons.Filled.Badge, contentDescription = null, tint = cs.primary)
                    Spacer(Modifier.width(ScnuSpace.xs))
                    Column(Modifier.weight(1f)) {
                        // 2.2.14：不显示模型名（与抽屉摘要同一口径）
                        Text(
                            AiProviders.labelOf(mine.providerId).ifBlank { "自定义接口" },
                            style = ScnuType.RowTitle,
                            color = cs.onSurface,
                        )
                        Text(
                            "已保存 · Key ${mine.maskedKey}",
                            style = ScnuType.Caption,
                            color = cs.onSurfaceVariant,
                        )
                    }
                    RadioDot(selected = vm.usingSelf(mine.id), enabled = true)
                }
                Spacer(Modifier.height(ScnuSpace.s))
                Row(
                    Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(ScnuSpace.xs),
                ) {
                    ScnuPrimaryButton(
                        text = if (vm.usingSelf(mine.id)) "正在使用" else "启用",
                        onClick = { vm.useSelf(mine.id) },
                        enabled = !vm.usingSelf(mine.id),
                        modifier = Modifier.weight(1f),
                    )
                    ScnuPrimaryButton(
                        text = "停用",
                        onClick = { vm.disableSelf(mine.id) },
                        variant = ScnuButtonVariant.Secondary,
                        modifier = Modifier.weight(1f),
                    )
                }
            }
        }
    }

    // 多份配置（一个人通常只有一个自己的 Key，所以这里只是入口，不是主表单）。
    // 2.2.18：原来那行叫「更多配置项 / 温度、请求头、多份配置」—— 温度和请求头早在
    // 2.1.9 就从界面上撤了，那行文案已经名不副实；现在只留下真正还在做的事。
    ScnuGroup {
        ScnuRow(
            title = "管理多份配置",
            summary = "同时保存多套接口，随时切换",
            icon = Icons.Filled.List,
            iconTint = cs.primary,
            onClick = { nav.navigate("ai_config") },
        )
    }
}

/* ─────────────────────────── 相关开关 ─────────────────────────── */

@Composable
private fun BehaviourGroup(vm: AiServiceViewModel) {
    ScnuSectionTitle("AI 还用在哪些地方")

    ScnuGroup {
        ScnuRow(
            title = "AI 解析取件码",
            summary = if (vm.pickupNotifyOn) {
                "正则认不出来时交给当前选中的服务；只发脱敏后的片段"
            } else {
                "先在上面的「快递取件」里打开「从通知读取取件码」"
            },
            icon = Icons.Filled.MarkEmailRead,
            iconTint = MaterialTheme.colorScheme.primary,
            trailing = {
                ScnuCouiSwitch(
                    checked = vm.pickupAiOn,
                    onCheckedChange = vm::setPickupAi,
                    enabled = vm.pickupNotifyOn,
                )
            },
        )
        ScnuDivider(startIndent = IconRowIndent)
        ScnuRow(
            title = "助手头像",
            summary = "关闭后不再显示头像，长回答能多出一截横向空间",
            icon = Icons.Filled.EmojiEmotions,
            iconTint = MaterialTheme.colorScheme.primary,
            trailing = {
                ScnuCouiSwitch(
                    checked = vm.avatarOn,
                    onCheckedChange = vm::setAvatar,
                )
            },
        )
    }
}

/* ─────────────────────────── 清理 ─────────────────────────── */

@Composable
private fun FooterGroup(nav: NavController, vm: AiServiceViewModel) {
    val cs = MaterialTheme.colorScheme
    val ctx = LocalContext.current
    // 2.2.14：人设页本版只对管理员显示。接口本身对所有登录用户开放
    // （换自己的人设不是越权），只是这一版不把入口给普通人。
    val isAdmin = CloudSessionStore.isAdmin(ctx)
    // 「消息集成」那一行与路由用的必须是**同一个**判据（2.2.21）：
    // 路由与取件码页面板都用 `AdminGate.visible`，而这里原本是更窄的 `isAdmin` ——
    // 结果 debug 包上靠设备白名单进来的管理员，路由还在、这一行却不显示。
    val toolsAdmin = remember(ctx) { AdminGate.visible(ctx) }

    ScnuSectionTitle("维护")

    ScnuGroup {
        ScnuRow(
            title = "记忆",
            summary = if (vm.memoryCount > 0) "已记住 ${vm.memoryCount} 条 · 查看或清理" else "查看助手记住了什么",
            icon = Icons.Filled.EditNote,
            iconTint = cs.primary,
            onClick = { nav.navigate("ai_memory_page") },
        )
        if (isAdmin) {
            ScnuDivider(startIndent = IconRowIndent)
            ScnuRow(
                title = "人设",
                summary = "换个性格的助手（只对新对话生效）",
                icon = Icons.Filled.Face,
                iconTint = cs.primary,
                onClick = { nav.navigate("ai_persona") },
            )
        }
        // 2.2.19：「消息集成」的第二入口。取件码页底部也有一处 ——
        // 排查通知的人可能从「AI 服务」（管着「AI 解析取件码」开关的那一页）找过来。
        // 2.2.21：这一行**不能**放在上面的 `if (isAdmin)` 里。`isAdmin` 只看云端角色，
        // 而路由 `pickup_feed` 与取件码页面板都按 `AdminGate.visible` 判 ——
        // 放进去的结果是 debug 包上靠设备白名单进来的管理员「路由在、入口不在」。
        if (toolsAdmin) {
            ScnuDivider(startIndent = IconRowIndent)
            ScnuRow(
                title = "消息集成",
                summary = "看到底有没有收到通知、卡在哪一步（仅本机保存）",
                icon = Icons.Filled.NotificationsActive,
                iconTint = cs.primary,
                onClick = { nav.navigate("pickup_feed") },
            )
        }
        ScnuDivider(startIndent = IconRowIndent)
        ScnuRow(
            title = "清空本机用量记录",
            summary = "只清这台设备上的统计，服务端记的那份不受影响",
            icon = Icons.Filled.DeleteSweep,
            onClick = vm::clearUsage,
        )
        ScnuDivider(startIndent = IconRowIndent)
        ScnuRow(
            title = "清空模型列表缓存",
            summary = "下次进配置页会重新拉一次",
            icon = Icons.Filled.DeleteSweep,
            onClick = vm::clearModelCache,
        )
    }

    ScnuPrimaryButton(
        text = "去 AI 助手",
        // 2.2.18：走 openFeatureRoute 而不是裸 navigate —— `ai` 已经是底栏 tab 根页时
        // 裸 navigate 会压出第二个 `ai` 条目、第二个 AiViewModel，两份在途状态互相看不见。
        onClick = { nav.openFeatureRoute("ai", TabPrefs.load(ctx)) },
        variant = cn.edu.sicnu.scnujw.ui.common.ScnuButtonVariant.Text,
        modifier = Modifier.fillMaxWidth(),
    )
}

/* ─────────────────────────── 小组件 ─────────────────────────── */

private val IconRowIndent = 56.dp

/**
 * 「常用供应商」在主容器里放几个（2.2.18）。
 *
 * 与 `AiConfigScreen.QUICK_START_COUNT = 5` 同一个数量级：主容器是「配一个接口」的快捷路径，
 * 放太多反而变成选型负担；各家全量仍在 `ai_config` 的搜索式供应商选择器里。
 */
private const val QUICK_PROVIDER_COUNT = 5

/** 行内文字按钮：去掉水波与放大，避免在一个 notice 里凭空多出一块可点击面。 */

/** 单选圆点。用图形而不是颜色表达「当前选中」，色弱用户也能分辨。 */
@Composable
private fun RadioDot(selected: Boolean, enabled: Boolean) {
    val cs = MaterialTheme.colorScheme
    androidx.compose.foundation.layout.Box(
        Modifier
            .height(28.dp)
            .padding(horizontal = 2.dp),
        contentAlignment = androidx.compose.ui.Alignment.Center,
    ) {
        Text(
            if (selected) "●" else "○",
            style = ScnuType.RowTitle,
            color = when {
                !enabled -> cs.onSurfaceVariant.copy(alpha = 0.4f)
                selected -> cs.primary
                else -> cs.onSurfaceVariant
            },
        )
    }
}

/** 大数字加千分位，超过一万再缩成「x.x 万」，避免一长串让人读不出量级。 */
internal fun formatTokens(value: Long): String = when {
    value <= 0L -> "0"
    value < 10_000L -> value.toString()
    value < 100_000_000L -> {
        val wan = value / 10_000.0
        val text = if (wan >= 100) "%.0f".format(wan) else "%.1f".format(wan)
        "${text.trimEnd('0').trimEnd('.')} 万"
    }
    else -> "${value / 100_000_000.0}".let { "%.1f".format(it.toDouble()).trimEnd('0').trimEnd('.') } + " 亿"
}
