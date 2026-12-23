package cn.edu.sicnu.scnujw.core.update

import android.content.Context
import android.content.Intent
import android.content.pm.PackageInfo
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Build
import android.provider.Settings
import android.util.Log
import androidx.core.content.FileProvider
import cn.edu.sicnu.scnujw.BuildConfig
import cn.edu.sicnu.scnujw.core.cloud.CloudSessionStore
import cn.edu.sicnu.scnujw.core.net.NetFailure
import cn.edu.sicnu.scnujw.core.net.classifyNetworkFailure
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.withContext
import okhttp3.OkHttpClient
import okhttp3.Protocol
import okhttp3.Request
import java.io.File
import java.io.FileOutputStream
import java.io.IOException
import java.security.MessageDigest
import java.util.concurrent.TimeUnit

/** 一次检查的结果。自动检查只关心 [Available]，手动检查要把三种「没有新版本」分开说 */
sealed interface UpdateCheck {
    data class Available(
        val info: UpdateInfo,
        /** 这次更新有多强（2.2.18 起多一档 SILENT：patch 级不主动提醒）。 */
        val severity: UpdateSeverity,
        /** 命中的清单通道：primary / github / backupN（只用于埋点与排障） */
        val channel: String = "",
        val elapsedMs: Long = 0L,
    ) : UpdateCheck {
        /** 兼容旧读法：弹窗是否不可关闭。 */
        val force: Boolean get() = severity == UpdateSeverity.REQUIRED
    }

    data object UpToDate : UpdateCheck

    /** 构建时没配 `updateManifestUrl`（未部署更新服务器，功能整体关闭） */
    data object Disabled : UpdateCheck

    data class Failed(
        val cause: Throwable,
        val channel: String = "",
        val elapsedMs: Long = 0L,
    ) : UpdateCheck
}

/** 更新链路的可展示错误（文案直接写进弹窗正文，技术细节只进 logcat） */
open class UpdateException(message: String, cause: Throwable? = null) : Exception(message, cause)

/** 清单/APK 请求返回了非 2xx：保留状态码，埋点里能区分 404（地址错）与 5xx（源站故障）。 */
private class UpdateHttpException(
    val code: Int,
    message: String = "请求失败（HTTP $code）",
) : UpdateException(message)

/** 下载完成但摘要/包名/签名校验失败：换镜像可能有用，按可重试处理。 */
private class UpdateVerifyException(message: String) : UpdateException(message)

/** 一次成功的清单拉取。 */
private data class ManifestHit(
    val info: UpdateInfo,
    val channel: String,
    val elapsedMs: Long,
)

/** 一次多通道扫描的结果：发现新版 / 至少一个通道可用（已是最新）/ 全部失败。 */
private data class ScanResult(
    val update: ManifestHit?,
    val firstOk: ManifestHit?,
    val failure: ManifestFailure?,
)

/** 全部通道/全部重试都失败；`detail` 只进埋点，`message` 是给用户看的。 */
private class ManifestFailure(
    val detail: String,
    val channel: String,
    val elapsedMs: Long,
    val httpStatus: Int,
    cause: Throwable?,
) : UpdateException("无法获取更新清单，请稍后重试。", cause)

/**
 * 应用内更新：拉清单 → 比对版本 → 下载 → 校验 → 交给系统安装器。
 *
 * 安全边界（为什么敢从第三方主机下 APK）：
 *  - 下载后校验「包名 + versionCode + 签名证书与已安装应用完全一致」，
 *    签名不一致直接拒绝——清单或传输被篡改也装不上别人的包；
 *  - 从不静默安装：始终调用系统安装界面，用户自己点「安装」；
 *  - 使用**独立 OkHttpClient（无 CookieJar）**：教务 Cookie / CASTGC 绝不会随请求发到更新主机；
 *  - 清单请求 `no-cache`，不落 HTTP 缓存，避免读到过期版本号。
 *
 * 刷新节流：**没有跨启动的持久化节流**。自动检查只在每次进程启动后跑一次；
 * 手动检查随时可点，既不读也不写检查时间戳。
 */
object UpdateManager {
    private const val TAG = "Update"
    /** 下载缓存目录（cacheDir/updates）；不保存任何检查时间戳。 */
    private const val DIR = "updates"
    private const val MAX_APK_BYTES = 200L * 1024 * 1024
    /** 断点续传的重试次数与间隔：国际线路慢且易被 RST，保留已下载字节继续 */
    private const val MAX_ATTEMPTS = 5
    private const val RETRY_DELAY_MS = 1_500L

    // 2.2 起这里写死 `true`（「检测到新版本即强制」），2.2.13 拆掉改成按 major 分级。
    // 见 UpdatePolicy：major 变了才强锁，minor/patch 只是提醒、可以忽略。
    // 清单里的 force / minSupportedVersionCode 变成兜底手段（紧急强推某个补丁版时用）。

    private val client: OkHttpClient by lazy {
        OkHttpClient.Builder()
            .connectTimeout(8, TimeUnit.SECONDS)
            .readTimeout(30, TimeUnit.SECONDS)
            .build()
    }

    /**
     * 第二次尝试：**绕过系统代理**（校园网/零信任客户端可能设置 HTTP 代理）
     * 并强制 HTTP/1.1（部分网关会破坏 HTTP/2）。
     */
    private val clientDirect: OkHttpClient by lazy {
        client.newBuilder()
            .proxy(java.net.Proxy.NO_PROXY)
            .protocols(listOf(Protocol.HTTP_1_1))
            .build()
    }

    fun localVersionCode(): Long = BuildConfig.VERSION_CODE.toLong()

    fun localVersionName(): String = BuildConfig.VERSION_NAME

    /** App 是否被允许安装未知来源应用（Android 8+ 每个应用单独授权） */
    fun canInstallPackages(ctx: Context): Boolean = runCatching {
        ctx.packageManager.canRequestPackageInstalls()
    }.getOrDefault(false)

    fun openInstallPermissionSettings(ctx: Context) {
        val app = ctx.applicationContext
        val ok = runCatching {
            app.startActivity(
                Intent(
                    Settings.ACTION_MANAGE_UNKNOWN_APP_SOURCES,
                    Uri.parse("package:${app.packageName}"),
                ).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK),
            )
        }.isSuccess
        if (!ok) {
            runCatching {
                app.startActivity(
                    Intent(Settings.ACTION_MANAGE_APPLICATIONS_SETTINGS)
                        .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK),
                )
            }
        }
    }

    /**
     * 清单地址列表（逗号分隔，按顺序尝试）。
     *
     * - 自用构建：CloudBase 清单 → Azure → Gitee；
     * - 公开构建可以只配 CloudBase/GitHub，不含自建地址；
     * - 发现新版立即返回；无新版继续查下一通道，全部失败才报错。
     * 注意：客户端能连上的地址必然在包里可被找到，这里只做可用性回退，不做地址隐藏。
     */
    internal fun manifestUrls(): List<String> =
        BuildConfig.UPDATE_MANIFEST_URL.split(',')
            .map { it.trim() }
            .filter { it.startsWith("https://") || it.startsWith("http://") }
            .distinct()

    /**
     * 灰测端点（2.2.19）。
     *
     * `GET <cloud>/api/update/latest` 需要登录态，服务端按 `role / alpha_channel`
     * 决定回哪份清单。它**排在最前面**：灰测用户应该先拿到灰测版；
     * 不是灰测的用户服务端也会回普通清单，行为与静态清单一致。
     *
     * 未登录时完全不返回 —— 未登录设备的行为一个字不变（当前也不带身份查更新）。
     * 这与「更新请求不携带任何教务凭据」那条边界不冲突：这里带的是**云账号** token，
     * 而 UpdateManager 的 OkHttpClient 仍然没有 CookieJar（教务 Cookie 不会外发）。
     */
    internal fun grayManifestUrl(ctx: android.content.Context): String? {
        val base = BuildConfig.CLOUD_BASE_URL.trim()
        if (base.isEmpty()) return null
        val session = runCatching { CloudSessionStore.load(ctx).session }.getOrNull() ?: return null
        if (session.token.isBlank()) return null
        return base.trimEnd('/') + "/api/update/latest"
    }

    /** 给清单/通知 URL 加时间戳，穿透 CloudBase/Gitee 的 CDN 旧缓存。 */
    internal fun withNonce(url: String): String {
        val sep = if (url.contains('?')) '&' else '?'
        return "$url${sep}t=${System.currentTimeMillis()}"
    }

    /**
     * 检查更新：**每次调用都真正请求一次清单**，没有跨启动的节流。
     *
     * 2026-11-09 起三通道：CloudBase → Azure → Gitee。
     *  - 任一通道发现 `versionCode > 本机` → 立即返回（成功早退）；
     *  - 某通道成功但「已是最新」→ 继续查下一通道，避免 CloudBase CDN 旧清单漏掉
     *    Azure/Gitee 的新版；
     *  - 全部通道都不可用/格式错误才失败，不在第一个失败处退出。
     */
    suspend fun check(ctx: Context): UpdateCheck {
        // 灰测端点排在最前（2.2.19）：有云会话时先问服务端「我该读哪份清单」。
        // 无会话 → 与今天完全一样，只查静态清单。
        //
        // 这两句必须在 IO 线程（2.2.20）：`grayManifestUrl` 与日志里那句各叫一次
        // `CloudSessionStore.load`，而它要走 Keystore 的 AES/GCM **解密** —— 两次。
        // `check()` 的调用点全在 `viewModelScope`/`rememberCoroutineScope`（主线程），
        // 而这里以前只有下面的 `scanManifests` 包了 `withContext`。
        val (gray, token) = withContext(Dispatchers.IO) {
            val g = grayManifestUrl(ctx)
            val t = if (g != null) {
                runCatching { CloudSessionStore.load(ctx).token }.getOrNull().orEmpty()
            } else {
                ""
            }
            g to t
        }
        val urls = listOfNotNull(gray) + manifestUrls()
        if (urls.isEmpty()) return UpdateCheck.Disabled
        return try {
            val scan = withContext(Dispatchers.IO) { scanManifests(urls, token) }
            val hit = scan.update
            if (hit != null) {
                UpdateTelemetry.report(
                    ctx,
                    "check_ok",
                    targetVersion = hit.info.versionName,
                    channel = hit.channel,
                    elapsedMs = hit.elapsedMs,
                )
                // 按 major/minor/patch 三级（UpdatePolicy）。
                // major 变 → 强制；minor 变 → 提醒；只有 patch 变 → SILENT（启动不打扰）。
                // 清单的 force / minSupportedVersionCode 仍是兜底（紧急强推补丁版时用）。
                val severity = UpdatePolicy.severityOf(
                    currentCode = localVersionCode(),
                    targetCode = hit.info.versionCode,
                    manifestForce = hit.info.force,
                    minSupported = hit.info.minSupportedVersionCode,
                )
                val force = severity == UpdateSeverity.REQUIRED
                UpdateTelemetry.report(
                    ctx,
                    "update_available",
                    targetVersion = hit.info.versionName,
                    channel = hit.channel,
                    elapsedMs = hit.elapsedMs,
                    force = force,
                )
                UpdateCheck.Available(hit.info, severity, hit.channel, hit.elapsedMs)
            } else {
                val ok = scan.firstOk
                    ?: throw (scan.failure ?: ManifestFailure(
                        detail = "no manifest",
                        channel = "",
                        elapsedMs = 0L,
                        httpStatus = 0,
                        cause = null,
                    ))
                UpdateTelemetry.report(
                    ctx,
                    "check_ok",
                    targetVersion = ok.info.versionName,
                    channel = ok.channel,
                    elapsedMs = ok.elapsedMs,
                )
                UpdateCheck.UpToDate
            }
        } catch (e: CancellationException) {
            throw e   // 页面离开/进程退出导致的取消，不是更新失败，不能上报
        } catch (e: ManifestFailure) {
            Log.w(TAG, "检查更新失败: ${e.detail}")
            UpdateTelemetry.report(
                ctx,
                "check_fail",
                error = e,
                message = e.detail,
                channel = e.channel,
                elapsedMs = e.elapsedMs,
                httpStatus = e.httpStatus,
            )
            UpdateCheck.Failed(e, e.channel, e.elapsedMs)
        } catch (e: Exception) {
            Log.w(TAG, "检查更新失败: ${e.javaClass.simpleName}: ${e.message}")
            // 只把网络/更新异常计入 check_fail；协程生命周期异常（如 ForgottenCoroutineScope）不是网络问题
            if (e is IOException || e is UpdateException) {
                UpdateTelemetry.report(ctx, "check_fail", error = e)
            }
            UpdateCheck.Failed(e)
        }
    }

    /**
     * 按配置顺序扫描清单：第一个发现新版的通道立即返回；没有新版时继续下一个。
     * 第一轮用正常网络配置；仍有通道失败时，1.5s 后用直连/HTTP1.1 重试这些通道。
     *
     * 每轮都记录「通道 + 异常类名 + HTTP 状态」，全部失败时汇总成
     * [ManifestFailure.detail]（例如 `cloudbase/SocketTimeoutException,azure/HTTP(404)`）。
     */
    private fun scanManifests(urls: List<String>, token: String = ""): ScanResult {
        val startedAt = System.currentTimeMillis()
        val attempts = mutableListOf<String>()
        val valid = BooleanArray(urls.size)
        var firstOk: ManifestHit? = null
        var lastCause: Exception? = null
        var lastChannel = ""
        var lastStatus = 0

        for ((round, c) in listOf(client, clientDirect).withIndex()) {
            if (round > 0) {
                if (valid.all { it }) break
                Thread.sleep(RETRY_DELAY_MS)
            }
            for ((i, u) in urls.withIndex()) {
                if (valid[i]) continue
                val channel = channelOf(u, i)
                try {
                    val info = fetchManifest(u, c, token)
                    valid[i] = true
                    val hit = ManifestHit(
                        info,
                        channel,
                        System.currentTimeMillis() - startedAt,
                    )
                    if (firstOk == null) firstOk = hit
                    if (info.versionCode > localVersionCode()) {
                        return ScanResult(hit, firstOk, null)   // 发现新版：成功早退
                    }
                } catch (e: CancellationException) {
                    throw e
                } catch (e: Exception) {
                    lastCause = e
                    lastChannel = channel
                    lastStatus = (e as? UpdateHttpException)?.code ?: 0
                    val note = buildString {
                        append(channel)
                        append('/')
                        append(if (lastStatus > 0) "HTTP($lastStatus)" else e.javaClass.simpleName)
                    }
                    attempts += note
                    Log.w(TAG, "清单检查第 ${round + 1} 轮失败（${u.take(48)}…）: $note")
                }
            }
        }

        val failure = if (firstOk == null) {
            ManifestFailure(
                detail = attempts.joinToString(",").take(160),
                channel = lastChannel,
                elapsedMs = System.currentTimeMillis() - startedAt,
                httpStatus = lastStatus,
                cause = lastCause,
            )
        } else {
            null
        }
        return ScanResult(
            null,
            firstOk?.copy(elapsedMs = System.currentTimeMillis() - startedAt),
            failure,
        )
    }

    /** 清单通道名：CloudBase / Azure / Gitee / GitHub；未知 host 仍按位置 primary / backupN。 */
    internal fun channelOf(url: String, index: Int): String {
        val host = runCatching { java.net.URI(url).host.orEmpty() }.getOrDefault("")
        return when {
            host.contains("gitee", ignoreCase = true) -> "gitee"
            host.contains("github", ignoreCase = true) -> "github"
            host.contains("cloudbase", ignoreCase = true) ||
                host.contains("tcloudbaseapp.com", ignoreCase = true) ||
                host.contains("tcb.qcloud.la", ignoreCase = true) -> "cloudbase"
            host.contains("azure", ignoreCase = true) -> "azure"
            index == 0 -> "primary"
            else -> "backup$index"
        }
    }

    /** 只用于 logcat 的镜像标识（主机名），不进埋点。 */
    private fun mirrorName(url: String): String =
        runCatching { java.net.URI(url).host.orEmpty() }
            .getOrDefault("")
            .ifBlank { "mirror" }

    private fun fetchManifest(url: String, c: OkHttpClient, token: String = ""): UpdateInfo {
        val builder = Request.Builder()
            .url(withNonce(url))
            .header("Cache-Control", "no-cache, no-store")
            .header("Pragma", "no-cache")
            .header("Accept", "application/json")
        // 灰度端点要云账号 token；静态清单不带任何身份（那条边界不变）。
        // 401/403 由 scanManifests 当作普通通道失败处理 —— 灰测挂了不能挡住更新。
        if (token.isNotBlank() && url.contains("/api/update/latest")) {
            builder.header("Authorization", "Bearer $token")
        }
        val req = builder.build()
        c.newCall(req).execute().use { resp ->
            if (!resp.isSuccessful) throw UpdateHttpException(resp.code)
            val body = resp.body ?: throw UpdateException("清单响应为空")
            val length = body.contentLength()
            if (length > UpdateInfo.MAX_BYTES) throw UpdateException("清单异常")
            val bytes = body.bytes()
            if (bytes.size > UpdateInfo.MAX_BYTES) throw UpdateException("清单异常")
            return try {
                UpdateInfo.parse(bytes.toString(Charsets.UTF_8))
            } catch (e: Exception) {
                throw UpdateException("清单格式无法识别", e)
            }
        }
    }

    /**
     * 下载并校验安装包；返回的 File 已通过包名 / versionCode / 签名三重校验。
     *
     * 支持断点续传：中断后（国际线路跑十几 MB 常常被 RST）保留 `.part`，
     * 下一次用 `Range: bytes=N-` 从断点接着下，最多重试 [MAX_ATTEMPTS] 次。
     * 这就把「38 KB/s + 6 分钟单连接」从「一次抖动全废」变成可累积完成。
     *
     * 2026-11-08 起**不再取票**：直接用清单里的 `url` 下载。
     * 服务端票据端点保留给旧客户端兼容，但不再作为更新的前置条件；
     * 清单里的 `ticketUrl` 字段会被忽略（有票据也不会影响更新）。
     */
    suspend fun download(
        ctx: Context,
        info: UpdateInfo,
        onProgress: (Float) -> Unit = {},
    ): File = withContext(Dispatchers.IO) {
        val app = ctx.applicationContext
        val startedAt = System.currentTimeMillis()
        val dir = File(app.cacheDir, DIR).apply { mkdirs() }
        val target = File(dir, "covision-${info.versionCode}.apk")
        // 复用已下载的包时要连 sha256 一起核（2.2.17 修）。
        //
        // `verifyApk` 只看「大小 + 包名 + versionCode + 签名」，而**同一版本重新出包**时
        // 这四个都可以完全一样：2026-12-15 的 2.2.17 就是因为一个组合期崩溃重发过一次，
        // 新旧两版的 size 分毫不差（94582781）、versionCode 都是 20217、签名同一张证书。
        // 只用 `verifyApk` 判断的话，下过旧包的人会一直复用缓存里那份坏包，
        // 重新点一百次「检查更新」都拿不到修复版 —— 换了 URL 也没用。
        // 清单里本来就带 sha256，这里补上即可，不用额外请求。
        val expectedSha = info.sha256
        if (target.exists() &&
            verifyApk(app, target, info) == null &&
            (expectedSha.isNullOrBlank() || expectedSha == sha256Of(target))
        ) {
            onProgress(1f)
            UpdateTelemetry.report(
                app,
                "download_ok",
                info.versionName,
                message = "cached",
            )
            return@withContext target
        }

        // 只保留本次要装的包，旧版本残留顺手清掉
        dir.listFiles()?.forEach { if (it != target) it.delete() }

        UpdateTelemetry.report(app, "download_start", info.versionName)
        val tmp = File(dir, "covision-${info.versionCode}.part")
        val mirrors = info.downloadUrls
        var total = info.sizeBytes
        var attempt = 0
        while (true) {
            attempt++
            // 多个镜像轮流尝试：清单 url 优先，失败后换 urls 里的备用 https 镜像
            val url = mirrors[(attempt - 1) % mirrors.size]
            try {
                // 第一轮镜像全走系统网络配置；第二轮起改走直连（不走系统代理）+ HTTP/1.1
                val http = if ((attempt - 1) / mirrors.size == 0) client else clientDirect
                // 不再取票：直接下载清单 url（服务端已不要求票据）
                total = fetchInto(tmp, url, total, onProgress, http)
                if (total > 0L && tmp.length() != total) {
                    throw IOException("连接中断（${tmp.length()}/$total）")
                }
                if (tmp.length() == 0L) throw IOException("下载内容为空")
                val expected = info.sha256
                if (!expected.isNullOrBlank() && expected != sha256Of(tmp)) {
                    tmp.delete()
                    throw UpdateVerifyException("安装包校验失败（摘要不一致）")
                }
                val problem = verifyApk(app, tmp, info)
                if (problem != null) {
                    tmp.delete()
                    throw UpdateVerifyException(problem)
                }
                if (!tmp.renameTo(target)) throw UpdateException("安装包保存失败")
                onProgress(1f)
                UpdateTelemetry.report(
                    app,
                    "download_ok",
                    info.versionName,
                    elapsedMs = System.currentTimeMillis() - startedAt,
                )
                return@withContext target
            } catch (e: UpdateException) {
                // 单个镜像 4xx/5xx 或校验失败：还有镜像/次数就换下一个，别直接判死
                val retry = (e is UpdateHttpException || e is UpdateVerifyException) &&
                    attempt < MAX_ATTEMPTS && mirrors.size > 1
                if (retry) {
                    Log.w(TAG, "镜像失败（第 $attempt/$MAX_ATTEMPTS 次，${mirrorName(url)}）: ${e.message}")
                    delay(RETRY_DELAY_MS)
                    continue
                }
                UpdateTelemetry.report(
                    app,
                    "download_fail",
                    info.versionName,
                    error = e,
                    elapsedMs = System.currentTimeMillis() - startedAt,
                    httpStatus = (e as? UpdateHttpException)?.code ?: 0,
                )
                throw e                       // 协议/校验失败，重试解决不了
            } catch (e: IOException) {
                Log.w(
                    TAG,
                    "下载中断（第 $attempt/$MAX_ATTEMPTS 次，${mirrorName(url)}）: " +
                        "${e.javaClass.simpleName}: ${e.message}",
                )
                if (attempt >= MAX_ATTEMPTS) {
                    UpdateTelemetry.report(
                        app,
                        "download_fail",
                        info.versionName,
                        error = e,
                        elapsedMs = System.currentTimeMillis() - startedAt,
                    )
                    throw UpdateException(updateHint(e), e)
                }
                delay(RETRY_DELAY_MS)
            }
        }
        // while(true) 里每条路径都 return 或 throw，这行只为满足类型检查
        throw UpdateException("下载失败")
    }

    /** 单次请求：按已有字节数决定是否带 Range；返回文件总长度（未知时返回 0） */
    private fun fetchInto(
        tmp: File,
        url: String,
        knownTotal: Long,
        onProgress: (Float) -> Unit,
        http: OkHttpClient,
    ): Long {
        val have = if (tmp.isFile) tmp.length() else 0L
        val builder = Request.Builder().url(url)
        if (have > 0L && (knownTotal <= 0L || have < knownTotal)) {
            builder.header("Range", "bytes=$have-")
        }
        http.newCall(builder.build()).execute().use { resp ->
            if (resp.code == 416) return knownTotal      // 已经下完（长度未知的兜底）
            if (!resp.isSuccessful) {
                throw UpdateHttpException(resp.code, "下载失败（HTTP ${resp.code}）")
            }
            val partial = resp.code == 206
            val body = resp.body ?: throw UpdateException("下载响应为空")
            // 服务器忽略 Range 时会返回 200 + 整个文件：丢掉旧片段重来
            if (!partial && have > 0L) tmp.delete()
            val start = if (partial) have else 0L
            val total = when {
                partial -> totalFromContentRange(resp.header("Content-Range")) ?: knownTotal
                else -> body.contentLength().takeIf { it > 0L } ?: knownTotal
            }
            if (total > MAX_APK_BYTES) throw UpdateException("安装包体积异常")
            var read = start
            FileOutputStream(tmp, partial && start > 0L).use { out ->
                body.byteStream().use { input ->
                    val buf = ByteArray(64 * 1024)
                    while (true) {
                        val n = input.read(buf)
                        if (n < 0) break
                        out.write(buf, 0, n)
                        read += n
                        if (read > MAX_APK_BYTES) throw UpdateException("安装包体积异常")
                        if (total > 0L) onProgress((read.toFloat() / total).coerceIn(0f, 1f))
                    }
                }
            }
            return if (total > 0L) total else read
        }
    }

    /** `Content-Range: bytes 100-999/1000` → 1000；解析不了返回 null */
    private fun totalFromContentRange(header: String?): Long? =
        header?.substringAfterLast('/')?.trim()?.toLongOrNull()?.takeIf { it > 0L }

    private fun sha256Of(file: File): String {
        val digest = MessageDigest.getInstance("SHA-256")
        file.inputStream().use { input ->
            val buf = ByteArray(64 * 1024)
            while (true) {
                val n = input.read(buf)
                if (n < 0) break
                digest.update(buf, 0, n)
            }
        }
        return digest.digest().toHex()
    }

    /** 调系统安装界面。必须走 FileProvider：cache 目录直接给 file:// 会被系统拒绝 */
    fun install(ctx: Context, file: File) {
        val app = ctx.applicationContext
        val uri = FileProvider.getUriForFile(app, "${app.packageName}.fileprovider", file)
        app.startActivity(
            Intent(Intent.ACTION_VIEW)
                .setDataAndType(uri, "application/vnd.android.package-archive")
                .addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_ACTIVITY_NEW_TASK),
        )
    }

    /** 返回 null 表示校验通过；否则是给用户看的失败原因 */
    private fun verifyApk(ctx: Context, file: File, info: UpdateInfo): String? {
        if (!file.isFile || file.length() == 0L) return "安装包不存在"
        if (info.sizeBytes > 0 && file.length() != info.sizeBytes) return "安装包大小与清单不一致"
        val pm = ctx.packageManager
        val flags = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
            PackageManager.GET_SIGNING_CERTIFICATES
        } else {
            @Suppress("DEPRECATION")
            PackageManager.GET_SIGNATURES
        }
        val archive = pm.getPackageArchiveInfo(file.absolutePath, flags) ?: return "安装包无法解析"
        if (archive.packageName != ctx.packageName) return "安装包不是本应用"
        if (versionCodeOf(archive) != info.versionCode) return "安装包版本与清单不一致"
        val archiveCerts = signerDigests(archive)
        val installedCerts = installedSignerDigests(pm, ctx.packageName)
        if (installedCerts.isEmpty() || archiveCerts != installedCerts) {
            return "安装包签名与本机应用不一致"
        }
        return null
    }

    @Suppress("DEPRECATION")
    private fun installedSignerDigests(pm: PackageManager, pkg: String): Set<String> {
        val flags = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
            PackageManager.GET_SIGNING_CERTIFICATES
        } else {
            PackageManager.GET_SIGNATURES
        }
        val info = runCatching { pm.getPackageInfo(pkg, flags) }.getOrNull() ?: return emptySet()
        return signerDigests(info)
    }

    @Suppress("DEPRECATION")
    private fun signerDigests(pi: PackageInfo): Set<String> {
        val sigs = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
            pi.signingInfo?.apkContentsSigners
        } else {
            pi.signatures
        }
        return sigs.orEmpty().mapTo(HashSet()) { it.toByteArray().sha256() }
    }

    @Suppress("DEPRECATION")
    private fun versionCodeOf(pi: PackageInfo): Long =
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) pi.longVersionCode
        else pi.versionCode.toLong()

    private fun ByteArray.sha256(): String =
        MessageDigest.getInstance("SHA-256").digest(this).toHex()

    private fun ByteArray.toHex(): String = buildString(size * 2) {
        for (b in this@toHex) {
            val v = b.toInt() and 0xFF
            append(HEX[v ushr 4])
            append(HEX[v and 0x0F])
        }
    }

    private const val HEX = "0123456789abcdef"
}

/** 更新链路的错误文案：与校园网无关，别复用「请连接校园网」那套 */
fun updateHint(e: Throwable): String {
    (e as? UpdateException)?.message?.let { return it }
    when (classifyNetworkFailure(e)) {
        NetFailure.NO_NETWORK -> return "设备当前没有可用网络。"
        NetFailure.NO_CAMPUS -> return "网络连接失败，请稍后重试。"
        NetFailure.UNKNOWN -> Unit
    }
    // UNKNOWN 里再细分：TLS 被拦截/系统时间错误 vs 连接被中间设备重置
    var t: Throwable? = e
    while (t != null) {
        when {
            t is javax.net.ssl.SSLException ->
                return "安全连接失败，请检查系统时间，或关闭代理/VPN 后重试。"
            t is java.io.EOFException || t is java.net.SocketException ->
                return "连接被中断，请切换网络后重试。"
            t.javaClass.simpleName.contains("StreamReset", ignoreCase = true) ->
                return "连接被中断，请切换网络后重试。"
        }
        t = t.cause
    }
    return "网络请求失败，请稍后重试。"
}
