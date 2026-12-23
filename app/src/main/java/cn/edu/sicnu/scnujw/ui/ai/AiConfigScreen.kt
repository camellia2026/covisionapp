package cn.edu.sicnu.scnujw.ui.ai

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Close
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.unit.dp
import androidx.lifecycle.viewmodel.compose.viewModel
import androidx.navigation.NavController
import cn.edu.sicnu.scnujw.core.ai.AiConfig
import cn.edu.sicnu.scnujw.core.ai.AiProviders
import cn.edu.sicnu.scnujw.ui.common.LocalScnuNavBarInset
import cn.edu.sicnu.scnujw.ui.common.ScnuButtonVariant
import cn.edu.sicnu.scnujw.ui.common.ScnuChip
import cn.edu.sicnu.scnujw.ui.common.ScnuDivider
import cn.edu.sicnu.scnujw.ui.common.ScnuDialog
import cn.edu.sicnu.scnujw.ui.common.ScnuGroup
import cn.edu.sicnu.scnujw.ui.common.ScnuNotice
import cn.edu.sicnu.scnujw.ui.common.ScnuNoticeTone
import cn.edu.sicnu.scnujw.ui.common.ScnuOption
import cn.edu.sicnu.scnujw.ui.common.ScnuOptionDialog
import cn.edu.sicnu.scnujw.ui.common.ScnuPage
import cn.edu.sicnu.scnujw.ui.common.ScnuPickerRow
import cn.edu.sicnu.scnujw.ui.common.ScnuPrimaryButton
import cn.edu.sicnu.scnujw.ui.common.ScnuRow
import cn.edu.sicnu.scnujw.ui.common.TabPrefs
import cn.edu.sicnu.scnujw.ui.openFeatureRoute
import cn.edu.sicnu.scnujw.ui.common.ScnuSectionTitle
import cn.edu.sicnu.scnujw.ui.common.ScnuTextField
import cn.edu.sicnu.scnujw.ui.common.ScnuTopTextAction
import cn.edu.sicnu.scnujw.ui.common.scnuTopInset
import cn.edu.sicnu.scnujw.ui.theme.ScnuSpace
import cn.edu.sicnu.scnujw.ui.theme.ScnuType
import com.itos.coui.scroll.couiVerticalScroll

/** 快速开始里露出几个供应商（其余在下拉里）。 */
private const val QUICK_START_COUNT = 5

/**
 * AI 配置（route `ai_config`，从「我的 → 个性化」进入）。
 *
 * 两种形态：
 *  - 列表：已有配置 + 「新建」；点行进入编辑，点「设为当前」切换生效配置；
 *  - 编辑：名称 / Base URL / 模型 / API Key / 系统提示词 / 温度 / max tokens +「测试连接」。
 *
 * API Key 输入框用密码掩码；已保存的 Key 回显为 `sk-****abcd`，用户不重新输入就不会被覆盖。
 */
@Composable
fun AiConfigScreen(
    nav: NavController,
    vm: AiConfigViewModel = viewModel(),
) {
    val ctx = LocalContext.current
    LaunchedEffect(Unit) { vm.load(ctx) }

    val draft = vm.draft
    ScnuPage(
        title = if (draft == null) "AI 配置" else if (vm.editingExisting) "编辑配置" else "新建配置",
        wideMaxWidth = 720.dp,
        onBack = if (draft != null) ({ vm.cancelDraft() }) else null,
        largeTitle = false,
        actions = {
            if (draft == null) {
                ScnuTopTextAction(text = "新建", onClick = { vm.newDraft() })
            } else {
                ScnuTopTextAction(text = "取消", onClick = { vm.cancelDraft() })
            }
        },
    ) { padding ->
        if (draft == null) {
            ConfigList(
                vm = vm,
                padding = padding,
                // 2.2.18：复用已有的 `ai` 根页，不压第二个实例（见 AiServiceScreen 同一处注释）。
                onOpenAi = { nav.openFeatureRoute("ai", TabPrefs.load(ctx)) },
            )
        } else {
            ConfigEditor(vm = vm, draft = draft, padding = padding, onSaved = { nav.navigateUp() })
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun ConfigList(
    vm: AiConfigViewModel,
    padding: PaddingValues,
    onOpenAi: () -> Unit,
) {
    val cs = MaterialTheme.colorScheme
    // 2.2.10：待确认删除的那一份。null 表示没有弹窗。
    var pendingDelete by remember { mutableStateOf<AiConfig?>(null) }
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
        if (vm.configs.isEmpty()) {
            ScnuNotice(
                text = "还没有配置。支持任意 OpenAI 兼容端点；Key 用 Android Keystore 加密，只存在本机。",
                tone = ScnuNoticeTone.Info,
            )
        }
        // 2.2.4：快速开始 —— 点一下就把地址与模型填好，只剩下贴 Key。
        ScnuSectionTitle("常用供应商")
        Text(
            "选一个就会预填接口地址与模型；地址与模型都可以再改。",
            style = ScnuType.Caption,
            color = cs.onSurfaceVariant,
        )
        FlowRow(
            Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(ScnuSpace.xs),
            verticalArrangement = Arrangement.spacedBy(ScnuSpace.xs),
        ) {
            AiProviders.all.take(QUICK_START_COUNT).forEach { p ->
                ScnuChip(
                    selected = false,
                    onClick = { vm.newDraftFrom(p.id) },
                    label = p.label,
                )
            }
        }
        if (vm.configs.isEmpty()) {
            ScnuPrimaryButton(
                text = "自定义配置",
                onClick = { vm.newDraft() },
                modifier = Modifier.fillMaxWidth(),
                variant = ScnuButtonVariant.Secondary,
            )
        } else {
            ScnuSectionTitle("已保存", count = "${vm.configs.size} 个")
            ScnuGroup {
                vm.configs.forEachIndexed { index, cfg ->
                    if (index > 0) ScnuDivider()
                    ScnuRow(
                        title = cfg.name,
                        summary = buildString {
                            append(AiProviders.labelOf(cfg.providerId))
                            append(" · ")
                            append(cfg.model.ifBlank { "未填模型" })
                            if (cfg.needsKey) {
                                append(" · ")
                                append(cfg.maskedKey)
                            }
                            if (cfg.id == vm.activeId) append(" · 当前使用")
                        },
                        onClick = { vm.edit(cfg) },
                        trailing = {
                            Row(
                                horizontalArrangement = Arrangement.spacedBy(ScnuSpace.xxs),
                                verticalAlignment = androidx.compose.ui.Alignment.CenterVertically,
                            ) {
                                if (cfg.id != vm.activeId) {
                                    ScnuPrimaryButton(
                                        text = "设为当前",
                                        onClick = { vm.setActive(cfg) },
                                        variant = ScnuButtonVariant.Text,
                                    )
                                }
                                // 2.2.10：列表里直接删，不用先进编辑器。会弹一次确认 ——
                                // 配置里存着 API Key，删错了只能重新贴一遍。
                                IconButton(
                                    onClick = { pendingDelete = cfg },
                                    modifier = Modifier.size(36.dp),
                                ) {
                                    Icon(
                                        Icons.Filled.Close,
                                        contentDescription = "删除「${cfg.name}」",
                                        tint = cs.onSurfaceVariant,
                                        modifier = Modifier.size(18.dp),
                                    )
                                }
                            }
                        },
                    )
                }
            }
            ScnuPrimaryButton(
                text = "新建配置",
                onClick = { vm.newDraft() },
                modifier = Modifier.fillMaxWidth(),
                variant = ScnuButtonVariant.Secondary,
            )
            ScnuPrimaryButton(
                text = "去 AI 助手",
                onClick = onOpenAi,
                modifier = Modifier.fillMaxWidth(),
                variant = ScnuButtonVariant.Text,
            )
        }
    }

    // 2.2.10：列表里点「×」先问一句。
    //
    // 为什么必须问：这份配置里存着 API Key（`AiConfigStore` 单独加密存），删掉之后
    // 只能回到供应商后台重新生成一个再贴进来。编辑器里那个「删除这份配置」按钮
    // 也是同一类不可逆操作，同样应当确认。
    pendingDelete?.let { target ->
        ScnuDialog(
            visible = true,
            onDismissRequest = { pendingDelete = null },
            title = "删除这份配置？",
            message = if (target.id == vm.activeId) {
                "「${target.name}」正在使用中。删除后会切换到剩下的第一份配置；" +
                    "如果没有别的配置了，AI 助手暂时不能使用。已保存的 API Key 会一起删除。"
            } else {
                "「${target.name}」以及它保存的 API Key 会一起删除，之后只能重新填写。"
            },
            confirmText = "删除",
            onConfirm = {
                vm.delete(target)
                pendingDelete = null
            },
            dismissText = "取消",
            destructive = true,
        )
    }
}

@Composable
private fun ConfigEditor(
    vm: AiConfigViewModel,
    draft: AiConfig,
    padding: PaddingValues,
    onSaved: () -> Unit,
) {
    val cs = MaterialTheme.colorScheme
    var providerPicker by remember { mutableStateOf(false) }
    var confirmDelete by remember { mutableStateOf(false) }
    var modelPicker by remember { mutableStateOf(false) }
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
        // 供应商：决定认证头与预填值，不影响请求地址（地址永远以 Base URL 为准）
        ScnuPickerRow(
            label = "供应商",
            value = AiProviders.labelOf(draft.providerId),
            onClick = { providerPicker = true },
        )
        ScnuTextField(
            value = draft.name,
            onValueChange = { v -> vm.updateDraft { it.copy(name = v) } },
            label = "名称",
        )
        ScnuTextField(
            value = draft.baseUrl,
            onValueChange = { v -> vm.updateDraft { it.copy(baseUrl = v) } },
            label = "Base URL",
            placeholder = "https://api.example.com/v1",
            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Uri),
            // 明文 http 在发行版里连不通（系统层面拒绝），在这里就说清楚，
            // 而不是让用户对着「TLS 握手失败」猜。
            error = AiProviders.cleartextWarning(draft.baseUrl),
        )
        Text(
            "只写域名会自动补 https:// 与 /v1；粘完整 /chat/completions 也能识别。",
            style = ScnuType.Caption,
            color = cs.onSurfaceVariant,
        )

        // 2.2.5：这家除了 Key 还要额外请求头（目前只有 opencode）。
        // 只在预设声明需要时出现 —— 其余供应商多一个空字段只会让人猜「这里该填什么」。
        val provider = AiProviders.byId(draft.providerId)
        if (provider.needsExtraHeaders) {
            var headersText by remember(draft.id, draft.providerId) {
                androidx.compose.runtime.mutableStateOf(
                    draft.extraHeaders.entries.joinToString("\n") { "${it.key}: ${it.value}" },
                )
            }
            ScnuTextField(
                value = headersText,
                onValueChange = { v ->
                    headersText = v
                    vm.updateDraft { it.copy(extraHeaders = parseHeaders(v)) }
                },
                label = "额外请求头",
                placeholder = "x-opencode-session: <你的值>",
                singleLine = false,
                minLines = 2,
            )
            provider.extraHeadersHint?.let {
                Text(it, style = ScnuType.Caption, color = cs.onSurfaceVariant)
            }
        }

        if (draft.needsKey) {
            ScnuTextField(
                value = vm.draftKey,
                onValueChange = { vm.draftKey = it },
                label = "API Key",
                placeholder = if (vm.editingExisting) draft.maskedKey else "sk-…",
                keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Password),
                visualTransformation = PasswordVisualTransformation(),
            )
        } else {
            // 本地模型（Ollama / LM Studio）不需要 Key：与其显示一个空的关键输入框，
            // 不如说明为什么不用填。
            ScnuNotice(
                text = "这个供应商走本机，不需要 API Key。",
                tone = ScnuNoticeTone.Info,
            )
        }
        // 模型：可以手填，也可以从候选里选 / 现场拉取
        Row(
            Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(ScnuSpace.s),
            verticalAlignment = androidx.compose.ui.Alignment.Bottom,
        ) {
            ScnuTextField(
                value = draft.model,
                onValueChange = { v -> vm.updateDraft { it.copy(model = v) } },
                label = "模型",
                placeholder = "deepseek-chat / gpt-4o-mini …",
                modifier = Modifier.weight(1f),
            )
            ScnuPrimaryButton(
                text = if (vm.models.isEmpty()) "候选" else "选择",
                onClick = { modelPicker = true },
                enabled = vm.models.isNotEmpty(),
                variant = ScnuButtonVariant.Secondary,
            )
        }
        Row(
            Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(ScnuSpace.s),
            verticalAlignment = androidx.compose.ui.Alignment.CenterVertically,
        ) {
            ScnuPrimaryButton(
                text = if (vm.fetchingModels) "拉取中…" else "拉取模型列表",
                onClick = { vm.fetchModels() },
                enabled = !vm.fetchingModels,
                variant = ScnuButtonVariant.Text,
            )
            Text(
                if (vm.models.isEmpty()) "" else "${vm.models.size} 个候选 · ${vm.modelSource.label}",
                style = ScnuType.Caption,
                color = cs.onSurfaceVariant,
            )
        }
        vm.modelsError?.let { ScnuNotice(text = it, tone = ScnuNoticeTone.Warning) }

        // 2.1.9：系统提示词 / 温度 / 最大 tokens 不再对用户暴露。
        // 这三项是「调模型」的参数，不是使用这个助手需要决定的事；系统提示词改由
        // `core/ai/AiPrompt.kt` 内置（分段的领域提示词），温度与上限是固定常量。

        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(ScnuSpace.s)) {
            ScnuPrimaryButton(
                text = if (vm.testing) "测试中…" else "测试连接",
                onClick = { vm.test() },
                enabled = !vm.testing,
                variant = ScnuButtonVariant.Secondary,
                modifier = Modifier.weight(1f),
            )
            ScnuPrimaryButton(
                text = "保存",
                onClick = { vm.save(onSaved) },
                modifier = Modifier.weight(1f),
            )
        }

        vm.testResult?.let {
            ScnuNotice(
                text = it,
                tone = if (vm.testOk) ScnuNoticeTone.Info else ScnuNoticeTone.Error,
            )
        }

        if (vm.editingExisting) {
            Spacer(Modifier.height(ScnuSpace.s))
            ScnuPrimaryButton(
                text = "删除这份配置",
                // 2.2.10：与列表里的「×」同一个确认口径 —— 删掉之后 API Key 也就没了
                onClick = { confirmDelete = true },
                variant = ScnuButtonVariant.Destructive,
                modifier = Modifier.fillMaxWidth(),
            )
        }

        // 2.2.3：说明 AI 能做哪些事。只读，不是开关 —— 用户明确不要权限矩阵，
        // 所以这里只写「能做什么」与「只能改本地数据」这条边界。
        //
        // 2.2.15：技能清单改为**从注册表派生**。这段以前是硬编码的一句话，
        // 2.2.9 加了 QQ 频道后没人回来改，于是界面说能做 8 件事，
        // 实际上模型能调用 5 个技能以外的东西。现在加技能不用再记得改这里。
        Spacer(Modifier.height(ScnuSpace.m))
        ScnuSectionTitle("AI 能做什么")
        Text(
            "AI 会按你问的内容自动切换技能：${skillLabels()}。" +
                "查数据不需要确认；改数据（本地课程、今日待办、QQ 频道发帖）会先逐项列出，" +
                "你勾选之后才写入。",
            style = ScnuType.Caption,
            color = cs.onSurfaceVariant,
        )
        Text(
            "教务同步来的课表与成绩只能看，不能改 —— AI 加的课属于「本地课程」，不会同步回教务。",
            style = ScnuType.Caption,
            color = cs.onSurfaceVariant,
        )
    }

    if (providerPicker) {
        ScnuOptionDialog(
            visible = true,
            title = "选择供应商",
            options = AiProviders.all.map { p ->
                ScnuOption(
                    id = p.id,
                    label = p.label,
                    subtitle = p.baseUrl.ifBlank { "自己填地址" },
                    group = if (p.id == AiProviders.CUSTOM_ID) "其它" else "常用供应商",
                )
            },
            selected = draft.providerId,
            searchable = true,
            onSelect = {
                vm.applyProvider(it)
                providerPicker = false
            },
            onDismissRequest = { providerPicker = false },
        )
    }

    if (modelPicker) {
        ScnuOptionDialog(
            visible = true,
            title = "选择模型",
            options = vm.models.map { ScnuOption(id = it, label = it) },
            selected = draft.model,
            searchable = vm.models.size > 12,
            onSelect = {
                vm.setModel(it)
                modelPicker = false
            },
            onDismissRequest = { modelPicker = false },
        )
    }

    if (confirmDelete) {
        ScnuDialog(
            visible = true,
            onDismissRequest = { confirmDelete = false },
            title = "删除这份配置？",
            message = if (draft.id == vm.activeId) {
                "「${draft.name}」正在使用中。删除后会切换到剩下的第一份配置；" +
                    "如果没有别的配置了，AI 助手暂时不能使用。已保存的 API Key 会一起删除。"
            } else {
                "「${draft.name}」以及它保存的 API Key 会一起删除，之后只能重新填写。"
            },
            confirmText = "删除",
            onConfirm = {
                confirmDelete = false
                vm.delete(draft)
                vm.cancelDraft()
            },
            dismissText = "取消",
            destructive = true,
        )
    }
}


/**
 * 「额外请求头」输入框的解析：每行一条 `key: value`（也接受 `=`）。
 * 空行与坏行直接忽略 —— 用户很可能从文档里连说明一起粘进来。
 */
internal fun parseHeaders(text: String): Map<String, String> {
    val out = LinkedHashMap<String, String>()
    text.lineSequence().forEach { raw ->
        val line = raw.trim()
        if (line.isEmpty() || line.startsWith("#")) return@forEach
        val i = line.indexOfAny(charArrayOf(':', '='))
        if (i <= 0) return@forEach
        val k = line.substring(0, i).trim()
        val v = line.substring(i + 1).trim()
        if (k.isNotEmpty() && v.isNotEmpty()) out[k] = v
    }
    return out
}

/**
 * 「AI 能做什么」里那串技能名。
 *
 * 从注册表现算（`SkillPacks.all`），跳过 `GENERAL` —— 它是「什么都可能问」的兜底，
 * 不是一项具体能力，写进清单反而让人以为还有一个叫「综合」的功能。
 */
private fun skillLabels(): String =
    cn.edu.sicnu.scnujw.core.ai.skill.SkillPacks
        .all(cn.edu.sicnu.scnujw.core.ai.skill.SkillPacks.Tools(null))
        .filter { it.id != cn.edu.sicnu.scnujw.core.ai.skill.SkillId.GENERAL }
        .joinToString("、") { it.label }
