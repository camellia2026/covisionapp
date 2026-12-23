package cn.edu.sicnu.scnujw.ui.common

import android.content.Context
import cn.edu.sicnu.scnujw.BuildConfig
import cn.edu.sicnu.scnujw.core.cloud.CloudSessionStore
import cn.edu.sicnu.scnujw.core.identity.DeviceIdentity

/**
 * 管理员专属入口的可见性（2.2.4，2.2.13 改为角色驱动）。
 *
 * ## 为什么 2.2.13 要改
 *
 * 2.2.4 起的判定是 `BuildConfig.ADMIN_TOOLS && LocalAdminMode.isOn` —— 纯构建期常量，
 * 与「你是谁」无关。也就是说任何一个包，只要 `ADMIN_TOOLS` 是 true，任何人都能点开
 * 调试页。2.2.13 接入统一账号后，管理员应该是**一个账号属性**，而不是包的属性。
 *
 * ## 现在的判定（任一为真即可见）
 *
 * 1. **云端账号 role == admin**：主路径。服务端 `guards.ts:109` 会再校验一次，
 *    所以即使有人伪造本地状态，`/api/admin/…` 依然 403。前端隐藏只是第一层。
 * 2. **debug 构建 + 设备在白名单里**：本地联调时连不上服务器也要能进调试页。
 *    白名单来自 `local.properties` 的 `adminDeviceIds`，release 构建里
 *    [BuildConfig.ADMIN_DEVICE_IDS] 恒为空串，所以这条路在正式包里不存在。
 * 3. **管理员测试构建 `ADMIN_TOOLS`**：2.2.4 的原始判据。2.2.13 起被绑成
 *    `ADMIN_TOOLS && LocalAdminMode.isOn`，而 `LocalAdminMode` 唯一的入口是登录页那个
 *    「管理员登录（本地测试）」按钮，它自己又受 `SHOW_LOCAL_ADMIN_ENTRY`（默认 false）控制。
 *    两个开关一叠，结果是 2.2.13–2.2.21 的本地测试包里**管理员入口一个都不显示** ——
 *    功能写了、路由注册了，打字的人却看不到（2.2.21 用户实测：「根本看不到」）。
 *    2.2.21 恢复成只看构建期常量：包打成管理员测试包，功能就该在。
 *    `AGENTS.md §2` 写的也是这个口径（ADMIN_TOOLS 控制调试组可见性，公开发行前置 false）。
 *
 * ## 门控点不止一处
 *
 * `AppScaffold` 里 `diag` 这条路由本身也是条件注册的 —— 藏了入口但路由还在
 * 等于没藏（深链、返回栈恢复都能绕过去）。改判定时两处必须同时生效。
 */
object AdminGate {

    /**
     * 纯函数版，便于 JVM 单测（不碰 Context / BuildConfig / SharedPreferences）。
     *
     * 三个来源都与「构建期」和「运行期」解耦，方便逐条验真值表：
     *  - [cloudAdmin]：云端账号角色是 admin
     *  - [deviceWhitelisted]：本机设备号命中白名单（调用方已按 debug/release 决定 true/false）
     *  - [legacyAdminMode]：管理员测试构建（`BuildConfig.ADMIN_TOOLS`）
     *
     * @param buildDebug release 构建传 false —— 设备白名单只在 debug 包里有意义，
     *   即使有人给 release 包塞了设备号，也不认。
     */
    fun visible(
        buildDebug: Boolean,
        cloudAdmin: Boolean,
        deviceWhitelisted: Boolean,
        legacyAdminMode: Boolean,
    ): Boolean = cloudAdmin || (buildDebug && deviceWhitelisted) || legacyAdminMode

    fun visible(ctx: Context): Boolean = visible(
        buildDebug = BuildConfig.DEBUG,
        cloudAdmin = CloudSessionStore.isAdmin(ctx),
        deviceWhitelisted = deviceWhitelisted(ctx),
        legacyAdminMode = BuildConfig.ADMIN_TOOLS,
    )

    /**
     * 本机设备号是否在 `adminDeviceIds` 白名单里。
     *
     * 列表是逗号分隔的设备号（`DeviceIdentity.deviceId` 生成的随机 UUID）。
     * 空配置 = 白名单关闭，不做任何计算。
     *
     * 只读一次 `deviceId`：它内部可能触发 Keystore 生成密钥，不该在每次重组时都跑。
     * 判定结果由 [visible] 的调用方按需要缓存（目前调用点都是每次进入页面算一次，可接受）。
     */
    private fun deviceWhitelisted(ctx: Context): Boolean {
        val raw = BuildConfig.ADMIN_DEVICE_IDS.trim()
        if (raw.isEmpty()) return false
        val allowed = raw.split(',').map { it.trim() }.filter { it.isNotEmpty() }.toSet()
        if (allowed.isEmpty()) return false
        val id = runCatching { DeviceIdentity.deviceId(ctx) }.getOrNull().orEmpty()
        return id.isNotEmpty() && allowed.contains(id)
    }
}
