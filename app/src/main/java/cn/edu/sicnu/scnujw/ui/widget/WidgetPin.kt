package cn.edu.sicnu.scnujw.ui.widget

import android.appwidget.AppWidgetManager
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import kotlinx.coroutines.delay

/**
 * 「添加到桌面」的平台差异封装。
 *
 * AOSP：`requestPinAppWidget` 不查权限，由启动器弹确认框。
 *
 * MIUI / HyperOS：请求会进 `com.miui.home/.launcher.AddItemActivity`（action
 * `CONFIRM_PIN_APPWIDGET`），由 `PinShortcutRequestUtils` 检查 App 是否持有
 * `com.android.launcher.permission.INSTALL_SHORTCUT`（权限管理里的「桌面快捷方式」）：
 *  - 允许：直接添加，**不弹确认、不回调**；
 *  - 拒绝：只写 `add widget failed, <pkg> has no permission`，界面无任何反应。
 * 所以小米机型不能用返回值或回调判断成败，只能调用后轮询实例数。
 *
 * vivo / iQOO：默认桌面 `com.bbk.launcher2` 对标准 AppWidget 的 pin 请求无效果
 * （要接 vivo 原子组件 SDK 并上架审核），直接给手动路径，不调用。
 *
 * 华为 / 荣耀 / OPPO / 三星：启动器自己弹确认框，按标准流程处理即可。
 */
object WidgetPin {

    /** 请求钉到桌面；返回 false 表示当前桌面不支持该 API。 */
    fun request(context: Context, receiver: Class<*>): Boolean {
        val manager = AppWidgetManager.getInstance(context)
        if (!manager.isRequestPinAppWidgetSupported) return false
        val provider = ComponentName(context, receiver)
        // 成功回调只在「用户真正确认」时触发；MIUI 静默添加不会触发，我们也不需要。
        return runCatching { manager.requestPinAppWidget(provider, null, null) }.getOrDefault(false)
    }

    /** 当前 provider 已绑定的实例数，配合 [awaitAdded] 判断小米是否静默添加成功。 */
    fun count(context: Context, receiver: Class<*>): Int =
        AppWidgetManager.getInstance(context)
            .getAppWidgetIds(ComponentName(context, receiver))
            .size

    /**
     * 等待实例数超过 [before]。
     *
     * 用于所有会调用 `requestPinAppWidget` 的机型（2.2.4 起不再只给 MIUI）：
     *  - MIUI/HyperOS：不弹确认，添加是同步的，几百毫秒就能看到；
     *  - AOSP / 华为 / 荣耀 / OPPO / 三星：会弹系统确认框，用户点确认后实例数才增加，
     *    所以超时要放宽（默认 8s，比原来的 4s 长）。
     *
     * 返回值现在我们**如实使用**：false 不代表「一定失败」（用户可能还在确认框上），
     * 调用方据此给出可执行的手动路径，而不是静默什么都不发生。
     */
    suspend fun awaitAdded(
        context: Context,
        receiver: Class<*>,
        before: Int,
        timeoutMs: Long = 8_000,
    ): Boolean {
        val manager = AppWidgetManager.getInstance(context)
        val provider = ComponentName(context, receiver)
        var waited = 0L
        while (waited < timeoutMs) {
            delay(POLL_MS)
            waited += POLL_MS
            if (manager.getAppWidgetIds(provider).size > before) return true
        }
        return false
    }

    /**
     * 当前默认桌面的添加行为。
     *
     * - [MIUI]：不弹确认，靠 `com.android.launcher.permission.INSTALL_SHORTCUT` 静默添加；
     * - [VIVO]：默认桌面（`com.bbk.launcher2`）对标准 AppWidget 的 pin 请求无效果，
     *   必须接 vivo 原子组件 SDK 并上架审核，所以直接给手动路径；
     * - [STANDARD]：华为 / 荣耀 / OPPO / 三星等由启动器弹确认框。
     */
    enum class PinLauncher { STANDARD, MIUI, VIVO }

    fun launcherKind(context: Context): PinLauncher = kindOf(defaultHomePackage(context))

    internal fun kindOf(pkg: String?): PinLauncher = when (pkg) {
        MIUI_HOME -> PinLauncher.MIUI
        VIVO_HOME -> PinLauncher.VIVO
        else -> PinLauncher.STANDARD
    }

    private fun defaultHomePackage(context: Context): String? {
        val intent = Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_HOME)
        return context.packageManager
            .resolveActivity(intent, PackageManager.MATCH_DEFAULT_ONLY)
            ?.activityInfo?.packageName
    }

    private const val MIUI_HOME = "com.miui.home"
    private const val VIVO_HOME = "com.bbk.launcher2"
    private const val POLL_MS = 250L
}
