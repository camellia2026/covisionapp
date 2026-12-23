package cn.edu.sicnu.scnujw.core.wsl

import org.json.JSONObject

/**
 * 微生活前端的「登录」等价于同源页面里的 5 个 localStorage key。
 *
 * 注入必须发生在 `saas-wap.sicnu.edu.cn` 这个 origin 的文档里——localStorage 按 origin 隔离，
 * 在别的页面上写等于没写。脚本保持幂等：重复执行只是覆盖同样的值。
 */
object WslInjector {
    const val HOME_HOST = "saas-wap.sicnu.edu.cn"
    const val HOME_URL = "https://$HOME_HOST/"

    /**
     * 微信内置浏览器 UA。服务端不校验 UA（实测纯 curl 调 API 全部 200），
     * 前端只用它判断「该走哪个端的分支」，所以带上 MicroMessenger 即可；
     * 其余片段（XWEB/MMWEBSDK）按真实微信补齐，避免后续前端做更细的嗅探。
     */
    const val WECHAT_UA =
        "Mozilla/5.0 (Linux; Android 14; PKG110 Build/UKQ1.230924.001; wv) " +
            "AppleWebKit/537.36 (KHTML, like Gecko) Version/4.0 Chrome/122.0.0.0 Mobile Safari/537.36 " +
            "XWEB/12200911 MMWEBSDK/20240301 MicroMessenger/8.0.72.2880(0x2800483F) " +
            "WeChat/arm64 Weixin NetType/WIFI Language/zh_CN ABI/arm64"

    /**
     * 生成写入脚本。所有值都经 [JSONObject.quote] 转义——`userInfo` 本身是一段 JSON 字符串，
     * 里面全是引号，直接字符串拼接必炸。
     *
     * @return 同步执行、返回 `'ok'` 或 `'err:...'` 的 IIFE
     */
    fun script(session: WslSession): String = buildString {
        append("(function(){try{")
        append("localStorage.setItem('tenantCode',").append(JSONObject.quote(session.tenantCode)).append(");")
        append("localStorage.setItem('userCode',").append(JSONObject.quote(session.userCode)).append(");")
        append("localStorage.setItem('userInfo',").append(JSONObject.quote(session.userInfo)).append(");")
        append("localStorage.setItem('account_type',").append(JSONObject.quote(session.accountType)).append(");")
        append("localStorage.setItem('ding',").append(JSONObject.quote(session.ding)).append(");")
        append("return 'ok';")
        append("}catch(e){return 'err:'+(e&&e.message?e.message:String(e));}})()")
    }
}
