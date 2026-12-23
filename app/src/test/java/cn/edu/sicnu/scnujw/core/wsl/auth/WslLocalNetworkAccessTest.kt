package cn.edu.sicnu.scnujw.core.wsl.auth

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * 本地网络权限口径回归：
 * 只有 target >= 37 且系统 >= 37 才需要 ACCESS_LOCAL_NETWORK。
 */
class WslLocalNetworkAccessTest {

    @Test
    fun android16_neverRequiresRuntimePermission() {
        // Android 16（API 36）本地网络默认开放；该权限在系统上不可授予。
        assertFalse(WslLocalNetworkAccess.requiresPermission(sdkInt = 36, targetSdk = 36))
        assertFalse(WslLocalNetworkAccess.requiresPermission(sdkInt = 36, targetSdk = 37))
    }

    @Test
    fun target36_onAndroid17_usesImplicitGrant() {
        // target < 37 在 Android 17 通过 INTERNET 获得隐式授权，不要运行时申请。
        assertFalse(WslLocalNetworkAccess.requiresPermission(sdkInt = 37, targetSdk = 36))
        assertFalse(WslLocalNetworkAccess.requiresPermission(sdkInt = 38, targetSdk = 36))
    }

    @Test
    fun target37_onAndroid17_requiresRuntimePermission() {
        assertTrue(WslLocalNetworkAccess.requiresPermission(sdkInt = 37, targetSdk = 37))
        assertTrue(WslLocalNetworkAccess.requiresPermission(sdkInt = 38, targetSdk = 37))
    }
}
