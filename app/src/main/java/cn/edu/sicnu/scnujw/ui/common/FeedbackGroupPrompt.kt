package cn.edu.sicnu.scnujw.ui.common

import android.content.Context

/**
 * 首次安装后的反馈群引导（一次性）。
 *
 * 规则：
 * - **首次安装**：登录成功后自动打开一次 QQ 反馈群；没装 QQ 时只复制群号。
 * - **覆盖更新**（2.0.1 → 2.1 等）：启动时直接标记为已处理，永不自动打开；
 *   更新文案只写「欢迎加入反馈群」和「我的 → 底部反馈群」。
 * - **同版本再次启动**：什么都不做。
 *
 * 首次安装用系统包信息判断（`firstInstallTime == lastUpdateTime`），不依赖自定义
 * 版本标记：`install -r` 重装同一版本也会被当作更新，不会误触发。
 */
object FeedbackGroupPrompt {
    private const val PREFS = "scnu_feedback_group"
    private const val KEY_PROMPTED = "prompted"

    /** 同一次安装内 firstInstallTime / lastUpdateTime 允许的毫秒误差。 */
    private const val FRESH_INSTALL_TOLERANCE_MS = 5_000L

    /**
     * 启动时调用一次。
     *
     * @param upgraded 本次启动是否为版本升级（[cn.edu.sicnu.scnujw.core.update.UpdateTelemetry]
     *   已经识别到旧 → 新版本）。升级用户和老用户直接标记为已处理，只有真正的首次安装
     *   保持「待登录后触发」。
     */
    fun markLaunch(context: Context, upgraded: Boolean) {
        val prefs = context.applicationContext.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
        if (prefs.getBoolean(KEY_PROMPTED, false)) return
        if (upgraded || !isFreshInstall(context)) {
            prefs.edit().putBoolean(KEY_PROMPTED, true).apply()
        }
    }

    /**
     * 登录成功后调用；只有「首次安装 + 尚未提示」才打开一次群。
     *
     * 先落盘再打开：QQ 拉起后 App 会退到后台，进程随时可能被回收，不能等回来再记。
     *
     * @return 是否真的尝试打开了 QQ（未安装 QQ 时返回 false，但群号已复制）。
     */
    fun maybeOpenAfterLogin(context: Context): Boolean {
        val app = context.applicationContext
        val prefs = app.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
        if (prefs.getBoolean(KEY_PROMPTED, false)) return false
        if (!isFreshInstall(app)) {
            // 不是首次安装（老用户/升级用户）：不再补提示。
            prefs.edit().putBoolean(KEY_PROMPTED, true).apply()
            return false
        }
        prefs.edit().putBoolean(KEY_PROMPTED, true).apply()
        return QqGroup.open(app)
    }

    private fun isFreshInstall(context: Context): Boolean = runCatching {
        val info = context.packageManager.getPackageInfo(context.packageName, 0)
        (info.lastUpdateTime - info.firstInstallTime) <= FRESH_INSTALL_TOLERANCE_MS
    }.getOrDefault(false)
}
