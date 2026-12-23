package cn.edu.sicnu.scnujw.ui.ai

import android.widget.Toast
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.automirrored.filled.Send
import androidx.compose.material.icons.filled.School
import androidx.compose.material.icons.filled.Search
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.isShiftPressed
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.input.key.type
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.TextRange
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.TextFieldValue
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import cn.edu.sicnu.scnujw.ui.common.AdminGate
import cn.edu.sicnu.scnujw.ui.common.ScnuChip
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.material.icons.filled.Close
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.lazy.items
import cn.edu.sicnu.scnujw.ui.common.ScnuOptionDialog
import cn.edu.sicnu.scnujw.ui.common.ScnuOption
import cn.edu.sicnu.scnujw.core.ai.AiAttachments
import cn.edu.sicnu.scnujw.core.ai.AiAttachment
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.heightIn
import androidx.activity.result.contract.ActivityResultContracts
import androidx.activity.result.PickVisualMediaRequest
import androidx.activity.compose.rememberLauncherForActivityResult
import cn.edu.sicnu.scnujw.ui.theme.LocalScnuMotion
import cn.edu.sicnu.scnujw.ui.theme.ScnuGeometry
import cn.edu.sicnu.scnujw.ui.theme.ScnuSpace
import cn.edu.sicnu.scnujw.ui.theme.ScnuType
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/**
 * AI 助手的输入卡（2.2.17 起）。
 *
 * ## 两种形态（2.2.18）
 *
 * | 形态 | 谁看到 | 内容 |
 * |---|---|---|
 * | 完整版 | `AdminGate.visible()` 为真（管理员内测） | 输入区 + 「学习模式」「智能搜索」两个胶囊 + 「+」+ 发送 |
 * | 简化版 | 其他所有人 | 输入框与发送键**同一水平一栏**，无胶囊、无「+」 |
 *
 * 两者共用同一张卡（24dp 圆角、细描边、聚焦描边、占位文字），简化版只是少几个控件 ——
 * 这就是「保留风格，但只有输入框和发送」。判据放在卡片内部是因为调用链上那几层没有
 * `Context`，而卡片本来就要 `ctx`。
 *
 * **简化版的高度（2.2.18 第 2 阶段）**：内边距 8dp + 一行 `ScnuType.Body` + 紧凑发键，
 * 单行态整卡约 48dp。上一版沿用了完整版的 12dp 内边距与 48dp 触控发键，整卡约 72dp，
 * 真机反馈「不像一行的高距」。多行输入仍会长高（`minLines = 1, maxLines = 6`）。
 *
 * ## 完整版的工具行压到 75%（2.2.18）
 *
 * 原来的行高是 48dp（`ScnuGeometry.TouchTarget`），比上面的输入区（最小 23dp）还高，
 * 视觉上「下面那一坨比输入框还大」。现在整行 36dp、胶囊 27dp、圆钮 30dp，
 * 统一走 `ScnuChip(compact = true)` 与 `RoundIconButton(compact = true)`。
 * 唯一不缩的是字号（`ScnuType.Label`，再小就认不出）。
 *
 * 生成中那朵花（2.2.19）：`petalFillRatio = 1.52f`、`bloomPeriod = 4f`。
 * 尺寸与登录页一致（它要求「两处的花看起来一样大」），但**周期不同** ——
 * 按钮上的小图标 4 秒一轮，登录页的大花 8 秒一轮。2.2.18 曾把周期也统一成 8 秒，
 * 真机上按钮里的花「几乎不动」，用户要求改回更快。
 *
 * ## 两个胶囊是**视觉占位**（2.2.17 起，2.2.18 仍如此）
 *
 * 「学习模式」在官方服务上做不到 —— 服务器按级挑模型并强制覆盖 `model`
 * （`server/src/aiRelay.ts` 的 `buildUpstreamBody`），客户端填什么都无效；
 * 用户也明确了「后面学习模式会单独路由一个 ai-loop，目前还在独立研发中」。
 * 「智能搜索」需要真正的搜索服务与一条「先搜再答」的链路，本机没有任何联网检索能力。
 *
 * 所以它们现在**只切换外观**，点开弹一句说明，不改任何请求 —— Toast 文案必须如实说
 * 「还在做」，不能让用户以为已经生效。接能力时只改 `onClick` 里那一句，不动结构。
 *
 * ## 为什么自己持有 [TextFieldValue] 而不是外部传 `String`
 *
 * 判断「中文输入法还在组合、这一下回车不是发送」的唯一可靠依据是
 * `TextFieldValue.composition`。只拿 `String` 的话，`onPreviewKeyEvent` 里
 * 根本看不到组合态，拼音打「nihao」中间按回车会把半截拼音发出去。
 */
@Composable
internal fun AiInputCard(
    vm: AiViewModel,
) {
    val cs = MaterialTheme.colorScheme
    val ctx = LocalContext.current

    // 这里读 `vm.input` / `vm.sending` 而不是让调用方算好传进来：
    // Compose 的重组范围按「谁读了状态」算，读在这一层，每次按键就只有这张卡片重组，
    // 上面的消息列表不受影响。传参数进来的话，读就发生在 `ChatColumn` 里，整列都要重算。
    val value = vm.input
    val sending = vm.sending
    val exhausted = vm.quotaExhausted
    val onSend = { vm.send() }
    val onCancel = { vm.cancel() }

    var field by remember { mutableStateOf(TextFieldValue(value)) }
    // 外部把内容清空（发送成功、切会话）时要回灌；用户自己打字时不回灌，
    // 否则每次按键都会把光标位置重置到末尾。
    LaunchedEffect(value) {
        if (value != field.text) {
            field = TextFieldValue(value, selection = TextRange(value.length))
        }
    }
    // 打字时把内容同步出去（ViewModel 那侧还是 String）。
    LaunchedEffect(field) {
        if (field.text != value) vm.input = field.text
    }

    var webSearch by rememberSaveable { mutableStateOf(false) }

    val focusRequester = remember { FocusRequester() }
    var focused by remember { mutableStateOf(false) }

    val canSend = !exhausted && !sending && field.text.isNotBlank()

    // ── 两种形态（2.2.18）──
    //
    // 完整版（两个胶囊 + 「+」+ 发送）暂时只给管理员内测；普通用户看到「输入框 + 发送」
    // 同一水平一栏的简化版，但卡片外形、聚焦描边、占位文字全部一致 —— 保留风格，
    // 只减控件。
    //
    // 判据用 `AdminGate.visible()`：与「我的 → 调试」那组入口同一口径（云账号 role=admin
    // / debug 构建且设备在白名单 / 管理员测试构建 `ADMIN_TOOLS`）。
    //
    // 只算一次：`AdminGate.visible` 里可能触发 Keystore 生成密钥（见 AdminGate.kt 的说明），
    // 不该跟着每次按键重组重算。
    val expanded = remember { AdminGate.visible(ctx) }

    // ── 简化版：**两个容器**（2.2.19）──
    //
    // 用户的原话：「输入框和发送键不在一个容器里面，分为两个容器，分别协调」。
    //
    // 2.2.18 把它们塞在同一个圆角卡里，且 `Row(Alignment.Bottom)` 让 36dp 触控盒里的
    // 30dp 圆钮与 23sp 的文字错位约 6.5dp —— 整卡实测 68dp，看起来永远像两层
    // （KDoc 里那句「约 48dp」是估错了，把发键当成一行文字算的）。
    //
    // 现在：左边一个自己的圆角输入框（保留聚焦描边与「点卡片就聚焦」），
    // 右边一个独立的圆钮。整行高度 = max(23 + 16, 36) ≈ 40dp，与列表行同高。
    if (!expanded) {
        Row(
            Modifier.fillMaxWidth().padding(horizontal = ScnuSpace.m, vertical = 6.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            InputBox(
                field = field,
                onValueChange = { if (!exhausted) field = it },
                focusRequester = focusRequester,
                onFocusChanged = { focused = it },
                canSend = canSend,
                onSend = onSend,
                focused = focused,
                exhausted = exhausted,
                modifier = Modifier.weight(1f),
            )
            SendButton(
                sending = sending,
                canSend = canSend,
                exhausted = exhausted,
                onClick = { if (sending) onCancel() else onSend() },
                modifier = Modifier.padding(start = ScnuSpace.xs),
                // 简化版走紧凑几何（触控 36dp / 圆底 30dp）：48dp 的圆钮会把整行撑到 48dp 以上。
                compact = true,
            )
        }
        return
    }

    Column(
        Modifier
            .fillMaxWidth()
            .padding(horizontal = ScnuSpace.m, vertical = ScnuSpace.xs)
            .clip(ScnuGeometry.CardShape)
            .background(cs.surface)
            // 边界靠细边而不是阴影：项目哑光约定，见 ENGINEERING.md 的「卡面与页底融成一片」。
            .border(
                width = if (focused) 1.5.dp else 0.75.dp,
                color = if (focused) cs.primary else cs.outline,
                shape = ScnuGeometry.CardShape,
            )
            // 点卡片空白处也聚焦到输入区 —— 卡片看起来就是一整块输入框，
            // 点边缘没反应会让人觉得「那一片是死的」。
            .clickable(
                interactionSource = remember { MutableInteractionSource() },
                indication = null,
                enabled = !exhausted,
            ) { focusRequester.requestFocus() }
            .padding(horizontal = ScnuSpace.m, vertical = ScnuSpace.xs),
    ) {

        // 已选附件（2.2.19）：一排缩略图 / 文件名，点 × 去掉。
        if (vm.pendingAttachments.isNotEmpty()) {
            AttachmentStrip(
                attachments = vm.pendingAttachments,
                onRemove = vm::removeAttachment,
            )
        }

        Box(Modifier.fillMaxWidth()) {
            if (field.text.isEmpty()) {
                Text(
                    if (exhausted) "今天的额度用完了，明天 0 点恢复" else "输入问题",
                    style = ScnuType.Body,
                    color = cs.onSurfaceVariant,
                )
            }
            InputField(
                field = field,
                onValueChange = { if (!exhausted) field = it },
                focusRequester = focusRequester,
                onFocusChanged = { focused = it },
                canSend = canSend,
                onSend = onSend,
                cursorColor = cs.primary,
                textColor = cs.onSurface,
            )
        }

        // 工具行（2.2.18）：整行高度从 48dp 收到 36dp（75%），组件一起缩。
        // 行顶距同时从 4dp 收到 3dp。`compact` 的取舍见 ScnuChip.compact 的 KDoc。
        Row(
            Modifier.fillMaxWidth().padding(top = 3.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            // 学习模式（2.2.19）：**真开关**，不再是占位。
            //
            // 这一版只有管理员能用完整版输入卡（`expanded`），所以这个胶囊本来也就
            // 只出现在管理员那里 —— 不需要再判一次权限。开关状态跟着**会话**存
            // （`AiSession.study`），同一个学生在「讲极限」里要教学节奏，
            // 在「帮我查课表」里只想快点拿到答案。
            ScnuChip(
                selected = vm.studyMode,
                onClick = { vm.toggleStudy(!vm.studyMode) },
                label = "学习模式",
                tinted = true,
                leading = Icons.Filled.School,
                enabled = !exhausted && !vm.sending,
                compact = true,
            )
            ScnuChip(
                selected = webSearch,
                onClick = {
                    webSearch = !webSearch
                    Toast.makeText(ctx, "本机还没有联网搜索，开了也不会改变回答", Toast.LENGTH_SHORT).show()
                },
                label = "智能搜索",
                tinted = true,
                leading = Icons.Filled.Search,
                enabled = !exhausted,
                compact = true,
                modifier = Modifier.padding(start = 3.dp),
            )

            Box(Modifier.weight(1f))

            // 「+」（2.2.19）：接了真的附件 —— 相册图片与文本文件。
            //
            // PDF / docx / xlsx 明确不做：本机没有任何解析器，与其做个半吊子的解压，
            // 不如直接说「截成图片发」（见 `AiAttachments` 的说明）。
            var attachMenu by remember { mutableStateOf(false) }
            // 选完图 / 文件后的重活必须离开主线程（2.2.20 修）。
            //
            // 2.2.19 在这两个回调里直接调 `importImage` / `importText`：
            // 前者两次 `decodeStream` + `createScaledBitmap` + JPEG 压缩，
            // 后者要把整个文件读进内存 —— 而回调跑在主线程上。
            // 选一张 4000px 原图就是掉帧甚至 ANR。
            //
            // 用 `rememberCoroutineScope` 不是 `LaunchedEffect`：这一次选择是一次性任务，
            // 不该跟着重组重启，也不该在离开页面时被取消掉反而留下半截文件。
            val importScope = rememberCoroutineScope()
            val imagePicker = rememberLauncherForActivityResult(
                ActivityResultContracts.PickVisualMedia(),
            ) { uri ->
                if (uri == null) return@rememberLauncherForActivityResult
                importScope.launch {
                    val att = withContext(Dispatchers.IO) { AiAttachments.importImage(ctx, uri) }
                    if (att == null) {
                        Toast.makeText(ctx, "这张图读不了，换一张试试", Toast.LENGTH_SHORT).show()
                    } else {
                        vm.addAttachment(att)
                    }
                }
            }
            val filePicker = rememberLauncherForActivityResult(
                ActivityResultContracts.OpenDocument(),
            ) { uri ->
                if (uri == null) return@rememberLauncherForActivityResult
                importScope.launch {
                    val name = uri.lastPathSegment?.substringAfterLast('/').orEmpty()
                    val att = withContext(Dispatchers.IO) { AiAttachments.importText(ctx, uri, name) }
                    if (att == null) {
                        Toast.makeText(ctx, "这个文件读不了（只支持纯文本类文件）", Toast.LENGTH_SHORT).show()
                    } else {
                        vm.addAttachment(att)
                    }
                }
            }
            RoundIconButton(
                icon = Icons.Filled.Add,
                description = "添加附件",
                enabled = !exhausted && vm.pendingAttachments.size < AiViewModel.MAX_ATTACHMENTS,
                compact = true,
                onClick = { attachMenu = true },
            )
            if (attachMenu) {
                ScnuOptionDialog(
                    visible = true,
                    title = "添加附件",
                    options = listOf(
                        ScnuOption("image", "相册图片", "截图、板书、题目照片"),
                        ScnuOption("file", "文本文件", "txt / md / csv / json / 代码"),
                    ),
                    selected = null,
                    searchable = false,
                    onSelect = { id ->
                        attachMenu = false
                        if (id == "image") {
                            imagePicker.launch(
                                PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly),
                            )
                        } else {
                            filePicker.launch(arrayOf("text/*", "application/json", "application/xml"))
                        }
                    },
                    onDismissRequest = { attachMenu = false },
                )
            }
            SendButton(
                sending = sending,
                canSend = canSend,
                exhausted = exhausted,
                onClick = { if (sending) onCancel() else onSend() },
                modifier = Modifier.padding(start = 3.dp),
                compact = true,
            )
        }
    }
}

/**
 * 已选附件的一排预览（2.2.19）。
 *
 * 图片画缩略图（直接解码本机那份压缩后的 jpg，不再走一遍网络），文本只画名字。
 * 每项右下角一个 ×，点掉即从待发列表移除。不做拖拽排序 —— 附件顺序对模型没有意义。
 */
@Composable
private fun AttachmentStrip(
    attachments: List<AiAttachment>,
    onRemove: (String) -> Unit,
) {
    val cs = MaterialTheme.colorScheme
    androidx.compose.foundation.lazy.LazyRow(
        Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.spacedBy(ScnuSpace.xs),
        contentPadding = androidx.compose.foundation.layout.PaddingValues(bottom = ScnuSpace.xs),
    ) {
        items(attachments, key = { it.path }) { att ->
            Box {
                if (att.isImage) {
                    val bmp = remember(att.path) {
                        runCatching {
                            android.graphics.BitmapFactory.decodeFile(att.path)
                        }.getOrNull()
                    }
                    if (bmp != null) {
                        androidx.compose.foundation.Image(
                            bitmap = bmp.asImageBitmap(),
                            contentDescription = att.name,
                            contentScale = ContentScale.Crop,
                            modifier = Modifier
                                .size(56.dp)
                                .clip(androidx.compose.foundation.shape.RoundedCornerShape(8.dp)),
                        )
                    } else {
                        FileChip(label = att.name.ifBlank { "图片" })
                    }
                } else {
                    FileChip(label = att.name.ifBlank { "文本" })
                }
                Box(
                    Modifier
                        .align(Alignment.TopEnd)
                        .size(18.dp)
                        .clip(androidx.compose.foundation.shape.CircleShape)
                        .background(cs.surfaceVariant)
                        .clickable { onRemove(att.path) },
                    contentAlignment = Alignment.Center,
                ) {
                    Icon(
                        Icons.Filled.Close,
                        contentDescription = "移除附件",
                        tint = cs.onSurfaceVariant,
                        modifier = Modifier.size(12.dp),
                    )
                }
            }
        }
    }
}

@Composable
private fun FileChip(label: String) {
    val cs = MaterialTheme.colorScheme
    Box(
        Modifier
            .heightIn(min = 40.dp)
            .clip(androidx.compose.foundation.shape.RoundedCornerShape(8.dp))
            .background(cs.surfaceVariant)
            .padding(horizontal = ScnuSpace.xs, vertical = 6.dp),
        contentAlignment = Alignment.Center,
    ) {
        Text(
            label.take(14),
            style = ScnuType.Caption,
            color = cs.onSurfaceVariant,
            maxLines = 1,
        )
    }
}

/**
 * 简化版的「容器 A」——输入框自己的一块圆角卡（2.2.19）。
 *
 * 与完整版的卡片**不是同一个 Composable**：完整版那张卡里还装着工具行，
 * 而简化版只有一个输入区和一个独立的圆钮。共用只会让两边都变形。
 * 共用的部分是里面的 [InputField]（输入行为必须完全一致）。
 *
 * 它保留了完整版那张卡的三个手感：
 *  - 聚焦时描边 1.5dp 主色、失焦 0.75dp `outline`；
 *  - 点任意空白处都聚焦（卡片看起来就是一整块输入框）；
 *  - 占位文字与真实文字同层（`Box` 叠放），输入框是透明的。
 */
@Composable
private fun InputBox(
    field: TextFieldValue,
    onValueChange: (TextFieldValue) -> Unit,
    focusRequester: FocusRequester,
    onFocusChanged: (Boolean) -> Unit,
    canSend: Boolean,
    onSend: () -> Unit,
    focused: Boolean,
    exhausted: Boolean,
    modifier: Modifier = Modifier,
) {
    val cs = MaterialTheme.colorScheme
    Box(
        modifier
            .clip(ScnuGeometry.CardShape)
            .background(cs.surface)
            .border(
                width = if (focused) 1.5.dp else 0.75.dp,
                color = if (focused) cs.primary else cs.outline,
                shape = ScnuGeometry.CardShape,
            )
            .clickable(
                interactionSource = remember { MutableInteractionSource() },
                indication = null,
                enabled = !exhausted,
            ) { focusRequester.requestFocus() }
            .padding(horizontal = ScnuSpace.m, vertical = ScnuSpace.xs),
    ) {
        if (field.text.isEmpty()) {
            Text(
                if (exhausted) "今天的额度用完了，明天 0 点恢复" else "输入问题",
                style = ScnuType.Body,
                color = cs.onSurfaceVariant,
            )
        }
        InputField(
            field = field,
            onValueChange = onValueChange,
            focusRequester = focusRequester,
            onFocusChanged = onFocusChanged,
            canSend = canSend,
            onSend = onSend,
            cursorColor = cs.primary,
            textColor = cs.onSurface,
        )
    }
}

/**
 * 多行输入区（2.2.18 从卡片主体里抽出来，两种形态共用）。
 *
 * 抽出来的唯一理由：完整版与简化版的**输入行为必须完全一致** —— 软键盘回车换行、
 * 物理键盘 Enter 发送 / Shift+Enter 换行、中文组合态不误发。复制两份迟早会漂。
 * 尺寸（`minLines` / `maxLines`）由这里统一给，外层只决定它占多宽。
 */
@Composable
private fun InputField(
    field: TextFieldValue,
    onValueChange: (TextFieldValue) -> Unit,
    focusRequester: FocusRequester,
    onFocusChanged: (Boolean) -> Unit,
    canSend: Boolean,
    onSend: () -> Unit,
    cursorColor: Color,
    textColor: Color,
) {
    BasicTextField(
        value = field,
        onValueChange = onValueChange,
        // 软键盘的回车保持「换行」（移动端聊天产品的通行做法，豆包 / DeepSeek 都是）：
        // 发送是右边那个圆按钮的事，不该让回车抢走换行。
        keyboardOptions = KeyboardOptions(imeAction = ImeAction.Default),
        // 物理键盘：Enter 发送、Shift+Enter 换行。
        // 中文输入法组合态期间**不拦** —— 那一下回车是在选词。
        modifier = Modifier
            .fillMaxWidth()
            .focusRequester(focusRequester)
            .onFocusChanged { onFocusChanged(it.isFocused) }
            .semantics { contentDescription = "输入问题" }
            .onPreviewKeyEvent { e ->
                if (e.type != KeyEventType.KeyDown) return@onPreviewKeyEvent false
                if (e.key != Key.Enter) return@onPreviewKeyEvent false
                if (e.isShiftPressed) return@onPreviewKeyEvent false
                if (field.composition != null) return@onPreviewKeyEvent false
                if (!canSend) return@onPreviewKeyEvent true
                onSend()
                true
            },
        minLines = 1,
        // 6 行封顶：再高就把消息区挤没了。超出由 BasicTextField 内部滚动，
        // 不手算高度 —— 手算会在字体缩放与换行位置变化时抖。
        maxLines = 6,
        textStyle = ScnuType.Body.copy(color = textColor),
        cursorBrush = SolidColor(cursorColor),
    )
}

/**
 * 圆形图标按钮：40dp 视觉、48dp 触控（[ScnuGeometry.TouchTarget]）。
 *
 * 项目里一直只有 `IconButton(size = 40.dp)` 与手绘 48dp Box 两种散写法，
 * 输入卡需要三个同风格的圆按钮，所以这里收敛成一个。
 */
@Composable
private fun RoundIconButton(
    icon: ImageVector,
    description: String,
    onClick: () -> Unit,
    enabled: Boolean = true,
    modifier: Modifier = Modifier,
    /** 紧凑形态：触控 36dp、圆底 30dp、图标 15dp（AI 输入栏 75% 口径，见 `ScnuChip.compact`）。 */
    compact: Boolean = false,
) {
    val cs = MaterialTheme.colorScheme
    Box(
        modifier
            .size(if (compact) 36.dp else ScnuGeometry.TouchTarget)
            .semantics { contentDescription = description }
            .clickable(
                interactionSource = remember { MutableInteractionSource() },
                indication = null,
                enabled = enabled,
                onClickLabel = description,
                onClick = onClick,
            ),
        contentAlignment = Alignment.Center,
    ) {
        Box(
            Modifier
                .size(if (compact) 30.dp else 40.dp)
                .clip(ScnuGeometry.CapsuleShape)
                .background(cs.surfaceVariant),
            contentAlignment = Alignment.Center,
        ) {
            Icon(
                icon,
                contentDescription = null,
                tint = if (enabled) cs.onSurfaceVariant else cs.onSurfaceVariant.copy(alpha = 0.4f),
                modifier = Modifier.size(if (compact) 15.dp else 20.dp),
            )
        }
    }
}

/**
 * 发送 / 停止按钮。
 *
 * 生成中仍然是那朵循环绽放的山茶花（2.2.15 的口径，点它 = 停止），
 * 只是从一个裸 `IconButton` 换成实心圆底，与旁边的「+」同一几何。
 */
@Composable
private fun SendButton(
    sending: Boolean,
    canSend: Boolean,
    exhausted: Boolean,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    /** 紧凑形态：与 [RoundIconButton] 同一口径。非管理员那种单行形态不传（保持 48/40）。 */
    compact: Boolean = false,
) {
    val cs = MaterialTheme.colorScheme
    // 关掉动效时，那朵花停在完全绽开那一帧，不循环。
    val motion = LocalScnuMotion.current
    val active = sending || (canSend && !exhausted)
    val description = if (sending) "停止生成" else "发送"
    Box(
        modifier
            .size(if (compact) 36.dp else ScnuGeometry.TouchTarget)
            .semantics { contentDescription = description }
            .clickable(
                interactionSource = remember { MutableInteractionSource() },
                indication = null,
                enabled = active,
                onClickLabel = description,
                onClick = onClick,
            ),
        contentAlignment = Alignment.Center,
    ) {
        val disc = if (compact) 30.dp else 40.dp
        Box(
            Modifier
                .size(disc)
                .clip(ScnuGeometry.CapsuleShape)
                .background(if (active) cs.primary else cs.surfaceVariant),
            contentAlignment = Alignment.Center,
        ) {
            if (sending) {
                // AndroidView 对无障碍是空的，语义挂在外层 Box 上（见上面 description）。
                //
                // 2.2.18：花要「放大一点」，但不能把按钮撑大（行高还要缩到 75%）。
                // `CamelliaWilt` 的可视花径只有盒子的约 57%，所以这里给满圆底尺寸
                // 再把 `petalFillRatio` 提到 1.6 —— 花径约 27dp，比 2.2.17 的约 16dp 大 70%，
                // 而按钮仍是缩小的 30dp。
                // 速率由 `CamelliaWilt` 内部统一给（8 秒一周期，与登录页同一套）。
                AndroidView(
                    factory = { c ->
                        CamelliaWilt(c).apply {
                            setBackgroundColor(android.graphics.Color.TRANSPARENT)
                            loopBloom = true
                            // 2.2.19：**4 秒一周期**（用户口径：按钮上的动画快一点）。
                            // 登录页不传、仍是 8 秒 —— 大花的周期与小图标的周期本来就该不同，
                            // 见 CamelliaWilt.bloomPeriod 的 KDoc。
                            bloomPeriod = 4f
                            // 尺寸与登录页保持一致（1.52f）：2.2.18 的 1.6f 再缩 5%。
                            petalFillRatio = 1.52f
                            stillOpen = !motion
                        }
                    },
                    modifier = Modifier.size(disc),
                )
            } else {
                // 纸飞机（2.2.18 换回）：`AutoMirrored` 让它在 RTL 下自动翻面。
                // 原来这里是 `ArrowUpward`，用户觉得不如纸飞机。
                Icon(
                    Icons.AutoMirrored.Filled.Send,
                    contentDescription = null,
                    tint = if (active) cs.onPrimary else cs.onSurfaceVariant.copy(alpha = 0.5f),
                    modifier = Modifier.size(if (compact) 15.dp else 20.dp),
                )
            }
        }
    }
}
