package cn.edu.sicnu.scnujw.core.yishoufa

/**
 * 顺丰 MIMP 会话。
 *
 * [cookie] 是 MIMP 登录后下发的 `sessionId / JSESSIONID / _login_user_id_` 等 Cookie 串，
 * 只用于 `createIdentityCode` 与 `queryStudentWaittingWaybill` 两个只读接口；
 * [staticSeg] 是身份码中 `ACS` 之后的 10 位静态段，与账号永久绑定。
 *
 * 身份码本身是伪动态：`(当前 Unix 秒 - 1640010000) + "ACS" + staticSeg`，
 * 拿到 staticSeg 后本地即可生成，不需要每次请求，也不需要微信登录态。
 */
data class YishoufaSession(
    val cookie: String,
    val mobile: String,
    val staticSeg: String,
    val createdAt: Long,
)

/** 校园待取件列表的一项；接口不回运单号，取件码直接给出。 */
data class SfParcel(
    val storeName: String,
    val pickUpCode: String?,
    val waitingPickType: String?,
    val originateContacts: String?,
    val destinationContacts: String?,
) {
    val isFengchao: Boolean get() = waitingPickType == "1"
    val displayStore: String get() = if (isFengchao) "$storeName（丰巢柜）" else storeName
}

/**
 * 顺丰 MIMP 业务异常。
 *
 * [needLogin] 只对应 `100111 用户信息失效`：待取件接口失效。若已拿到身份码静态段，
 * UI 应保留本地身份码、只提示重新登录；没有静态段时才清会话回登录页。
 */
class YishoufaException(
    val code: String?,
    override val message: String,
    val needLogin: Boolean = code == "100111",
) : Exception(message)
