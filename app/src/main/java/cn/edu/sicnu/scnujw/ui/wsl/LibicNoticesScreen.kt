package cn.edu.sicnu.scnujw.ui.wsl

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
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
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.style.TextOverflow
import androidx.navigation.NavController
import androidx.compose.ui.unit.dp
import cn.edu.sicnu.scnujw.core.wsl.libic.LibicClient
import cn.edu.sicnu.scnujw.ui.common.LocalScnuNavBarInset
import cn.edu.sicnu.scnujw.ui.common.ScnuDivider
import cn.edu.sicnu.scnujw.ui.common.ScnuGroup
import cn.edu.sicnu.scnujw.ui.common.ScnuPage
import cn.edu.sicnu.scnujw.ui.common.ScnuRow
import cn.edu.sicnu.scnujw.ui.common.ScnuStateView
import cn.edu.sicnu.scnujw.ui.common.scnuTopInset
import cn.edu.sicnu.scnujw.ui.theme.ScnuSpace
import java.time.Instant
import java.time.ZoneId

/**
 * 图书馆通知列表（route `libic/notices`）。
 *
 * 2.1.0 首页不再有「服务动态」块，通知统一收到「我的 → 学校服务 → 图书馆通知」。
 * 数据与详情复用既有链路：列表 `LibicClient.news()`，详情 `libic/notice/{uuid}`。
 * 与图书馆主页面不同，这里**不自动登录**：没会话就明确提示去登录，不静默跳转。
 */
@Composable
fun LibicNoticesScreen(nav: NavController) {
    var notices by remember { mutableStateOf<List<LibicNotice>>(emptyList()) }
    var loading by remember { mutableStateOf(true) }
    var error by remember { mutableStateOf<String?>(null) }
    var reload by remember { mutableStateOf(0) }

    LaunchedEffect(reload) {
        loading = true
        error = null
        runCatching { LibicClient.news() }
            .onSuccess { list ->
                notices = list.map { LibicNotice(it.uuid, it.title, it.content, it.gmtCreate) }
            }
            .onFailure { error = it.message ?: "图书馆通知读取失败" }
        loading = false
    }

    ScnuPage(title = "图书馆通知", largeTitle = false, wideMaxWidth = 1000.dp) { padding ->
        when {
            loading -> Box(Modifier.fillMaxSize().padding(padding), contentAlignment = Alignment.Center) {
                ScnuStateView(title = "正在读取通知", loading = true)
            }

            notices.isEmpty() -> Box(Modifier.fillMaxSize().padding(padding), contentAlignment = Alignment.Center) {
                ScnuStateView(
                    title = if (error != null) "通知读不到" else "暂无通知",
                    body = error,
                    isError = error != null,
                    actionLabel = "重试",
                    onAction = { reload++ },
                )
            }

            else -> Column(
                Modifier.fillMaxSize().padding(padding).padding(top = scnuTopInset()),
            ) {
                LazyColumn(
                    contentPadding = PaddingValues(
                        start = ScnuSpace.m,
                        end = ScnuSpace.m,
                        top = ScnuSpace.s,
                        bottom = ScnuSpace.xl + LocalScnuNavBarInset.current,
                    ),
                    verticalArrangement = Arrangement.spacedBy(ScnuSpace.xs),
                ) {
                    items(notices, key = { it.uuid }) { n ->
                        ScnuGroup {
                            ScnuRow(
                                title = n.title,
                                summary = listOf(n.timeLabel(), n.contentPreview()).filter { it.isNotBlank() }
                                    .joinToString(" · "),
                                onClick = { nav.navigate("libic/notice/" + android.net.Uri.encode(n.uuid)) },
                            )
                            if (notices.lastOrNull() != n) ScnuDivider()
                        }
                    }
                }
            }
        }
    }
}

/** 列表只需要这四个字段，避免把整个 `Notice` 结构带进 UI 层。 */
private data class LibicNotice(
    val uuid: String,
    val title: String,
    val content: String,
    val gmtCreate: Long,
) {
    fun timeLabel(): String = runCatching {
        Instant.ofEpochMilli(if (gmtCreate < 10_000_000_000L) gmtCreate * 1000 else gmtCreate)
            .atZone(ZoneId.systemDefault())
            .format(java.time.format.DateTimeFormatter.ofPattern("MM-dd"))
    }.getOrDefault("")

    fun contentPreview(): String =
        content.replace(Regex("<[^>]+>"), " ").replace(Regex("\\s+"), " ").trim().take(40)
}
