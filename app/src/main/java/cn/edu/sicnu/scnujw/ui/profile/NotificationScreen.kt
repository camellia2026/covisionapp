package cn.edu.sicnu.scnujw.ui.profile

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import androidx.navigation.NavController
import cn.edu.sicnu.scnujw.ui.common.LocalScnuNavBarInset
import cn.edu.sicnu.scnujw.ui.common.ScnuPage
import cn.edu.sicnu.scnujw.ui.common.scnuTopInset
import cn.edu.sicnu.scnujw.ui.theme.ScnuSpace
import cn.edu.sicnu.scnujw.ui.theme.ScnuType
import com.itos.coui.scroll.couiVerticalScroll

/**
 * 信息通知（2.2.13 新增，route `notifications`）。
 *
 * 原来三个提醒开关直接摊在「我的」页里，占掉一大块；而它们与「账号与服务管理」
 * 里的其它项性质一致（都是一个功能入口），所以收进同一个组、各自进一个子页。
 *
 * 内容是 [ReminderGroup] 原样搬过来的 —— 开关逻辑、权限行、本机探测说明一行没改，
 * 只换了容器。传 `title = null` 是因为顶栏已经写着「信息通知」。
 */
@Composable
fun NotificationScreen(nav: NavController) {
    val cs = MaterialTheme.colorScheme
    ScnuPage(
        title = "信息通知",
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
            ReminderGroup(title = null)
            Text(
                "这些提醒都在本机计算与触发，不会上传你的课表或考试信息。",
                style = ScnuType.Caption,
                color = cs.onSurfaceVariant,
            )
        }
    }
}
