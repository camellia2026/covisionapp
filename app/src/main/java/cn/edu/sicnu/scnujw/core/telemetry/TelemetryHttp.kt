package cn.edu.sicnu.scnujw.core.telemetry

import cn.edu.sicnu.scnujw.BuildConfig
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import java.io.IOException
import java.util.concurrent.TimeUnit

/**
 * 统一上报 HTTP：单例 OkHttp + 结果分类 + 多端点回退。
 *
 * 三个调用方（更新埋点 / 使用统计 / 诊断）共用同一套超时与分类，避免各自判断
 * 「5xx 该重试还是该丢」时口径不一致。**不带 CookieJar**：教务 Cookie 绝不会随上报请求发出。
 *
 * 结果分类：
 *  - 2xx → [PostResult.OK]
 *  - 408/425/429/5xx、IOException（超时、断网、连接重置）→ [PostResult.RETRY]
 *  - 其它 4xx/3xx、URL 非法等非 IO 异常 → [PostResult.DROP]
 *
 * 多端点：按配置顺序逐个尝试；[preferredBase] 命中的端点临时排到最前，
 * 避免上一次已经超时的中转每次都先等一轮。全部失败时有任一通道可重试就返回 RETRY，
 * 只有所有通道都明确拒绝才返回 DROP。
 */
object TelemetryHttp {
    enum class PostResult { OK, RETRY, DROP }

    /** 一次 [post] 的汇总：结果、成功端点 base、最后状态码/错误、逐端点摘要（只进 Diag，不进 UI）。 */
    data class PostOutcome(
        val result: PostResult,
        val base: String? = null,
        val lastStatus: Int = 0,
        val lastError: String = "",
        val detail: String = "",
    )

    private val client by lazy {
        OkHttpClient.Builder()
            .connectTimeout(6, TimeUnit.SECONDS)
            .writeTimeout(10, TimeUnit.SECONDS)
            .readTimeout(10, TimeUnit.SECONDS)
            .build()
    }

    /**
     * 状态码 / 异常 → 结果分类。纯函数，单测直接覆盖。
     *
     * 例外优先于状态码：调用方只在没拿到响应时传 exception，两者同时存在说明是异常路径。
     */
    fun classify(code: Int, exception: Throwable? = null): PostResult = when {
        exception is IOException -> PostResult.RETRY
        exception != null -> PostResult.DROP
        code in 200..299 -> PostResult.OK
        code == 408 || code == 425 || code == 429 || code in 500..599 -> PostResult.RETRY
        else -> PostResult.DROP
    }

    /**
     * 逐端点发送同一个 body。
     *
     * @param preferredBase 本次进程最近成功的 base（见 [EndpointHealth]），命中时排到最前。
     * @return 成功时 [PostOutcome.base] 是成功端点去掉 `/v1/...` 后的 base，供 [EndpointHealth] 记住。
     */
    fun post(
        endpoints: List<String>,
        body: ByteArray,
        preferredBase: String? = null,
        userAgent: String = "CoVision-Telemetry/${BuildConfig.VERSION_NAME}",
    ): PostOutcome {
        if (endpoints.isEmpty()) return PostOutcome(PostResult.DROP, detail = "未配置端点")
        val ordered = if (preferredBase.isNullOrBlank()) {
            endpoints
        } else {
            endpoints.sortedBy { if (it.startsWith(preferredBase)) 0 else 1 }
        }
        val notes = ArrayList<String>(ordered.size)
        var sawRetry = false
        var lastStatus = 0
        var lastError = ""
        for (url in ordered) {
            val one = postOne(url, body, userAgent)
            if (one.result == PostResult.OK) {
                return PostOutcome(
                    result = PostResult.OK,
                    base = baseOf(url),
                    lastStatus = one.status,
                    detail = notes.joinToString(","),
                )
            }
            if (one.result == PostResult.RETRY) sawRetry = true
            if (one.status > 0) lastStatus = one.status
            if (one.error.isNotBlank()) lastError = one.error
            val label = if (one.status > 0) "HTTP(${one.status})" else one.error.ifBlank { one.result.name }
            notes += "${labelOf(url)}/$label"
        }
        return PostOutcome(
            result = if (sawRetry) PostResult.RETRY else PostResult.DROP,
            lastStatus = lastStatus,
            lastError = lastError,
            detail = notes.joinToString(","),
        )
    }

    /** 单个端点的发送结果（内部用）。 */
    private data class One(val result: PostResult, val status: Int, val error: String)

    private fun postOne(url: String, body: ByteArray, userAgent: String): One {
        val req = try {
            Request.Builder()
                .url(url)
                .header("Content-Type", "application/json; charset=utf-8")
                .header("User-Agent", userAgent)
                .post(body.toRequestBody("application/json; charset=utf-8".toMediaType()))
                .build()
        } catch (e: Exception) {
            // 配置里写了非法 URL：明确拒绝，换端点也没用
            return One(PostResult.DROP, 0, e.javaClass.simpleName)
        }
        return try {
            client.newCall(req).execute().use { resp ->
                One(
                    result = classify(resp.code),
                    status = resp.code,
                    error = if (resp.isSuccessful) "" else "HTTP ${resp.code}",
                )
            }
        } catch (e: IOException) {
            One(PostResult.RETRY, 0, e.javaClass.simpleName)
        } catch (e: Exception) {
            One(PostResult.DROP, 0, e.javaClass.simpleName)
        }
    }

    /** `https://host:8443/v1/stats` → `https://host:8443`，与 StatsEndpoints 的 base 口径一致。 */
    private fun baseOf(url: String): String = url.substringBefore("/v1/").trimEnd('/')

    /** 只用于 Diag 摘要的端点标签；不写入上报体，也不影响选择顺序。 */
    private fun labelOf(url: String): String {
        val host = runCatching { java.net.URI(url).host.orEmpty() }.getOrDefault("")
        return when {
            host.contains("cloudbase", ignoreCase = true) ||
                host.contains("tcloudbaseapp", ignoreCase = true) ||
                host.contains("tcb.qcloud", ignoreCase = true) -> "cloudbase"
            host.contains("azure", ignoreCase = true) -> "azure"
            host.contains("gitee", ignoreCase = true) -> "gitee"
            host.contains("github", ignoreCase = true) -> "github"
            else -> "endpoint"
        }
    }
}
