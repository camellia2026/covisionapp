package cn.edu.sicnu.scnujw.core.wsl.vcard

import android.util.Log

import cn.edu.sicnu.scnujw.core.auth.CasTicketClient
import cn.edu.sicnu.scnujw.core.net.executeUpgrading
import cn.edu.sicnu.scnujw.core.auth.TicketResult
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import okhttp3.OkHttpClient
import okhttp3.Request
import java.io.IOException
import java.util.concurrent.TimeUnit

/** 门户「最近交易记录」的一行。日期 / 时间保留门户原样，展示格式由界面决定。 */
data class EpayTrade(
    /** `2026.11.10` */
    val date: String,
    /** `122012`（时分秒）；缺失时为空串。 */
    val time: String,
    val name: String,
    val amount: String,
)

/**
 * 一卡通门户（epay `一卡通服务平台`）只读接口：余额 + 最近交易记录。
 *
 * 登录走 App 已有的 CAS 票根（[CasTicketClient]），门户用 URL 重写带会话
 * （`/epay/...;jsessionid=…`），所以会话值只在内存里保存，不落盘。
 *
 * 页面是服务端渲染的 JSP，没有可用的 JSON 接口：
 *  - 余额：`/epay/index/persontop.jsp`（约 20ms）里的 `余额：6.72元`；
 *  - 最近交易：`/epay/myepay/index`（约 17–20s，门户内部要等卡系统）里的「最近交易记录」表；
 *  - `/epay/consume/query`（完整流水 + 日期筛选）实测 60s 后 504，暂不可用。
 *
 * 因此余额单独缓存 60 秒（首页卡可以安全地每次都问），交易记录缓存 5 分钟并由页面异步加载。
 */
object EpayPortalApi {
    private const val BASE = "https://epay.sicnu.edu.cn"
    private const val SERVICE = "$BASE/epay/j_spring_cas_security_check"
    private const val PATH_TOP = "/epay/index/persontop.jsp"
    private const val PATH_HOME = "/epay/myepay/index"

    /** 与浏览器接近的 UA：门户对非浏览器 UA 会走另一套分支。 */
    private const val UA =
        "Mozilla/5.0 (Linux; Android 14) AppleWebKit/537.36 (KHTML, like Gecko) " +
            "Chrome/120.0 Mobile Safari/537.36"

    private const val SESSION_TTL_MS = 15 * 60_000L
    private const val BALANCE_TTL_MS = 60_000L
    private const val TRADES_TTL_MS = 5 * 60_000L

    private val client: OkHttpClient by lazy {
        OkHttpClient.Builder()
            // 门户登录落地可能是 http://，自动跟随会在建连时被明文策略拦下；
            // 交给 executeUpgrading 逐跳升级（见 core/net/SicnuHttp.kt）。
            .followRedirects(false)
            .connectTimeout(10, TimeUnit.SECONDS)
            // myepay 页要等门户内部卡系统，实测 17–20s；给 45s 留余量。
            .readTimeout(45, TimeUnit.SECONDS)
            .writeTimeout(10, TimeUnit.SECONDS)
            .build()
    }

    /** 会话与缓存都只在进程内存；换账号 / 杀进程自动失效。 */
    private val lock = Mutex()

    @Volatile
    private var sessionId: String? = null

    @Volatile
    private var sessionAt: Long = 0L

    @Volatile
    private var balanceCache: Pair<String, Long>? = null

    @Volatile
    private var tradesCache: Pair<List<EpayTrade>, Long>? = null

    /**
     * 余额（元，门户口径）。60 秒内直接回缓存，所以首页卡每轮刷新只会偶尔打一次门户。
     * 会话不可用 / 页面拿不到时返回 null，由调用方回退微生活余额。
     */
    suspend fun balance(force: Boolean = false): String? {
        val cached = balanceCache
        if (!force && cached != null && System.currentTimeMillis() - cached.second < BALANCE_TTL_MS) {
            return cached.first
        }
        val html = fetch(PATH_TOP) ?: return cached?.first
        val value = parseBalance(html) ?: return cached?.first
        balanceCache = value to System.currentTimeMillis()
        return value
    }

    /**
     * 最近交易记录（门户「最近交易记录」表，最多 3 条）。首次约 17–20 秒；
     * 失败返回 null，调用方不要把「空列表」和「没读到」混为一谈。
     */
    suspend fun trades(force: Boolean = false): List<EpayTrade>? {
        val cached = tradesCache
        if (!force && cached != null && System.currentTimeMillis() - cached.second < TRADES_TTL_MS) {
            return cached.first
        }
        val html = fetch(PATH_HOME) ?: return cached?.first
        val list = parseTrades(html)
        tradesCache = list to System.currentTimeMillis()
        return list
    }

    /** 清空进程内会话与缓存（退出登录 / 换账号时调用）。 */
    @Synchronized
    fun clear() {
        sessionId = null
        sessionAt = 0L
        balanceCache = null
        tradesCache = null
    }

    private suspend fun fetch(path: String): String? =
        withContext(Dispatchers.IO) {
            try {
                val sid = ensureSession(force = false) ?: return@withContext null
                val first = get(path, sid)
                if (!first.finalPath.startsWith("/authserver/")) return@withContext first.body
                // 会话被门户踢回登录页：作废后重试一次。
                invalidateSession()
                val fresh = ensureSession(force = true) ?: return@withContext null
                val retry = get(path, fresh)
                if (retry.finalPath.startsWith("/authserver/")) null else retry.body
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                Log.w("EpayPortal", "fetch $path fail: ${e.javaClass.simpleName}: ${e.message?.substringBefore('?')}")
                null
            }
        }

    private suspend fun ensureSession(force: Boolean): String? = lock.withLock {
        val now = System.currentTimeMillis()
        val current = sessionId
        if (!force && current != null && now - sessionAt < SESSION_TTL_MS) return@withLock current

        withContext(Dispatchers.IO) {
            val ticket = CasTicketClient.requestTicket(SERVICE)
            if (ticket !is TicketResult.Ticket) return@withContext null
            try {
                client.executeUpgrading(
                    Request.Builder()
                        .url(ticket.location)
                        .header("User-Agent", UA)
                        .get()
                        .build()
                ).use { resp ->
                    if (!resp.isSuccessful) return@withContext null
                    // 门户把会话写进 URL（`/epay/;jsessionid=…`），页面上读出来供后续请求复用。
                    val id = SESSION_RE.find(resp.request.url.encodedPath)?.groupValues?.getOrNull(1)
                    sessionId = id
                    sessionAt = System.currentTimeMillis()
                    id
                }
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                Log.w("EpayPortal", "session fail: ${e.javaClass.simpleName}: ${e.message?.substringBefore('?')}")
                null
            }
        }
    }

    private fun invalidateSession() {
        sessionId = null
        sessionAt = 0L
    }

    private class Page(val body: String?, val finalPath: String)

    private fun get(path: String, sessionId: String?): Page {
        val url = BASE + path + (sessionId?.let { ";jsessionid=$it" } ?: "")
        client.newCall(
            Request.Builder()
                .url(url)
                .header("User-Agent", UA)
                .header("Referer", "$BASE/epay/")
                .get()
                .build()
        ).execute().use { resp ->
            val body = resp.body?.string().orEmpty()
            if (!resp.isSuccessful) throw IOException("HTTP ${resp.code}")
            return Page(body, resp.request.url.encodedPath)
        }
    }

    /** `余额：6.72元`（persontop 里只有账号那一处余额）。 */
    private fun parseBalance(html: String): String? = parseEpayBalance(html)

    /**
     * 「最近交易记录」表：只认带 `tradedetail` 的行（详情链接），一行一条。
     * 金额取该行最后一个 `&nbsp; 数字`（前面的是名称里的占位空格）。
     */
    private fun parseTrades(html: String): List<EpayTrade> = parseEpayTrades(html)

    private val SESSION_RE = Regex(";jsessionid=([^/?#;]+)")
}

/** 余额解析（纯函数，单测覆盖）：优先「账号 + 余额」同段，避免补助 / 实体卡余额先命中。 */
internal fun parseEpayBalance(html: String): String? {
    ACCOUNT_BALANCE_RE.find(html)?.groupValues?.getOrNull(1)?.let { return it }
    return BALANCE_RE.find(html)?.groupValues?.getOrNull(1)
}

/** 交易记录解析（纯函数，单测覆盖）：只认带详情链接的行，最多取 5 条。 */
internal fun parseEpayTrades(html: String): List<EpayTrade> {
    val start = html.indexOf("最近交易记录")
    if (start < 0) return emptyList()
    return ROW_RE.findAll(html.substring(start)).mapNotNull { match ->
        val row = match.groupValues[1]
        if (!row.contains("tradedetail")) return@mapNotNull null
        val date = DATE_RE.find(row)?.value ?: return@mapNotNull null
        val name = NAME_RE.find(row)?.groupValues?.getOrNull(1)?.trim().orEmpty()
        val amount = AMOUNT_RE.findAll(row).lastOrNull()?.groupValues?.getOrNull(1).orEmpty()
        if (name.isEmpty() || amount.isEmpty()) return@mapNotNull null
        EpayTrade(
            date = date,
            time = TIME_RE.find(row)?.groupValues?.getOrNull(1).orEmpty(),
            name = name,
            amount = amount,
        )
    }.take(5).toList()
}

private val ACCOUNT_BALANCE_RE =
    Regex("账号[：:]\\s*[0-9A-Za-z]+\\s*余额[：:]\\s*([0-9]+(?:\\.[0-9]+)?)\\s*元")
private val BALANCE_RE = Regex("余额[：:]\\s*([0-9]+(?:\\.[0-9]+)?)\\s*元")
private val ROW_RE = Regex("<tr>(.*?)</tr>", RegexOption.DOT_MATCHES_ALL)
private val DATE_RE = Regex("\\d{4}\\.\\d{2}\\.\\d{2}")
private val TIME_RE = Regex("class=\"span_2\">\\s*(\\d{6})\\s*<")
private val NAME_RE = Regex("class=\"span_1\">([^<]+)</a>")
private val AMOUNT_RE = Regex("&nbsp;\\s*([0-9]+(?:\\.[0-9]+)?)")
