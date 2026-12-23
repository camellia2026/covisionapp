package cn.edu.sicnu.scnujw.core.zhuli

/** 住理账号的会话；只存服务端返回的令牌与项目信息，不存密码。 */
data class ZhuliSession(
    val platformToken: String,
    /** 登录返回的学校/项目地址，业务请求都发到这里。 */
    val serverAddr: String,
    val sessionSecret: String,
    val serverAppId: String,
    val serverId: String,
    val userId: String,
    val identityCode: String,
    val phone: String,
    val mobile: String,
    val balance: String? = null,
    /** 账户创建时间（`user_detail.create_at`）；账单查询从这里开始。 */
    val createdAt: String? = null,
)

/** 住理设备；饮水设备的 `device_type` 为 2 或 4（0 洗浴、3 洗衣）。 */
data class ZhuliDevice(
    val id: String,
    val name: String,
    val location: String,
    val deviceType: Int,
    val status: Int,
    val netType: Int,
    val primaryNetType: Int,
    val changeNetwork: Boolean,
    val netModule: String,
    val raw: String,
) {
    val isDrinking: Boolean get() = deviceType == DrinkingTypeA || deviceType == DrinkingTypeB

    companion object {
        const val DrinkingTypeA = 2
        const val DrinkingTypeB = 4

        /** 住理 H5 的 `EnumDeviceConsumeType`：2/4 → drinking。 */
        fun consumeTypeOf(deviceType: Int): String? = when (deviceType) {
            DrinkingTypeA, DrinkingTypeB -> "drinking"
            0 -> "bath"
            3 -> "laundry"
            else -> null
        }
    }
}

/** 查询设备后、开始出水前确认页需要的数据。 */
data class ZhuliPrepared(
    val device: ZhuliDevice,
    val netType: Int,
    val balance: String?,
)

/** 一次进行中的订单；[phase] 为 starting / running / stopping / unknown。 */
data class ZhuliActive(
    val orderId: String,
    val deviceId: String,
    val deviceName: String,
    val startedAt: Long,
    val phase: String,
    val amount: String? = null,
)

/** 账单快照；[finished] 为 true 时订单已结算。 */
data class ZhuliBill(
    val orderId: String,
    val status: String,
    val amount: String?,
) {
    val finished: Boolean
        get() = status in setOf("finished", "refund", "cancel", "cancelled", "canceled", "closed")
}

/** 消费账单的一行（`consume/list_record_by_staffid`）。 */
data class ZhuliBillItem(
    val orderId: String,
    val createAt: String,
    /** drinking / bath / laundry … */
    val type: String,
    /** 已格式化为两位小数的金额。 */
    val amount: String,
    val status: String,
    val deviceName: String,
) {
    val typeLabel: String
        get() = when (type) {
            "drinking" -> "饮水"
            "bath" -> "洗浴"
            "laundry" -> "洗衣"
            "blower" -> "吹风"
            else -> type.ifBlank { "消费" }
        }
}

/** 常用设备：查询成功一次后本地记住，按账号隔离。 */
data class ZhuliSavedDevice(
    val id: String,
    val name: String,
    val location: String,
    val userId: String,
    val lastUsed: Long,
)

/** 最近一次饮水的结算结果，跨进程保留，用于页面上的「本次消费」。 */
data class ZhuliLastBill(
    val orderId: String,
    val deviceName: String,
    val amount: String,
    val status: String,
    val finishedAt: Long,
    val userId: String,
)

/** 住理业务失败；[code] 是服务端原始错误码/文案，[needReauth] 表示会话已失效。 */
class ZhuliException(
    message: String,
    val code: String? = null,
    val needReauth: Boolean = false,
) : Exception(message)
