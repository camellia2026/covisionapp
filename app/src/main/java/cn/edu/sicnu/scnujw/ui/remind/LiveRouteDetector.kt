package cn.edu.sicnu.scnujw.ui.remind

import android.content.Context
import android.content.pm.PackageManager
import android.os.Build
import android.provider.Settings
import cn.edu.sicnu.scnujw.BuildConfig
import cn.edu.sicnu.scnujw.core.remind.LiveInputs
import cn.edu.sicnu.scnujw.core.remind.LiveRoute
import cn.edu.sicnu.scnujw.core.remind.LiveRouteDecider
import cn.edu.sicnu.scnujw.core.remind.LiveSupport

/**
 * 路由探测的 Android 侧（2.2.9）。判定本身在 `core/remind/LiveRoute.kt`，这里只负责取值。
 *
 * 三处取值都有风险，全部 `runCatching`：
 *  1. `SystemProperties.get("ro.mi.os.version.name")` 是 `@hide` 的系统属性，靠反射读；
 *  2. `Settings.System["notification_focus_protocol"]` 是小米**约定俗成**的键，别的 ROM 上没有；
 *  3. `content://miui.statusbar.notification.public` 的 `canShowFocus` 是小米 SystemUI 的私有
 *     provider 方法，无文档、无保护，换版本就可能失效。
 *
 * 任何一步失败都只是让判定降级，**绝不抛给调用方** —— 探测不该成为新的失败点。
 */
object LiveRouteDetector {

    /** 与 `ReminderPrefs` 同一个文件，用于 `DebugGroup` 里的通道演示。 */
    private const val PREFS = "scnu_prefs"
    private const val KEY_DEBUG_ROUTE = "remind_debug_route"

    fun detect(ctx: Context): LiveSupport = LiveRouteDecider.decide(readInputs(ctx))

    /** 管理端把路由钉死成某个值，用来在模拟器上验证三条通道的渲染；正式用户读不到也设不了。 */
    fun debugOverride(ctx: Context): LiveRoute? {
        if (!BuildConfig.ADMIN_TOOLS) return null
        val raw = ctx.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
            .getString(KEY_DEBUG_ROUTE, null) ?: return null
        return runCatching { LiveRoute.valueOf(raw) }.getOrNull()
    }

    fun setDebugOverride(ctx: Context, route: LiveRoute?) {
        if (!BuildConfig.ADMIN_TOOLS) return
        val edit = ctx.getSharedPreferences(PREFS, Context.MODE_PRIVATE).edit()
        if (route == null) edit.remove(KEY_DEBUG_ROUTE) else edit.putString(KEY_DEBUG_ROUTE, route.name)
        edit.apply()
    }

    /** 把每次探测的结果记进诊断：出问题时能反推是哪一步没认出来。只在管理员构建里记。 */
    fun readInputs(ctx: Context): LiveInputs {
        val brand = Build.BRAND.orEmpty()
        val manufacturer = Build.MANUFACTURER.orEmpty()
        val xiaomi = isXiaomi(brand, manufacturer)
        val sdk = Build.VERSION.SDK_INT
        return LiveInputs(
            sdkInt = sdk,
            sdkFull = if (sdk >= 36) runCatching { Build.VERSION.SDK_INT_FULL }.getOrNull() else null,
            brand = brand,
            manufacturer = manufacturer,
            release = Build.VERSION.RELEASE.orEmpty(),
            romVersion = if (xiaomi) miuiRomVersion() else oplusRomVersion(),
            buildId = if (xiaomi) Build.VERSION.INCREMENTAL.orEmpty() else Build.DISPLAY.orEmpty(),
            focusProtocol = if (xiaomi) focusProtocol(ctx) else 0,
            canPostPromoted = canPostPromoted(ctx),
            canShowFocus = if (xiaomi) canShowFocus(ctx) else null,
        )
    }

    private fun isXiaomi(brand: String, manufacturer: String): Boolean {
        val set = setOf(brand.lowercase(), manufacturer.lowercase())
        return set.any { it in setOf("xiaomi", "redmi", "poco") }
    }

    /** `ro.mi.os.version.name` 是 @hide，只能反射；旧 MIUI 上不存在。 */
    private fun miuiRomVersion(): String? = systemProperty("ro.mi.os.version.name")
        ?: systemProperty("ro.miui.ui.version.name")

    private fun oplusRomVersion(): String? = systemProperty("ro.build.version.oplusrom")
        ?: systemProperty("ro.build.version.opporom")

    private fun systemProperty(key: String): String? = runCatching {
        val clazz = Class.forName("android.os.SystemProperties")
        val get = clazz.getMethod("get", String::class.java)
        (get.invoke(null, key) as? String)?.takeIf { it.isNotBlank() }
    }.getOrNull()

    private fun focusProtocol(ctx: Context): Int = runCatching {
        Settings.System.getInt(ctx.contentResolver, "notification_focus_protocol", 0)
    }.getOrDefault(0)

    private fun canPostPromoted(ctx: Context): Boolean {
        if (Build.VERSION.SDK_INT < 36) return false
        return runCatching {
            ctx.getSystemService(android.app.NotificationManager::class.java)
                ?.canPostPromotedNotifications() == true
        }.getOrDefault(false)
    }

    /**
     * 小米私有 provider，只在焦点协议 ≥ 3 时才问（减少无谓的跨进程调用）。
     * 返回 null 表示「不知道」，上层据此显示「权限未知」。
     */
    private fun canShowFocus(ctx: Context): Boolean? {
        if (focusProtocol(ctx) < 3) return null
        return runCatching {
            val bundle = android.os.Bundle().apply { putString("package", ctx.packageName) }
            val result = ctx.contentResolver.call(
                android.net.Uri.parse("content://miui.statusbar.notification.public"),
                "canShowFocus",
                null,
                bundle,
            )
            if (result != null && result.containsKey("canShowFocus")) result.getBoolean("canShowFocus") else null
        }.getOrNull()
    }

    /**
     * 通知权限是否开着（`POST_NOTIFICATIONS` + 应用级总开关）。
     *
     * **必须有 API 33 守卫**：`POST_NOTIFICATIONS` 自 API 33 才是运行时权限，而本应用
     * minSdk 31。31/32 上 `checkSelfPermission` 对它恒为 DENIED，不守卫就等于
     * 「所有 API 31/32 手机上一条提醒都发不出来」。仓库里其余四处
     * （`ShowerScreen`、`WslBindScreen`、`WslBindService`、`feature-shower Notifier`）
     * 都是这么写的，2.2.9 这里漏了。
     */
    fun notificationsAllowed(ctx: Context): Boolean {
        val granted = Build.VERSION.SDK_INT < 33 ||
            ctx.checkSelfPermission(android.Manifest.permission.POST_NOTIFICATIONS) ==
            PackageManager.PERMISSION_GRANTED
        if (!granted) return false
        return runCatching {
            androidx.core.app.NotificationManagerCompat.from(ctx).areNotificationsEnabled()
        }.getOrDefault(false)
    }
}
