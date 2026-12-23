package cn.edu.sicnu.scnujw.ui.ai

import android.app.Application
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import cn.edu.sicnu.scnujw.core.ai.AiConfigStore
import cn.edu.sicnu.scnujw.core.ai.AiMemory
import cn.edu.sicnu.scnujw.core.ai.AiMemoryStore
import cn.edu.sicnu.scnujw.core.ai.AiOwner
import cn.edu.sicnu.scnujw.core.ai.AiUsageStore
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.time.LocalDate

/**
 * 「记忆与用量统计」子页（2.2.14）。
 *
 * ## 一条纪律：数字只有一处算
 *
 * 用量走 [AiUsageStore] —— 与「AI 服务」页是同一份代码、
 * 同一份存储。两个页面各写一份，迟早一边改了一边没改，用户看到两个不一样的
 * 数字，第一反应是我们在骗他。
 *
 * ## 2.2.18：官方服务的用量整块删掉
 *
 * 这一页现在只剩「用户自己配置的接口用了多少」与记忆。官方服务的额度条、今日 token、
 * 近 7/30 天、柱图里的官方色段全部移除 —— 那笔账由服务器算，摆在学生页面上
 * 既解释不清也不该由这个页面负责。额度现在只在「AI 服务」页以一条比例条出现。
 *
 * [AiUsageStore.OFFICIAL] 桶仍然继续记账（`AiViewModel.recordUsage` 在写），
 * 只是不再有界面读它。
 */
class AiInsightViewModel(app: Application) : AndroidViewModel(app) {

    private val ctx = app.applicationContext

    var memories by mutableStateOf<List<AiMemory>>(emptyList())
        private set

    /** 自配接口的用量（token）。 */
    var selfToday by mutableStateOf(AiUsageStore.Day.ZERO)
        private set
    var selfWeek by mutableStateOf(AiUsageStore.Day.ZERO)
        private set
    var selfMonth by mutableStateOf(AiUsageStore.Day.ZERO)
        private set

    /** 近 14 天每日 token（只剩自配一份，柱图单色；2.2.18 删掉了官方那条）。 */
    var selfTrend by mutableStateOf<List<Pair<String, Long>>>(emptyList())
        private set

    /** 有没有自己在用的自配接口（没有任何一份时，用量那一块整块隐藏）。 */
    var hasSelfConfig by mutableStateOf(false)
        private set

    val owner: String get() = AiOwner.of(ctx)

    fun load() {
        viewModelScope.launch {
            withContext(Dispatchers.IO) { reloadLocal() }
        }
    }

    fun forget(id: String) {
        val current = owner
        viewModelScope.launch {
            val next = withContext(Dispatchers.IO) { AiMemoryStore.remove(ctx, current, id) }
            memories = next
        }
    }

    fun clearMemories() {
        val current = owner
        viewModelScope.launch {
            withContext(Dispatchers.IO) { AiMemoryStore.clear(ctx, current) }
            memories = emptyList()
        }
    }

    private fun reloadLocal() {
        val current = owner
        memories = runCatching { AiMemoryStore.load(ctx, current) }.getOrDefault(emptyList())

        val today = LocalDate.now()
        selfToday = AiUsageStore.day(ctx, AiUsageStore.Source.SELF, today)
        selfWeek = AiUsageStore.total(ctx, AiUsageStore.Source.SELF, 7, today)
        selfMonth = AiUsageStore.total(ctx, AiUsageStore.Source.SELF, 30, today)

        selfTrend = AiUsageStore.series(ctx, AiUsageStore.Source.SELF, 14, today)
            .map { (day, d) -> day to d.total }

        hasSelfConfig = runCatching {
            AiConfigStore.load(ctx).configs.any { !it.official && it.usable }
        }.getOrDefault(false)
    }
}
