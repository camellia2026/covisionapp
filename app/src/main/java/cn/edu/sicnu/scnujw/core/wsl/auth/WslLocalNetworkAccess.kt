package cn.edu.sicnu.scnujw.core.wsl.auth

import android.Manifest
import android.content.Context
import android.content.pm.PackageManager
import android.os.Build
import androidx.core.content.ContextCompat

/**
 * 微生活绑定的本地网络访问口径。
 *
 * 只有「App targetSdk >= 37 且系统 >= Android 17 (API 37)」才需要
 * `ACCESS_LOCAL_NETWORK` 运行时权限：
 * - target < 37 + 系统 >= 37：`INTERNET` 带来隐式授权，官方明确要求此时不要在运行时申请；
 * - 系统 < 37：Android 16 本地网络默认开放（opt-in 阶段），更早版本无此限制。
 *
 * 旧实现按 `SDK_INT >= 36` 无条件检查，Android 16 上该权限不可授予，
 * `checkSelfPermission` 恒为 DENIED，绑定因此被迫退回 `127.0.0.1`——微信会拦这个地址，
 * 表现为绑定页提示本地网络异常、微信内打开授权链接长时间白屏。
 */
object WslLocalNetworkAccess {

    /** 系统开始强制执行本地网络保护的 API 级别（Android 17）。 */
    const val ENFORCED_SDK_INT = 37

    /** App 只有 target 到这一级别才受强制执行约束。 */
    const val ENFORCED_TARGET_SDK = 37

    /** 纯函数，便于单测：当前组合是否真的需要运行时权限。 */
    fun requiresPermission(sdkInt: Int, targetSdk: Int): Boolean =
        sdkInt >= ENFORCED_SDK_INT && targetSdk >= ENFORCED_TARGET_SDK

    /**
     * 当前 App 是否可以访问本地网络。
     *
     * 不需要权限的组合直接返回 true（隐式授权/默认开放）；需要权限时再查授予状态。
     */
    fun isGranted(context: Context): Boolean {
        if (!requiresPermission(Build.VERSION.SDK_INT, context.applicationInfo.targetSdkVersion)) {
            return true
        }
        return ContextCompat.checkSelfPermission(
            context,
            Manifest.permission.ACCESS_LOCAL_NETWORK,
        ) == PackageManager.PERMISSION_GRANTED
    }

    /** 绑定页进入时是否需要发起运行时申请。 */
    fun shouldRequest(context: Context): Boolean = !isGranted(context)
}
