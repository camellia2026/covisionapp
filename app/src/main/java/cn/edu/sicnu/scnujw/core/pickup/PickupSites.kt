package cn.edu.sicnu.scnujw.core.pickup

import android.content.Context
import android.content.Intent
import android.net.Uri

/**
 * 六家取件平台的官方入口与深链（2.2.2 起由「三家」扩到六家；本文件只放 URL/Intent，不放平台清单 ——
 * 平台清单与图标在 `ui/pickup/PickupCodeScreen.kt` 的 `PickupTab` 与 `PickupBrand`）。
 *
 * 只有京东的取件身份码有实测依据（2026-11-10 抓包，见工作区 `ScnuJw-research/jd_identity_api.md`）：
 * 页面 `convenient-h5.jd.com/identityCode?channel=xueshengjirukou`，只靠 `pt_key`+`pt_pin` 两个
 * Cookie 鉴权，码 20 分钟（1200 秒）有效。本页只做「用官方 H5 渲染」，不自己算码、不调私有接口。
 *
 * 淘宝/菜鸟与拼多多的入口为公开流传的官方页面/协议，可能随版本失效；首页品牌磁贴
 * 直接拉起对应 App，失败时由调用方回退到应用内页签，不假设深链一定被接住。
 */
object PickupSites {

    /** 京东快递学生专区 → 取件身份码（普通 H5，京东登录态即可）。 */
    const val JD_CODE_URL = "https://convenient-h5.jd.com/identityCode?channel=xueshengjirukou"

    /** 京东登录页：在应用内登一次，Cookie 留在 WebView 里，后续页面直接复用。 */
    const val JD_LOGIN_URL = "https://home.jd.com/"

    /**
     * 京东快递运单列表（H5，`我寄/我收/关注` 三个页签 + 快递状态筛选）。
     * `待自提` 就是到站待取件；默认落在 `我寄`，需要脚本切到 `我收`。
     */
    const val JD_LIST_URL = "https://kd.jd.com/express/scannedCopies?lang=zh-CN"

    /** 单票详情：官方页在这里显示「取件码：JD32100」与服务站名称/地址。 */
    fun jdDetailUrl(waybill: String): String =
        "https://kd.jd.com/express/orderDetail?type=2&deliveryId=" +
            Uri.encode(waybill) + "&isOpenGiftCard=0&lang=zh-CN"

    /** 菜鸟身份码官方页（HandyCode 实测；DOM 里 `#auth-code-id` 是条码图）。 */
    const val CAINIAO_IDENTITY_URL =
        "https://page.cainiao.com/cn-app-web/identity-code/index.html"

    /** 菜鸟/淘宝「待取包裹」官方页（校园驿站首页）。 */
    const val TAOBAO_PARCELS_URL =
        "https://pages-fast.m.taobao.com/wow/z/uniapp/1100333/last-mile-fe/m-end-school-tab/home"

    /** 菜鸟出库码的淘宝入口壳：只 `window.location.replace` 到菜鸟身份码页，本身不渲染码。 */
    const val CAINIAO_CODE_URL =
        "https://market.m.taobao.com/app/cn-yz/multi-activity/authCode.html?bizEntry=ALIPAY_GUOGUO"

    /**
     * 淘宝身份码（淘宝小程序 webview）。
     *
     * 与「快捷方式」APP 编辑页的 Uri Data 完全一致；快捷方式用
     * `com.taobao.taobao/com.taobao.browser.BrowserActivity` + ACTION_VIEW 打开。
     */
    const val TAOBAO_IDENTITY_URL =
        "https://pages-fast.m.taobao.com/wow/z/uniapp/1011717/last-mile-fe/end-collect-platform/identity-code"

    /** 淘宝身份码 SSR 变体；普通 WebView 若首屏只有加载壳，再试这个。 */
    const val TAOBAO_IDENTITY_SSR_URL = "$TAOBAO_IDENTITY_URL?x-ssr=true"

    /** 旧版淘宝身份码入口，1011717 不可用时兜底。 */
    const val TAOBAO_IDENTITY_LEGACY_URL =
        "https://pages-fast.m.taobao.com/wow/z/uniapp/1100410/last-mile-fe/m-end-identity-code/home"

    /** 淘宝小程序 1011717 的 manifest（不是页面；实际路由见 [TAOBAO_IDENTITY_URL]）。 */
    const val TAOBAO_CODE_URL = "https://pages-fast.m.taobao.com/wow/z/uniapp/1011717"

    /** 京东快递微信小程序 appid（抓包 UA 里的 `miniProgram/wx…`）。 */
    const val JD_MINI_APPID = "wx73247c7819d61796"

    /** 京东 App 打开 H5：京东自己的 webview 自带登录态，比浏览器干净。 */
    fun jdAppLink(url: String = JD_CODE_URL): String {
        val params = """{"category":"jump","des":"m","url":"$url"}"""
        return "openapp.jdmobile://virtual?params=" + Uri.encode(params)
    }

    /**
     * 拼多多取快递 → 扫码亮灯页（直接落在身份码 tab）。
     *
     * 拼多多虽然有官方网页入口 `m.pinduoduo.net/mdkd/package?tab=ID_CODE`，
     * 但在网页登录会顶掉 App 的登录态（同一账号两端互踢），所以本应用不做网页承载，
     * 只保留这条深链。
     */
    fun pinduoduoAppLink(): String =
        "pinduoduo://com.xunmeng.pinduoduo/mdkd/package?tab=ID_CODE"

    /** 淘宝 App 打开任意 H5（`tbopen` 官方协议，h5Url 必须是完整 http(s) 地址）。 */
    fun taobaoAppLink(url: String = CAINIAO_CODE_URL): String =
        "tbopen://m.taobao.com/tbopen/index.html?action=ali.open.nav&module=h5&bootImage=0&h5Url=" +
            Uri.encode(url)

    /**
     * 与快捷方式 APP 编辑页一致：淘宝 App 的 BrowserActivity 直接打开淘宝身份码。
     *
     * 这是普通 WebView 无法渲染淘宝小程序页时的兜底；不依赖 `tbopen` 的 H5 包装。
     */
    fun taobaoIdentityIntent(url: String = TAOBAO_IDENTITY_URL): Intent =
        Intent(Intent.ACTION_VIEW, Uri.parse(url)).apply {
            setClassName("com.taobao.taobao", "com.taobao.browser.BrowserActivity")
        }

    /** 先走精确 Intent，失败再走 `tbopen` / 系统浏览器；返回是否成功拉起。 */
    fun openTaobaoIdentity(ctx: Context): Boolean {
        val exact = runCatching {
            ctx.startActivity(
                taobaoIdentityIntent().addFlags(Intent.FLAG_ACTIVITY_NEW_TASK),
            )
            true
        }.getOrDefault(false)
        if (exact) return true
        if (openExternalUrl(ctx, taobaoAppLink(TAOBAO_IDENTITY_URL))) return true
        return openExternalUrl(ctx, TAOBAO_IDENTITY_URL)
    }

    /** 微信打开京东快递小程序首页（没有页面路径，只能落在首页）。 */
    fun jdMiniProgramLink(): String = "weixin://dl/business/?appid=$JD_MINI_APPID"

    /**
     * 顺丰官网运单列表（SPA，需登录）。
     *
     * 2026-11-13 真机探测：页面 200；登录态是 `.sf-express.com` 的 `loginUser` Cookie；
     * 运单数据走 `/sf-service-core-web/service/waybillList/getPaginatedWaybillList` 与
     * `/service/waybill/{no}`。官网「我的」只有个人信息/地址簿/优惠券，**没有身份码入口**：
     * 顺丰身份码只在微信「驿收发」小程序内，第三方 App 无法展示，只能引导跳转。
     */
    const val SF_LIST_URL = "https://www.sf-express.com/chn/sc/waybill/list"

    /** 顺丰网页登录页；页面内完成短信/账号登录，登录态留在 WebView。 */
    const val SF_LOGIN_URL = "https://www.sf-express.com/chn/sc/login"

    // ── 只有 App 的第三方商城（2.2.2）──
    //
    // 抖音商城与得物都**没有**公开的网页版取件身份码/取件码入口：驿站的码只在各自 App 里
    // 出。所以这两家与拼多多同一模式 —— 只给深链，页面里只有一张「打开 App」的卡片，
    // 不承载 WebView（网页登录还会顶掉 App 的登录态，同一账号两端互踢）。
    //
    // 深链格式取自各自官方「打开 App」协议；落地前真机实测，实测不通就只留官网回退。

    /** 抖音商城：扫一扫/取件入口（`snssdk1128` 是抖音 Android 的 scheme）。 */
    fun douyinAppLink(): String = "snssdk1128://"

    /** 得物（`dewu` scheme）。 */
    fun dewuAppLink(): String = "dewu://"

    /** 抖音官网（深链拉不起时的回退，浏览器打开即可，不承载在 App 内）。 */
    const val DOUYIN_HOME_URL = "https://www.douyin.com/"

    /** 得物官网（同上）。 */
    const val DEWU_HOME_URL = "https://www.dewu.com/"
}
