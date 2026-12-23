package cn.edu.sicnu.scnujw.ui.schedule

import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.lifecycle.viewmodel.compose.viewModel
import androidx.navigation.NavController
import cn.edu.sicnu.scnujw.ui.common.LocalScnuNavBarInset
import cn.edu.sicnu.scnujw.ui.common.ScnuPage
import cn.edu.sicnu.scnujw.ui.common.scnuTopInset

/**
 * 课表整页壳（`schedule` 路由）。
 *
 * 2.1.0 起课表正文在首页；这里只保证两件事不破：
 *  1. `webauth?url=...&ret=...` 回跳、桌面小部件、极少数历史入口仍能落到能用的课表页；
 *  2. `webauth` 的 SSO 落地需要课表页自己带着一个活的 `ScheduleViewModel` 去重建。
 *
 * 正文全部在 [SchedulePane]；本页不再维护第二套布局，改课表只改那一处。
 *
 * 2.1.8 起它是手机首页「上滑查看课程表」的落点：带返回按钮，返回即回首页。
 */
@Composable
fun ScheduleScreen(
    vm: ScheduleViewModel = viewModel(),
    nav: NavController? = null,
    onBack: (() -> Unit)? = null,
) {
    // ScnuPage 的顶栏是浮层：内容自己让位，底栏是浮层同理。
    // 工具条上的学期胶囊只写「学期」两个字，完整学期名放在这里，随时看得到看的是哪一学期。
    val semester = vm.schedule?.semesterLabel?.takeIf { it.isNotBlank() }
    ScnuPage(title = "课表", subtitle = semester, largeTitle = false, onBack = onBack) { padding ->
        Column(
            Modifier
                .fillMaxSize()
                .padding(padding)
                .padding(top = scnuTopInset(), bottom = LocalScnuNavBarInset.current),
        ) {
            // gridHeight = null：撑满剩余高度（首页里则给固定高度）
            SchedulePane(vm = vm, nav = nav, gridHeight = null)
        }
    }
}
