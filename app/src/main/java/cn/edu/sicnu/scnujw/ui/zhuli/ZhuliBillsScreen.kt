package cn.edu.sicnu.scnujw.ui.zhuli

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import androidx.navigation.NavController
import cn.edu.sicnu.scnujw.core.zhuli.ZhuliApi
import cn.edu.sicnu.scnujw.core.zhuli.ZhuliBillItem
import cn.edu.sicnu.scnujw.core.zhuli.ZhuliSessionStore
import cn.edu.sicnu.scnujw.core.zhuli.zhuliBillRange
import cn.edu.sicnu.scnujw.ui.common.ScnuNotice
import cn.edu.sicnu.scnujw.ui.common.ScnuNoticeTone
import cn.edu.sicnu.scnujw.ui.common.ScnuScreenHeader
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.launch
import java.util.Locale

/**
 * 全量消费账单：从账户创建时间拉到当前，不分页。
 *
 * 首页/饮水页的账单卡只放最近 3 条，点卡片进这里看全部。
 */
@Composable
internal fun ZhuliBillsScreen(nav: NavController) {
    val ctx = LocalContext.current
    val scope = rememberCoroutineScope()
    val session = remember { ZhuliSessionStore.load(ctx) }
    var bills by remember { mutableStateOf<List<ZhuliBillItem>>(emptyList()) }
    var loading by remember { mutableStateOf(false) }
    var error by remember { mutableStateOf<String?>(null) }

    fun load() {
        val current = session ?: return
        scope.launch {
            loading = true
            error = null
            try {
                val (start, end) = zhuliBillRange(current.createdAt)
                bills = ZhuliApi.bills(current, start, end)
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                error = e.message ?: "账单读取失败"
            } finally {
                loading = false
            }
        }
    }

    LaunchedEffect(session) { load() }

    Column(Modifier.fillMaxSize()) {
        ScnuScreenHeader(title = "消费账单", onBack = { nav.navigateUp() })
        if (session == null) {
            Column(Modifier.weight(1f).fillMaxWidth().padding(16.dp)) {
                ScnuNotice("住理会话已失效，请回到饮水页重新登录", tone = ScnuNoticeTone.Error)
            }
            return@Column
        }

        when {
            loading && bills.isEmpty() -> Column(
                Modifier.weight(1f).fillMaxWidth(),
                verticalArrangement = Arrangement.Center,
                horizontalAlignment = Alignment.CenterHorizontally,
            ) {
                CircularProgressIndicator()
                Spacer(Modifier.height(10.dp))
                Text("读取中…", style = MaterialTheme.typography.bodySmall)
            }

            error != null && bills.isEmpty() -> Column(Modifier.weight(1f).fillMaxWidth().padding(16.dp)) {
                ScnuNotice(error!!, tone = ScnuNoticeTone.Error)
                TextButton(onClick = { load() }) { Text("重试") }
            }

            else -> {
                val total = bills.sumOf { it.amount.toDoubleOrNull() ?: 0.0 }
                val header = "账户创建以来 · 共 ${bills.size} 笔" +
                    if (total > 0) " · 合计 ¥" + String.format(Locale.ROOT, "%.2f", total) else ""
                Surface(Modifier.weight(1f).fillMaxWidth(), color = MaterialTheme.colorScheme.surface) {
                    LazyColumn(
                        Modifier.fillMaxSize().padding(horizontal = 16.dp),
                        contentPadding = PaddingValues(vertical = 12.dp),
                    ) {
                        item(key = "header") {
                            Text(
                                header,
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                            Spacer(Modifier.height(6.dp))
                        }
                        items(bills) { item ->
                            BillRow(item)
                            HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)
                        }
                        if (bills.isEmpty()) {
                            item(key = "empty") {
                                Text(
                                    "暂无饮水消费记录",
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                    modifier = Modifier.padding(vertical = 12.dp),
                                )
                            }
                        }
                        if (error != null) {
                            item(key = "error") {
                                ScnuNotice(error!!, tone = ScnuNoticeTone.Warning)
                                TextButton(onClick = { load() }) { Text("刷新") }
                            }
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun BillRow(item: ZhuliBillItem) {
    Row(
        Modifier.fillMaxWidth().padding(vertical = 12.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Column(Modifier.weight(1f)) {
            Text(
                item.deviceName.ifBlank { item.typeLabel },
                style = MaterialTheme.typography.bodyLarge,
            )
            Text(
                item.createAt.ifBlank { item.typeLabel },
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
        Text(
            "-¥${item.amount}",
            style = MaterialTheme.typography.bodyLarge,
            color = MaterialTheme.colorScheme.primary,
        )
    }
}
