package cn.edu.sicnu.scnujw.core.wsl.libic

/**
 * libic 业务错误码（`API.md` §6）。
 *
 * 本系统 **HTTP 恒 200**，成功与否只能看响应体里的 `code`。服务端的 `message` 本身就是中文，
 * 客户端优先原样展示；只有 message 为空时才用 [messageOf] 兜底，避免页面出现「服务返回 500」。
 */
object LibicCode {
    const val OK = 0

    /** 参数缺失；服务端**也用同一个码**表示「请求频繁,请稍后重试」（API.md §2.2.1）。 */
    const val PARAMETER = 1

    const val PARAMETER_INVALID = 100
    const val UNAUTHORIZED = 300

    /** 验证码错误 / 认证失败（看 message 区分）。 */
    const val AUTH_FAILED = 301

    /** 角色不足（如 `/seatDevice/mcoordinate`、`/creditRec`）。 */
    const val FORBIDDEN = 302
    const val METHOD_NOT_ALLOWED = 405
    const val SERVER_ERROR = 500

    /**
     * 客户端本地错误，**不是服务端返回的码**。
     *
     * 用于缺参数、时间格式不对、公钥解析失败等本地校验，让调用方可以用同一套
     * `catch (LibicException)` 处理，不必再区分 `IllegalArgumentException`。
     */
    const val LOCAL = -1

    fun messageOf(code: Int): String = when (code) {
        OK -> "成功"
        PARAMETER -> "请求参数缺失"
        PARAMETER_INVALID -> "请求参数错误"
        UNAUTHORIZED -> "用户未登录，请重新登录"
        AUTH_FAILED -> "认证失败（验证码错误或账号密码不正确）"
        FORBIDDEN -> "权限不足"
        METHOD_NOT_ALLOWED -> "请求方法不允许"
        SERVER_ERROR -> "系统繁忙，请稍后重试"
        else -> "服务返回 $code"
    }
}

/**
 * libic 业务失败（HTTP 恒 200，业务状态只看 `code`）。
 *
 * 所有对外 suspend 方法都只抛这一种业务异常：服务端 `code != 0` 时原样带上 `code` 与中文
 * `message`；本地校验失败用 [LibicCode.LOCAL]。网络层失败仍是 `IOException`。
 *
 * - [needReauth]：`300` 未登录 / `301` 认证失败，调用方应回登录页；
 * - [rateLimited]：`code=1` 且 message 含「频繁」，等 ≥2.5s 再试；
 * - [forbidden]：`302` 角色不足，不要重试。
 */
class LibicException(
    val code: Int,
    message: String,
    val needReauth: Boolean = code == LibicCode.UNAUTHORIZED || code == LibicCode.AUTH_FAILED,
) : Exception(message.ifBlank { LibicCode.messageOf(code) }) {

    /** 服务端限流：实测请求间隔 ≥2.5s 才稳定（API.md §2.2.1），稍后重试即可。 */
    val rateLimited: Boolean
        get() = code == LibicCode.PARAMETER &&
            (message.orEmpty().contains("频繁") || message.orEmpty().contains("稍后重试"))

    /** 角色/权限不足（`302 权限不足`），重试没有意义。 */
    val forbidden: Boolean
        get() = code == LibicCode.FORBIDDEN

    /** 本地校验失败（[LibicCode.LOCAL]），与服务端无关。 */
    val local: Boolean
        get() = code == LibicCode.LOCAL
}
