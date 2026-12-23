package cn.edu.sicnu.scnujw.ui.widget

import android.content.Context
import android.content.Intent
import cn.edu.sicnu.scnujw.MainActivity
import cn.edu.sicnu.scnujw.ui.AppIntentRouter

/**
 * 点课程卡 → 打开 App 的首页。4×2 与 2×2 共用。
 *
 * 2.1.0 起课表并入首页（`home`），`schedule` 只剩一个转发壳，所以这里直接落 home。
 */
internal fun openSchedule(context: Context) =
    androidx.glance.appwidget.action.actionStartActivity(
        Intent(context, MainActivity::class.java).apply {
            putExtra(AppIntentRouter.EXTRA_ROUTE, "home")
            flags = Intent.FLAG_ACTIVITY_NEW_TASK or
                Intent.FLAG_ACTIVITY_CLEAR_TOP or
                Intent.FLAG_ACTIVITY_SINGLE_TOP
        },
    )
