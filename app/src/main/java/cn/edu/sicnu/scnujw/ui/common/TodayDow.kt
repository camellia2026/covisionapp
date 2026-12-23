package cn.edu.sicnu.scnujw.ui.common

import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import kotlinx.coroutines.delay
import java.time.Duration
import java.time.LocalDate
import java.time.LocalDateTime

/**
 * 今日星期（1=周一），跨零点自动刷新。
 *
 * 课表页、日视图、自动定位都用它；不要在 Composable 里直接 `LocalDate.now()` 读一次，
 * 否则 App 挂一整晚会一直高亮昨天。
 */
@Composable
fun rememberTodayDow(): Int {
    var dow by remember { mutableIntStateOf(LocalDate.now().dayOfWeek.value) }
    LaunchedEffect(Unit) {
        while (true) {
            val now = LocalDateTime.now()
            val nextMidnight = now.toLocalDate().plusDays(1).atStartOfDay()
            val waitMs = Duration.between(now, nextMidnight).toMillis().coerceAtLeast(1_000L)
            delay(waitMs)
            dow = LocalDate.now().dayOfWeek.value
        }
    }
    return dow
}
