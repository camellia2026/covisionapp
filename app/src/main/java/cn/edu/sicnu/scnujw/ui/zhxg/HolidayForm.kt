package cn.edu.sicnu.scnujw.ui.zhxg

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import cn.edu.sicnu.scnujw.core.zhxg.HolidayBatch
import cn.edu.sicnu.scnujw.ui.common.CANCEL
import cn.edu.sicnu.scnujw.ui.common.ScnuDialog
import cn.edu.sicnu.scnujw.ui.common.ScnuGroup
import cn.edu.sicnu.scnujw.ui.common.ScnuNotice
import cn.edu.sicnu.scnujw.ui.common.ScnuNoticeTone
import cn.edu.sicnu.scnujw.ui.common.ScnuSegmented
import cn.edu.sicnu.scnujw.ui.common.ScnuTextField
import cn.edu.sicnu.scnujw.ui.theme.ScnuGeometry
import cn.edu.sicnu.scnujw.ui.theme.ScnuSpace
import cn.edu.sicnu.scnujw.ui.theme.ScnuType
import java.time.LocalDate
import java.time.LocalDateTime
import java.time.format.DateTimeFormatter

/**
 * 假期去向登记的本地表单模型。
 *
 * 表单只负责「填、校验、核对」，真正的下发由 [HolidaySubmitter] 承担；
 * 当前 App 端没有可用的写接口，默认实现明确返回「暂未开放」，不伪造提交成功。
 */
data class HolidayDraft(
    val batchId: Long = 0L,
    val type: String = "离校",
    val reason: String = "",
    val startDate: String = "",
    val endDate: String = "",
    val destination: String = "",
    val travelType: String = "",
    val phone: String = "",
)

/** 提交结果：UI 只认这几种，不透出异常原文 */
sealed interface HolidaySubmitResult {
    data object Success : HolidaySubmitResult
    data object NeedLogin : HolidaySubmitResult

    /** 能力未开放：文案已经是人话，直接展示 */
    data class Unsupported(val message: String) : HolidaySubmitResult

    /** 已尝试但失败：文案已经是人话 */
    data class Failed(val message: String) : HolidaySubmitResult
}

/** 写操作出口：表单 → 提交确认 → 这里。实现可替换，页面不直接拼网络请求。 */
interface HolidaySubmitter {
    suspend fun submit(batch: HolidayBatch, studentCode: String, draft: HolidayDraft): HolidaySubmitResult
}

/**
 * 默认提交器。
 *
 * 智慧学工 App 端目前只接入了读取接口（批次 / 我的登记），在线提交尚未接入；
 * 这里如实返回未开放，不向学校系统发送任何写请求。
 */
object UnavailableHolidaySubmitter : HolidaySubmitter {
    const val NOT_OPEN = "在线提交暂未开放，请到智慧学工网页登记。"

    override suspend fun submit(
        batch: HolidayBatch,
        studentCode: String,
        draft: HolidayDraft,
    ): HolidaySubmitResult = HolidaySubmitResult.Unsupported(NOT_OPEN)
}

/* ─────────────────────────── 时间/窗口工具 ─────────────────────────── */

internal val HolidayDateFmt: DateTimeFormatter = DateTimeFormatter.ofPattern("yyyy-MM-dd")

private val HolidayMinuteFmt: DateTimeFormatter = DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm")

internal fun parseHolidayDate(text: String): LocalDate? =
    runCatching { LocalDate.parse(text.trim(), HolidayDateFmt) }.getOrNull()

internal fun parseHolidayMinute(text: String): LocalDateTime? =
    runCatching { LocalDateTime.parse(text.trim(), HolidayMinuteFmt) }.getOrNull()

/** 某类登记的窗口；未配置返回 null */
internal fun registerWindow(b: HolidayBatch, type: String): Pair<LocalDateTime?, LocalDateTime?>? {
    val (s, e) = when (type) {
        "离校" -> b.leaveRegisterStartTime to b.leaveRegisterEndTime
        "留校" -> b.stayRegisterStartTime to b.stayRegisterEndTime
        else -> return null
    }
    if (e.isBlank()) return null
    val end = parseHolidayMinute(e) ?: return null
    return parseHolidayMinute(s) to end
}

/** 该类型此刻是否在登记窗口内 */
internal fun typeRegisterOpen(b: HolidayBatch, type: String, now: LocalDateTime): Boolean {
    val (start, end) = registerWindow(b, type) ?: return false
    return (start == null || !now.isBefore(start)) && now.isBefore(end)
}

/**
 * 批次徽章文案：开放登记 / 未开始 / 已截止。
 * 历史批次接口不带窗口时间，按「已截止」处理，不冒充未开始。
 */
internal fun registerPhaseLabel(b: HolidayBatch, now: LocalDateTime): String {
    val windows = listOfNotNull(registerWindow(b, "离校"), registerWindow(b, "留校"))
    if (windows.any { (s, e) -> (s == null || !now.isBefore(s)) && now.isBefore(e) }) return "开放登记"
    if (windows.isEmpty()) return "已截止"
    return if (windows.all { (_, e) -> !now.isBefore(e) }) "已截止" else "未开始"
}

/** 可用于表单的类型：按批次配置顺序给出「离校 / 留校」 */
internal fun holidayTypes(b: HolidayBatch): List<String> = buildList {
    if (b.leaveNeedApply == 1 || b.leaveRegisterStartTime.isNotBlank()) add("离校")
    if (b.stayNeedApply == 1 || b.stayRegisterStartTime.isNotBlank()) add("留校")
}.ifEmpty { listOf("离校") }

/** 当前批次正在进行的登记窗口（离校 / 留校 / 返校），没有则 null */
internal fun activeWindow(b: HolidayBatch, now: LocalDateTime): Pair<String, LocalDateTime>? {
    val windows = buildList {
        registerWindow(b, "离校")?.let { (s, e) -> add(Triple("离校登记", s, e)) }
        registerWindow(b, "留校")?.let { (s, e) -> add(Triple("留校登记", s, e)) }
        if (b.returnRegisterEndTime.isNotBlank()) {
            val end = parseHolidayMinute(b.returnRegisterEndTime)
            if (end != null) add(Triple("返校登记", parseHolidayMinute(b.returnRegisterStartTime), end))
        }
    }
    val active = windows.firstOrNull { (_, s, e) -> (s == null || !now.isBefore(s)) && now.isBefore(e) }
    if (active != null) return "${active.first}结束" to active.third!!
    val upcoming = windows
        .filter { (_, s, _) -> s != null && now.isBefore(s) }
        .minByOrNull { it.second!! }
    return upcoming?.let { "${it.first}开始" to it.second!! }
}

/** 倒计时文案：只给「还剩多久」，不写技术时间戳 */
internal fun countdownText(target: LocalDateTime, now: LocalDateTime): String {
    val minutes = java.time.Duration.between(now, target).toMinutes()
    if (minutes <= 0) return "已结束"
    return when {
        minutes < 60 -> "$minutes 分钟"
        minutes < 60 * 24 -> {
            val h = minutes / 60
            val m = minutes % 60
            if (m == 0L) "$h 小时" else "$h 小时 $m 分钟"
        }
        else -> {
            val d = minutes / (60 * 24)
            val h = (minutes % (60 * 24)) / 60
            if (h == 0L) "$d 天" else "$d 天 $h 小时"
        }
    }
}

/* ─────────────────────────── 校验 ─────────────────────────── */

/**
 * 表单校验：返回第一条人话错误；通过返回 null。
 * 顺序按用户填写顺序，避免一次抛出多个错误把人淹没。
 */
internal fun validateHolidayDraft(
    b: HolidayBatch,
    draft: HolidayDraft,
    now: LocalDateTime,
): String? {
    val types = holidayTypes(b)
    if (draft.type !in types) return "请选择登记类型。"
    if (draft.reason.isBlank()) return "请填写事由。"

    val start = parseHolidayDate(draft.startDate) ?: return "开始日期格式为 yyyy-MM-dd。"
    val end = parseHolidayDate(draft.endDate) ?: return "结束日期格式为 yyyy-MM-dd。"
    if (end.isBefore(start)) return "结束日期不能早于开始日期。"

    if (draft.type == "离校") {
        parseHolidayDate(b.earliestLeaveDate)?.let {
            if (start.isBefore(it)) return "开始日期不能早于 ${b.earliestLeaveDate}。"
        }
        parseHolidayDate(b.latestLeaveDate)?.let {
            if (end.isAfter(it)) return "结束日期不能晚于 ${b.latestLeaveDate}。"
        }
        if (draft.destination.isBlank()) return "请填写目的地。"
    } else {
        if (draft.destination.isBlank()) return "请填写留校地点。"
        parseHolidayDate(b.startDate)?.let {
            if (start.isBefore(it)) return "开始日期不能早于假期开始 ${b.startDate}。"
        }
        parseHolidayDate(b.endDate)?.let {
            if (end.isAfter(it)) return "结束日期不能晚于假期结束 ${b.endDate}。"
        }
    }

    if (!draft.phone.trim().matches(Regex("\\d{11}"))) return "请填写 11 位手机号。"

    if (!typeRegisterOpen(b, draft.type, now)) {
        val window = registerWindow(b, draft.type)
        val startAt = window?.first
        val endAt = window?.second
        return when {
            endAt != null && !now.isBefore(endAt) -> "${draft.type}登记已截止。"
            startAt != null && now.isBefore(startAt) -> "${draft.type}登记还没开始。"
            else -> "${draft.type}登记不在开放时间内。"
        }
    }
    return null
}

/* ─────────────────────────── 表单卡 ─────────────────────────── */

/**
 * 登记表卡：类型分段 / 事由 / 起止日期 / 目的地 / 出行方式 / 手机号。
 * 提交按钮固定在页面底部（见 `HolidayRegisterScreen`），这里只负责字段与行内提示。
 */
@Composable
internal fun HolidayFormCard(
    batch: HolidayBatch,
    draft: HolidayDraft,
    submitting: Boolean,
    error: String?,
    notice: String?,
    onDraftChange: (HolidayDraft) -> Unit,
) {
    val cs = MaterialTheme.colorScheme
    val types = holidayTypes(batch)
    val isLeave = draft.type == "离校"

    ScnuGroup(title = "去向登记") {
        Column(
            Modifier.padding(ScnuGeometry.CardInset),
            verticalArrangement = Arrangement.spacedBy(ScnuSpace.s),
        ) {
            if (types.size > 1) {
                ScnuSegmented(
                    options = types,
                    selected = draft.type,
                    onSelect = { onDraftChange(draft.copy(type = it)) },
                    label = { it },
                    enabled = !submitting,
                )
            }

            ScnuTextField(
                value = draft.reason,
                onValueChange = { onDraftChange(draft.copy(reason = it.take(60))) },
                label = if (isLeave) "事由" else "留校原因",
                placeholder = if (isLeave) "填写离校事由" else "填写留校原因",
                singleLine = false,
                minLines = 2,
                enabled = !submitting,
            )

            Row(horizontalArrangement = Arrangement.spacedBy(ScnuSpace.xs)) {
                ScnuTextField(
                    value = draft.startDate,
                    onValueChange = {
                        onDraftChange(draft.copy(startDate = it.filter { c -> c.isDigit() || c == '-' }.take(10)))
                    },
                    label = "开始日期",
                    placeholder = "yyyy-MM-dd",
                    enabled = !submitting,
                    modifier = Modifier.weight(1f),
                )
                ScnuTextField(
                    value = draft.endDate,
                    onValueChange = {
                        onDraftChange(draft.copy(endDate = it.filter { c -> c.isDigit() || c == '-' }.take(10)))
                    },
                    label = "结束日期",
                    placeholder = "yyyy-MM-dd",
                    enabled = !submitting,
                    modifier = Modifier.weight(1f),
                )
            }
            // 批次给出可离校区间时，直接把边界写出来，省得用户试错
            val range = if (isLeave) {
                listOfNotNull(
                    batch.earliestLeaveDate.takeIf { it.isNotBlank() }?.let { "最早 $it" },
                    batch.latestLeaveDate.takeIf { it.isNotBlank() }?.let { "最晚 $it" },
                ).joinToString(" / ")
            } else {
                ""
            }
            if (range.isNotBlank()) {
                Text(
                    range,
                    style = ScnuType.Caption,
                    color = cs.onSurfaceVariant,
                )
            }

            ScnuTextField(
                value = draft.destination,
                onValueChange = { onDraftChange(draft.copy(destination = it.take(40))) },
                label = if (isLeave) "目的地" else "留校地点",
                singleLine = true,
                enabled = !submitting,
            )

            if (isLeave) {
                ScnuTextField(
                    value = draft.travelType,
                    onValueChange = { onDraftChange(draft.copy(travelType = it.take(20))) },
                    label = "出行方式",
                    singleLine = true,
                    enabled = !submitting,
                )
            }

            ScnuTextField(
                value = draft.phone,
                onValueChange = { onDraftChange(draft.copy(phone = it.filter { c -> c.isDigit() }.take(11))) },
                label = "联系电话",
                placeholder = "11 位手机号",
                enabled = !submitting,
                keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Phone),
            )

            ScnuNotice(error, tone = ScnuNoticeTone.Error)
            ScnuNotice(notice, tone = ScnuNoticeTone.Info)
        }
    }
}

/** 提交前确认：把「会提交什么」原样摊开，确认按钮才真正下发 */
@Composable
internal fun HolidayConfirmDialog(
    draft: HolidayDraft,
    submitting: Boolean,
    onDismiss: () -> Unit,
    onConfirm: () -> Unit,
) {
    ScnuDialog(
        visible = true,
        onDismissRequest = { if (!submitting) onDismiss() },
        title = "确认提交",
        message = null,
        confirmText = if (submitting) "提交中" else "确认提交",
        onConfirm = onConfirm,
        dismissText = CANCEL,
        onDismiss = onDismiss,
        confirmEnabled = !submitting,
        // 提交中禁用取消，避免提交中仍能点取消退出。
        dismissEnabled = !submitting,
    ) {
        Column(
            Modifier.fillMaxWidth(),
            verticalArrangement = Arrangement.spacedBy(ScnuSpace.xxs),
        ) {
            DialogLine("类型", draft.type)
            DialogLine(if (draft.type == "离校") "事由" else "留校原因", draft.reason)
            DialogLine("起止", "${draft.startDate} ~ ${draft.endDate}")
            DialogLine(if (draft.type == "离校") "目的地" else "留校地点", draft.destination)
            if (draft.type == "离校" && draft.travelType.isNotBlank()) {
                DialogLine("出行方式", draft.travelType)
            }
            DialogLine("联系电话", draft.phone)
            Spacer(Modifier.height(ScnuSpace.xxs))
            Text(
                "在线提交尚未开放，确认后会返回提示。",
                style = ScnuType.Caption,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
    }
}

@Composable
private fun DialogLine(label: String, value: String) {
    val cs = MaterialTheme.colorScheme
    Row(verticalAlignment = Alignment.Top) {
        Text(
            label,
            style = ScnuType.Caption,
            color = cs.onSurfaceVariant,
            modifier = Modifier.width(72.dp),
        )
        Text(
            value.ifBlank { "—" },
            style = ScnuType.Body,
            color = cs.onSurface,
            modifier = Modifier.weight(1f),
        )
    }
}
