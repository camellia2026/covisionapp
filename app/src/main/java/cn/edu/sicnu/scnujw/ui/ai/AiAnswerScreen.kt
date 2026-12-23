package cn.edu.sicnu.scnujw.ui.ai

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Lightbulb
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.navigation.NavController
import cn.edu.sicnu.scnujw.core.ai.StudyAnswer
import cn.edu.sicnu.scnujw.core.ai.StudyQuestion
import cn.edu.sicnu.scnujw.ui.common.ScnuButtonVariant
import cn.edu.sicnu.scnujw.ui.common.ScnuNotice
import cn.edu.sicnu.scnujw.ui.common.ScnuNoticeTone
import cn.edu.sicnu.scnujw.ui.common.ScnuPage
import cn.edu.sicnu.scnujw.ui.common.ScnuPrimaryButton
import cn.edu.sicnu.scnujw.ui.common.ScnuRow
import cn.edu.sicnu.scnujw.ui.common.scnuTopInset
import cn.edu.sicnu.scnujw.ui.theme.ScnuGeometry
import cn.edu.sicnu.scnujw.ui.theme.ScnuSpace
import cn.edu.sicnu.scnujw.ui.theme.ScnuType

/**
 * 学习模式的作答页（2.2.21）。
 *
 * ## 为什么从聊天页搬出来
 *
 * 2.2.19/2.2.20 的题目是聊天页里的一张固定卡片（`LazyColumn` 之外的兄弟节点）。它自身没有
 * 高度上限、没有滚动，而消息区是那一页**唯一**的 `Modifier.weight(1f)` —— 卡片每高 1dp，
 * 可见的历史就少 1dp。题干一长、参考答案一展开，上文 AI 刚讲完的概念整段被挤出屏幕，
 * 而那一刻学生最需要的恰恰是回看那段。
 *
 * 现在：聊天页只留一行入口（[PendingQuestionBar]），点进来是这一页。
 * 整页可滚动，题干、选项、思考框、参考答案都舒展；提交按钮固定在页底。
 *
 * ## 为什么用 callId 而不是直接读 ViewModel 的当前题
 *
 * 这一页是一条独立路由，返回栈恢复、通知点击都可能把用户带回一个已经过期的页面。
 * 用 [AiViewModel.questionState] 按 callId 查：查不到就明确说「这道题已经结束了」，
 * 而不是把下一道题画上来 —— 后者会让人对着不认识的题目作答。
 */
@Composable
fun AiAnswerScreen(nav: NavController, vm: AiViewModel, callId: String) {
    val cs = MaterialTheme.colorScheme
    val state = vm.questionState(callId)
    val scroll = rememberScrollState()

    // 选中的项与自由作答的文本都按 callId 记忆：切题/返回再进来时清空
    var picked by remember(callId) { mutableStateOf(-1) }
    var text by remember(callId) { mutableStateOf("") }
    var thinking by remember(callId) { mutableStateOf("") }
    var showThinking by remember(callId) { mutableStateOf(false) }

    ScnuPage(
        title = "作答",
        subtitle = state?.first?.step?.ifBlank { null },
        wideMaxWidth = 720.dp,
        largeTitle = false,
        onBack = { nav.navigateUp() },
        bottomAction = if (state != null && state.second == null) {
            {
                val q = state.first
                val ready = if (q.freeform) text.isNotBlank() else picked >= 0
                Box(Modifier.fillMaxWidth().imePadding()) {
                    ScnuPrimaryButton(
                        text = "提交回答",
                        enabled = ready,
                        modifier = Modifier.fillMaxWidth(),
                        onClick = {
                            vm.answerStudy(
                                StudyAnswer(
                                    text = if (q.freeform) text.trim() else q.options[picked],
                                    optionIndex = if (q.freeform) -1 else picked,
                                    thinking = thinking.trim(),
                                ),
                            )
                        },
                    )
                }
            }
        } else {
            null
        },
    ) { padding ->
        Column(
            Modifier
                .fillMaxSize()
                .padding(padding)
                .verticalScroll(scroll)
                .padding(horizontal = ScnuGeometry.PageMargin),
            verticalArrangement = Arrangement.spacedBy(ScnuSpace.s),
        ) {
            Spacer(Modifier.size(scnuTopInset()))

            if (state == null) {
                ScnuNotice(
                    text = "这道题已经结束了。可能是换了对话，或者新一轮已经开始了。",
                    tone = ScnuNoticeTone.Info,
                )
                ScnuPrimaryButton(
                    text = "回到对话",
                    variant = ScnuButtonVariant.Secondary,
                    onClick = { nav.navigateUp() },
                    modifier = Modifier.fillMaxWidth(),
                )
                Spacer(Modifier.size(ScnuSpace.xl))
                return@Column
            }

            val (question, answered) = state

            Row(verticalAlignment = Alignment.CenterVertically) {
                Icon(
                    Icons.Filled.Lightbulb,
                    contentDescription = null,
                    tint = cs.primary,
                    modifier = Modifier.size(18.dp),
                )
                Spacer(Modifier.width(ScnuSpace.xs))
                Text(
                    question.step.ifBlank { "检查一下这一步" },
                    style = ScnuType.RowTitle,
                    color = cs.primary,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis,
                )
            }

            MarkdownText(text = question.prompt, color = cs.onSurface)

            if (answered != null) {
                AnswerReceipt(question = question, answer = answered, onBack = { nav.navigateUp() })
                Spacer(Modifier.size(ScnuSpace.l))
                return@Column
            }

            if (question.freeform) {
                FreeformField(
                    value = text,
                    onValueChange = { text = it },
                    placeholder = "用自己的话说说你的想法",
                )
            } else {
                Column(verticalArrangement = Arrangement.spacedBy(ScnuSpace.xs)) {
                    question.options.forEachIndexed { i, option ->
                        OptionRow(
                            index = i,
                            label = option,
                            selected = picked == i,
                            onClick = { picked = i },
                        )
                    }
                }
            }

            // 思考框：学习模式的主要数据来源（「他是怎么想的」比「他选了什么」有用得多）。
            // 整页空间足够，所以默认就展开 —— 聊天页那张卡里默认收起是为了省高度。
            if (showThinking) {
                FreeformField(
                    value = thinking,
                    onValueChange = { thinking = it },
                    placeholder = "（可选）你怎么想的、哪里拿不准 —— 这比答案更有用",
                    minHeight = 96.dp,
                )
            } else {
                Text(
                    "把想法也写下来",
                    style = ScnuType.Caption,
                    color = cs.primary,
                    modifier = Modifier
                        .clip(ScnuGeometry.CapsuleShape)
                        .clickable { showThinking = true }
                        .padding(vertical = ScnuSpace.xxs),
                )
            }
            Spacer(Modifier.size(ScnuSpace.xl))
        }
    }
}

/**
 * 聊天页里的一行入口（2.2.21）。
 *
 * 只有 ~48dp：题目本体在独立页面里，这里只回答两个问题 ——「有没有题在等我」与「点哪进去」。
 * 用一行而不是整张卡，是为了把 `weight(1f)` 全部还给消息区。
 */
@Composable
internal fun PendingQuestionBar(
    question: StudyQuestion,
    answered: Boolean,
    onClick: () -> Unit,
) {
    val cs = MaterialTheme.colorScheme
    ScnuRow(
        title = if (answered) "已作答 · 看参考答案" else question.step.ifBlank { "有一道题等你作答" },
        summary = if (answered) "点开对照它能给出的完整答案" else "点进来作答，这里的位置不够看上文",
        icon = Icons.Filled.Lightbulb,
        iconTint = cs.primary,
        onClick = onClick,
    )
}

/** 已作答：参考答案默认展开 —— 交完卷那一刻正是要对照的时候。 */
@Composable
private fun AnswerReceipt(
    question: StudyQuestion,
    answer: StudyAnswer,
    onBack: () -> Unit,
) {
    val cs = MaterialTheme.colorScheme
    Column(verticalArrangement = Arrangement.spacedBy(ScnuSpace.xs)) {
        Text(
            if (answer.optionIndex >= 0) "你选了第 ${answer.optionIndex + 1} 项" else "已回答",
            style = ScnuType.Caption,
            color = cs.onSurfaceVariant,
        )
        if (answer.text.isNotBlank()) {
            Text(answer.text, style = ScnuType.Body, color = cs.onSurfaceVariant)
        }
        if (answer.thinking.isNotBlank()) {
            Text("你的想法：${answer.thinking}", style = ScnuType.Description, color = cs.onSurfaceVariant)
        }
        if (question.committed.isNotBlank()) {
            Text("参考答案", style = ScnuType.GroupTitle, color = cs.primary)
            MarkdownText(text = question.committed, color = cs.onSurface)
        } else {
            Text(
                "这道题没有附参考答案 —— 模型只给了题目。回到对话让它讲一遍也行。",
                style = ScnuType.Description,
                color = cs.onSurfaceVariant,
            )
        }
        Spacer(Modifier.size(ScnuSpace.xs))
        ScnuPrimaryButton(
            text = "回到对话看讲解",
            variant = ScnuButtonVariant.Secondary,
            onClick = onBack,
            modifier = Modifier.fillMaxWidth(),
        )
    }
}

/** 一行选项：左边序号，右边文字。选中时描边 + 淡底。 */
@Composable
private fun OptionRow(
    index: Int,
    label: String,
    selected: Boolean,
    onClick: () -> Unit,
) {
    val cs = MaterialTheme.colorScheme
    Row(
        Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(12.dp))
            .then(
                if (selected) {
                    Modifier
                        .background(cs.primary.copy(alpha = 0.08f))
                        .border(1.dp, cs.primary, RoundedCornerShape(12.dp))
                } else {
                    Modifier.border(0.75.dp, cs.outline, RoundedCornerShape(12.dp))
                },
            )
            .clickable(onClick = onClick)
            .padding(horizontal = ScnuSpace.s, vertical = ScnuSpace.s),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text(
            "${index + 1}",
            style = ScnuType.RowTitle,
            color = if (selected) cs.primary else cs.onSurfaceVariant,
        )
        Spacer(Modifier.width(ScnuSpace.xs))
        // 选项里也可能是公式（`x^2` 这种），所以走 MarkdownText 而不是纯 Text
        Box(Modifier.weight(1f)) {
            MarkdownText(
                text = label,
                color = if (selected) cs.primary else cs.onSurface,
            )
        }
    }
}

/** 自由作答 / 思考框：一个带描边的多行输入区。 */
@Composable
private fun FreeformField(
    value: String,
    onValueChange: (String) -> Unit,
    placeholder: String,
    minHeight: Dp = 72.dp,
) {
    val cs = MaterialTheme.colorScheme
    BasicTextField(
        value = value,
        onValueChange = onValueChange,
        keyboardOptions = KeyboardOptions(imeAction = ImeAction.Default),
        textStyle = ScnuType.Body.copy(color = cs.onSurface),
        cursorBrush = SolidColor(cs.primary),
        modifier = Modifier
            .fillMaxWidth()
            .heightIn(min = minHeight)
            .clip(RoundedCornerShape(12.dp))
            .border(0.75.dp, cs.outline, RoundedCornerShape(12.dp))
            .padding(horizontal = ScnuSpace.s, vertical = ScnuSpace.xs),
        decorationBox = { inner ->
            if (value.isEmpty()) {
                Text(placeholder, style = ScnuType.Body, color = cs.onSurfaceVariant)
            }
            inner()
        },
    )
}
