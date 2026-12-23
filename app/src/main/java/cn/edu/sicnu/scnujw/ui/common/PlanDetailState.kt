package cn.edu.sicnu.scnujw.ui.common

import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.platform.LocalContext
import cn.edu.sicnu.scnujw.core.jw.JwClient
import cn.edu.sicnu.scnujw.core.jw.PlanDetail
import cn.edu.sicnu.scnujw.core.jw.PlanDetailParser
import cn.edu.sicnu.scnujw.core.jw.ScoreCache
import org.jsoup.Jsoup

/** 执行计划详情的三态。 */
data class PlanDetailUiState(
    val loading: Boolean = true,
    val error: String? = null,
    val detail: PlanDetail? = null,
)

/**
 * 读取一门课的「执行计划详情」（缓存优先，联网兜底）。
 *
 * 课程详情页与 [CourseDetailSheet] 共用这一条链路，避免两处各写一遍后口径漂移：
 *  1. 先读本机缓存并立即上屏；
 *  2. 用 选课结果 里的执行计划 id 联网；
 *  3. 联网失败时保留缓存内容，只在没有缓存时给错误与重试。
 *
 * @return 状态与一个 `retry` 回调（每次调用都会重新联网）。
 */
@Composable
fun rememberPlanDetail(
    courseName: String,
    term: String?,
    courseCode: String,
): Pair<PlanDetailUiState, () -> Unit> {
    val ctx = LocalContext.current
    var attempt by remember { mutableIntStateOf(0) }
    var state by remember { mutableStateOf(PlanDetailUiState()) }

    LaunchedEffect(courseName, term, courseCode, attempt) {
        state = state.copy(loading = true, error = null)
        val courseKey = courseCode.ifBlank { courseName }
        // 1) 缓存先上屏
        val cached = runCatching { ScoreCache.readPlanDetail(ctx, term, courseKey) }.getOrNull()
        if (cached != null) {
            val p = runCatching { PlanDetailParser.parse(Jsoup.parse(cached.html)) }.getOrNull()
            if (p != null && (p.info.isNotEmpty() || p.textbooks.isNotEmpty())) {
                state = PlanDetailUiState(loading = false, detail = p)
            }
        }
        // 2) 联网刷新；失败不覆盖已有缓存
        try {
            val zx = ScoreCache.findZxjhdm(ctx, term, courseCode, courseName)
                ?: throw IllegalStateException("未找到这门课的执行计划，该课可能不在本学期选课结果中")
            val doc = JwClient.fetchPlanDetail(zx)
            val p = PlanDetailParser.parse(doc)
            if (p.info.isEmpty() && p.textbooks.isEmpty()) {
                throw IllegalStateException("执行计划页暂无可展示内容")
            }
            ScoreCache.writePlanDetail(ctx, term, courseKey, doc.html())
            state = PlanDetailUiState(loading = false, detail = p)
        } catch (e: Exception) {
            android.util.Log.w(
                "PlanDetail",
                "执行计划加载失败: ${e.javaClass.simpleName}: ${e.message}",
            )
            state = state.copy(
                loading = false,
                error = if (state.detail == null) {
                    if (e is IllegalStateException && !e.message.isNullOrBlank()) {
                        e.message
                    } else {
                        "执行计划页暂时读不到，可能是网络或登录状态的问题。"
                    }
                } else {
                    null
                },
            )
        }
    }
    return state to { attempt++ }
}
