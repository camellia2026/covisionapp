package cn.edu.sicnu.scnujw.feature.shower.data

import cn.edu.sicnu.scnujw.feature.shower.api.NetworkModule
import cn.edu.sicnu.scnujw.feature.shower.api.getVerificationCodeSafe
import cn.edu.sicnu.scnujw.feature.shower.api.loginSafe
import cn.edu.sicnu.scnujw.feature.shower.api.registerAndLoginSafe
import cn.edu.sicnu.scnujw.feature.shower.model.LoginData
import cn.edu.sicnu.scnujw.feature.shower.utils.MD5Utils
import cn.edu.sicnu.scnujw.feature.shower.utils.PrefsHelper
import cn.edu.sicnu.scnujw.feature.shower.utils.SignUtils

object AuthRepository {
    /** `/user/registerAndLogin` 的 `type`：0 = 登录 / 首次注册（与官方 App 一致）。 */
    const val REGISTER_TYPE = 0

    /** 换手机号用的 `type`（服务端语义；发码时 [sendSmsCode] 的 `typeId = 5` 与之配套）。 */
    const val CHANGE_PHONE_TYPE = 5

    suspend fun login(phone: String, passwordRaw: String): Result<LoginData> {
        return try {
            val encryptedPassword = MD5Utils.encryptPassword(passwordRaw)
            val response = NetworkModule.apiService.loginSafe(
                telephone = phone,
                password = encryptedPassword
            )
            if (response.success && response.data != null) {
                val data = response.data
                NetworkModule.updateAuth(
                    loginCode = data.loginCode,
                    userId = data.userId.toString(),
                    accountId = data.userAccount.accountId.toString(),
                    projectId = data.userAccount.projectId.toString(),
                    telephone = phone
                )
                // 持久化
                PrefsHelper.saveAuth(
                    data.loginCode, data.userId.toString(),
                    data.userAccount.accountId.toString(),
                    data.userAccount.projectId.toString(), phone,
                    data.userAccount.name
                )
                Result.success(data)
            } else {
                Result.failure(Exception(response.displayMessage ?: "登录失败"))
            }
        } catch (e: Exception) {
            Result.failure(e)
        }
    }

    /**
     * 发短信验证码。
     *
     * `typeId` 是验证码的用途，官方按这个值决定发什么模板、校验时怎么比对：
     * - `3` = 登录 / 注册（默认，不需要登录态）
     * - `5` = 更换手机号 —— **号要填「新」手机号**，不是当前绑定的那个。
     *   抓包实测：换号时 `telephone=新号&typeId=5`，旧号只出现在认证参数里
     *   （`telPhone`）。发到旧号用户根本收不到，会一直提示验证码错误。
     */
    suspend fun sendSmsCode(phone: String, typeId: Int = 3): Result<Unit> {
        return try {
            // secret 按手机号动态计算（官方算法），所有人可用
            val secret = SignUtils.smsSecret(phone)
            val resp = NetworkModule.apiService.getVerificationCodeSafe(phone, secret, typeId)
            if (resp.success) Result.success(Unit)
            else Result.failure(Exception(resp.displayMessage ?: "发送失败"))
        } catch (e: Exception) { Result.failure(e) }
    }

    /**
     * 短信验证码登录（首次自动注册）。
     *
     * [type] 是服务端的「注册入口」参数，2.2.2 之前这里用的是接口签名里的默认值 **5**，
     * 而同一文件的注释把 5 记成「更换手机号」的语义 —— 两者对不上，正是用户反馈
     * 「验证码登录后说没有绑定学校」最可疑的一环（服务端按 type 决定要不要带学校上下文）。
     *
     * 现在把语义讲清楚：**首次注册用 [REGISTER_TYPE]**，换号走 [CHANGE_PHONE_TYPE]；
     * 登录入口固定传 [REGISTER_TYPE]，由服务端在账号已存在时按「登录」处理。
     */
    suspend fun smsLogin(
        phone: String,
        smsCode: String,
        type: Int = REGISTER_TYPE,
    ): Result<LoginData> {
        return try {
            val response = NetworkModule.apiService.registerAndLoginSafe(phone, smsCode, type = type)
            if (response.success && response.data != null) {
                val data = response.data
                NetworkModule.updateAuth(data.loginCode, data.userId.toString(),
                    data.userAccount.accountId.toString(), data.userAccount.projectId.toString(), phone)
                PrefsHelper.saveAuth(data.loginCode, data.userId.toString(),
                    data.userAccount.accountId.toString(), data.userAccount.projectId.toString(), phone,
                    data.userAccount.name)
                Result.success(data)
            } else {
                Result.failure(Exception(response.displayMessage ?: "登录失败"))
            }
        } catch (e: Exception) { Result.failure(e) }
    }
}
