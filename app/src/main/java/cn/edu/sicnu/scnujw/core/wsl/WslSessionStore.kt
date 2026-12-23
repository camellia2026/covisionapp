package cn.edu.sicnu.scnujw.core.wsl

import android.content.Context
import android.util.Log
import cn.edu.sicnu.scnujw.core.auth.AccountIdentityStore
import cn.edu.sicnu.scnujw.core.auth.SecureStore
import org.json.JSONObject
import java.io.File

/**
 * 川师微生活（青橄榄 SaaS）的身份凭据。
 *
 * 它不是 cookie，也不是 Bearer：前端只读 localStorage 的 `tenantCode/userCode/userInfo/
 * account_type/ding`，再把前两个放进 axios 自定义头。`userCode` 就是微信 openid，
 * 只能由微信 OAuth 生成一次，因此这里保存的是**一次性绑定结果**，不是可刷新的会话。
 *
 * 存储：AndroidKeyStore AES/GCM（复用 [SecureStore]），与 CAS 票据同一把钥匙；
 * 明文绝不落盘、不写日志。会话来源与验收方法见工作区 `scnu-wsl/HANDOFF.md`。
 */
data class WslSession(
    val tenantCode: String,
    val userCode: String,
    /** `POST wap/vcard/user-info` 返回值原样的 JSON 字符串（含 real_name/status/balance 等） */
    val userInfo: String,
    val accountType: String,
    val ding: String,
    /** 导入时绑定到的学号：换号后自动作废，避免把上一个人的钱包带进新账号 */
    val boundStudent: String? = null,
) {
    /** `userInfo.status`：1 未认证 / 2 待审核 / 3 通过 / 4 不通过 */
    fun status(): Int = runCatching { JSONObject(userInfo).optInt("status", 0) }.getOrDefault(0)

    fun realName(): String = runCatching { JSONObject(userInfo).optString("real_name") }.getOrDefault("")
}

object WslSessionStore {
    private const val TAG = "WslSessionStore"
    private const val PREFS = "scnu_wsl_secure"
    private const val KEY_BLOB = "wsl_blob"

    /**
     * 一次性导入文件（app 私有目录，`adb push` + root chown 放进来即可）。
     * 仅作为调试/无微信设备的兜底；正常用户走 `ui/wsl/WslBindScreen` 的微信 OAuth 自动绑定。
     */
    private const val PROVISION_FILE = "wsl_session.json"

    /**
     * 读凭据。没有就尝试导入一次；导入文件不存在时返回 null（调用方显示「未绑定」）。
     * 换号保护：绑定学号与当前学号不一致时直接作废并返回 null。
     */
    fun load(context: Context): WslSession? {
        var session = readBlob(context)
        if (session == null) {
            importFromFile(context)
            session = readBlob(context) ?: return null
        }
        val owner = AccountIdentityStore.load(context)?.studentCode?.takeIf { it.isNotBlank() }
        if (owner != null && !session.boundStudent.isNullOrBlank() && session.boundStudent != owner) {
            Log.w(TAG, "微生活凭据与当前账号不符，已作废")
            clear(context)
            return null
        }
        return session
    }

    fun save(context: Context, session: WslSession) {
        val blob = SecureStore.encrypt(encode(session).toString()) ?: run {
            Log.w(TAG, "Keystore 不可用，凭据未落盘")
            return
        }
        context.getSharedPreferences(PREFS, Context.MODE_PRIVATE).edit()
            .putString(KEY_BLOB, blob).apply()
    }

    fun clear(context: Context) {
        context.getSharedPreferences(PREFS, Context.MODE_PRIVATE).edit().clear().apply()
    }

    fun hasSession(context: Context): Boolean = readBlob(context) != null

    /**
     * 从 `filesDir/wsl_session.json` 导入。字段名与逆向产物 `h5_session.json` 一致：
     * `{tenantCode, userCode, userInfo, account_type, ding}`（`userInfo` 是 JSON **字符串**）。
     */
    fun importFromFile(context: Context): Boolean {
        val file = File(context.filesDir, PROVISION_FILE)
        if (!file.isFile) return false
        return try {
            val o = JSONObject(file.readText())
            val session = WslSession(
                tenantCode = o.optString("tenantCode", "S10113").ifBlank { "S10113" },
                userCode = o.optString("userCode").trim(),
                userInfo = o.optString("userInfo"),
                accountType = o.optString("account_type", o.optString("accountType")),
                ding = o.optString("ding", "2").ifBlank { "2" },
                boundStudent = AccountIdentityStore.load(context)?.studentCode?.takeIf { it.isNotBlank() },
            )
            if (session.userCode.isBlank() || session.userInfo.isBlank()) {
                Log.w(TAG, "导入文件缺少 userCode/userInfo，忽略")
                false
            } else {
                save(context, session)
                // 不打印凭据内容，只记录长度，够判断是否导对了
                Log.i(TAG, "已导入微生活凭据 userCode=${session.userCode.length} userInfo=${session.userInfo.length}")
                true
            }
        } catch (e: Exception) {
            Log.w(TAG, "导入失败: ${e.javaClass.simpleName}")
            false
        } finally {
            runCatching { file.delete() }
        }
    }

    private fun readBlob(context: Context): WslSession? {
        val raw = context.getSharedPreferences(PREFS, Context.MODE_PRIVATE).getString(KEY_BLOB, null)
            ?: return null
        val plain = SecureStore.decrypt(raw) ?: run {
            Log.w(TAG, "凭据解密失败，按未绑定处理")
            return null
        }
        return runCatching { decode(JSONObject(plain)) }
            .onFailure { Log.w(TAG, "凭据解析失败: ${it.javaClass.simpleName}") }
            .getOrNull()
    }

    private fun encode(s: WslSession): JSONObject = JSONObject().apply {
        put("tenantCode", s.tenantCode)
        put("userCode", s.userCode)
        put("userInfo", s.userInfo)
        put("account_type", s.accountType)
        put("ding", s.ding)
        put("boundStudent", s.boundStudent ?: "")
    }

    private fun decode(o: JSONObject) = WslSession(
        tenantCode = o.optString("tenantCode", "S10113").ifBlank { "S10113" },
        userCode = o.optString("userCode"),
        userInfo = o.optString("userInfo"),
        accountType = o.optString("account_type"),
        ding = o.optString("ding", "2").ifBlank { "2" },
        boundStudent = o.optString("boundStudent").ifBlank { null },
    )
}
