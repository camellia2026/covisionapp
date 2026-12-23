package cn.edu.sicnu.scnujw.core.stats

import android.content.Context
import android.util.Log
import cn.edu.sicnu.scnujw.BuildConfig
import cn.edu.sicnu.scnujw.core.diag.Diag
import cn.edu.sicnu.scnujw.core.identity.DeviceIdentity
import cn.edu.sicnu.scnujw.core.telemetry.DeviceEnvelope
import cn.edu.sicnu.scnujw.core.telemetry.DeviceSnapshot
import cn.edu.sicnu.scnujw.core.telemetry.EndpointHealth
import cn.edu.sicnu.scnujw.core.telemetry.StatsPolicy
import cn.edu.sicnu.scnujw.core.telemetry.TelemetryHttp
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch
import org.json.JSONObject
import java.time.LocalDate
import java.time.ZoneOffset

/**
 * 使用统计上报（每设备每天最多一次；版本变化当天再补一次）。
 *
 * ## 只上传什么（改这段之前先读完）
 * 上传字段**只有**：学号前 4 位（年级前缀）+ 随机生成的匿名设备/账号标识 + 应用与系统版本 +
 * 厂商/机型/语言。见 [buildPayload]；公共字段由 `DeviceEnvelope` 统一维护。
 *
 * **绝不上传**：完整学号、姓名、成绩、课表、Cookie/票据、任何页面内容、IMEI/序列号/广告 ID。
 * 完整学号在本机只用于缓存归属（`ScoreCache.profileCode`），本文件只对它调用 `take(4)`，
 * 不写入日志、不落盘、不进上报体。
 *
 * ## 每设备每天一次，版本变化再补一次
 * 目的有两个：各年级使用人数分布，以及**当前版本分布**（每次上报带最新 `versionCode`）。
 * 同一设备同一 UTC 日期、同一版本只成功上报一次：成功后 prefs 记 `last_report_day` 与
 * `last_report_version`，当天同版本再次登录直接返回；**版本变化（刚更新）当天会额外补报一次**，
 * 之后恢复每日一次。失败不写标记，当天还能重试；跨天自动再报一次。
 * 频率上限是每天 1 次 + 每次版本变化 1 次，不是每次启动/每次刷新页面。
 *
 * ## 为什么快照不排队
 * 统计是「当天状态快照」而不是事件流：补发昨天的快照会污染当天的设备/版本分布。
 * 所以本文件**不使用** `PendingQueue`，失败只写本地 Diag，等下一次触发（登录/启动/网络恢复）
 * 重新判断是否到期；重发由「未写成功标记」自然实现。
 *
 * ## 关于「同账号多设备只算一次」
 * 这条**在只上传前 4 位的前提下做不到**，服务端只能按（设备, 账号标识）去重：
 * 同一台设备上同一账号重复上报只更新一行；换设备会算成两台设备。
 * 想跨设备合并就必须让服务端拿到可关联账号的标识，而学号只有 10 位、可枚举，
 * 任何哈希都能被穷举还原——所以本实现**不**做“把学号哈希后上传”这种假匿名。
 * 统计口径因此在服务端是「设备数」而不是「学生数」，摘要接口里也如实标成 devices。
 *
 * ## 加密
 * - 传输：HTTPS（复用更新站点的 8443 端口，nginx `/v1/stats`）。明文 HTTP 一律不发。
 * - 本地：设备标识/账号标识用 Android Keystore AES-GCM 加密后存 SharedPreferences。
 * - 服务端：落库前把两个标识换成 `HMAC-SHA256(服务端 pepper)`，数据库里没有原始标识。
 * - 不做客户端“应用层 AES”：客户端会开源，内嵌密钥等于公开，只会制造安全错觉。
 *
 * ## 口径（2026-11-09 用户决定）
 * 不提供开关：每台设备每天最多上报一次（学号前四位 + 匿名设备号 + 当前版本）；
 * 当天版本发生变化（刚更新）时额外补报一次，之后当天不再记录。
 */
object StatsReporter {
    private const val TAG = "Stats"
    private const val PREFS = "scnu_stats"
    /** 最近一次成功上报的 UTC 日期（yyyy-MM-dd）与当时版本；同一天且同版本不再上报 */
    private const val KEY_LAST_DAY = "last_report_day"
    private const val KEY_LAST_VERSION = "last_report_version"
    /** 最近一次确认过的学号前缀（只存 4 位）；启动时没重新登录也能补报版本变化 */
    private const val KEY_LAST_PREFIX = "last_prefix4"
    private val USER_AGENT = "CoVision-Stats/${BuildConfig.VERSION_NAME}"

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)

    /**
     * 设备级单飞闸门（固定 key [INFLIGHT_KEY]）。
     *
     * 为什么需要：`onAccountSeen` 在一次登录里会被调用多次（缓存回填 + 在线拉取 + 学工身份刷新），
     * 而 `last_report_day` 标记是「发送成功后才写」，多个协程同时读到未标记就会一起发出去
     * （2026-10-28 真机实测：一次登录上报 3 次，服务端 reports 2→5）。
     *
     * key 固定为 `device` 而不是按学号前缀拆分：同一设备只需要一条在飞的请求，
     * 不同前缀也共享同一个「每天一次」标记；按前缀拆反而会让不同前缀并发各发一条。
     */
    private const val INFLIGHT_KEY = "device"
    private val inflight = java.util.concurrent.ConcurrentHashMap.newKeySet<String>()

    /** 公开构建不配置 STATS_ENDPOINT：功能代码在，但不会发出任何请求 */
    fun isConfigured(): Boolean = StatsEndpoints.stats().isNotEmpty()

    /**
     * 账号身份确认时调用（`ScoreCache.onAccountKnown` 是唯一入口，
     * 登录成功、换票回填、学生卡加载都会经过它）。
     *
     * 这里只取 `take(4)`；`studentCode` 的其余部分不会离开这个函数。
     * 同一设备同一 UTC 日期、同一版本只成功上报一次；版本变化当天会再报一次。
     */
    fun onAccountSeen(ctx: Context, studentCode: String) {
        val app = ctx.applicationContext
        if (!isConfigured()) return
        val prefix = studentCode.trim().take(4)
        // 只接受 4 位数字（学号前缀）；否则直接放弃，不做任何兜底上传
        if (prefix.length != 4 || prefix.any { it !in '0'..'9' }) return
        // 先记住前缀：下次启动即使没重新登录，也能靠 onAppStart 补报版本变化
        app.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
            .edit()
            .putString(KEY_LAST_PREFIX, prefix)
            .apply()

        scope.launch { reportIfDue(app, prefix) }
    }

    /**
     * 进程启动时调用：用上次记住的 4 位前缀补报一次。
     *
     * 解决「用户装了新版本但当天没重新登录 → 统计看不到新版本」：
     * 只要这台设备曾经登录过，启动就会检查「日期或版本是否变了」，变了才发请求。
     *
     * @param fallbackPrefix 调用方从本机缓存的学号现算的 4 位前缀（只传 4 位）；
     *   用于刚升级后的第一次启动——prefs 里还没记住前缀时也能补报。
     */
    fun onAppStart(ctx: Context, fallbackPrefix: String? = null) {
        val app = ctx.applicationContext
        if (!isConfigured()) return
        val stored = app.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
            .getString(KEY_LAST_PREFIX, null)
        val prefix = sequenceOf(fallbackPrefix, stored)
            .filterNotNull()
            .map { it.trim().take(4) }
            .firstOrNull { it.length == 4 && it.all { ch -> ch in '0'..'9' } }
            ?: return
        scope.launch { reportIfDue(app, prefix) }
    }

    /**
     * 真正决定要不要发：同一天 + 同版本才跳过（见 [StatsPolicy]）。
     * 版本变化（例如刚更新到新版本）会在当天额外补报一次，之后恢复每日一次。
     */
    private fun reportIfDue(app: Context, prefix: String) {
        // 进程内先抢占：同一次登录里并发的多次 onAccountKnown 只允许一个真的发出去
        if (!inflight.add(INFLIGHT_KEY)) return
        try {
            runCatching {
                val prefs = app.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
                // 与 device_days 的日粒度一致：用 UTC 日期，避免时区来回切换多报
                val today = LocalDate.now(ZoneOffset.UTC).toString()
                val version = BuildConfig.VERSION_CODE
                val lastDay = prefs.getString(KEY_LAST_DAY, null)
                val lastVersion = prefs.getInt(KEY_LAST_VERSION, 0)
                if (!StatsPolicy.shouldReportStats(lastDay, lastVersion, today, version)) {
                    return@runCatching
                }
                val urls = StatsEndpoints.stats()
                if (urls.isEmpty()) return@runCatching

                val device = DeviceEnvelope.capture(app)
                val accountRef = DeviceIdentity.getOrCreate(app, "account_$prefix")
                val body = buildPayload(prefix, accountRef, device).toByteArray(Charsets.UTF_8)
                val outcome = TelemetryHttp.post(
                    endpoints = urls,
                    body = body,
                    preferredBase = EndpointHealth.preferred(app),
                    userAgent = USER_AGENT,
                )
                if (outcome.result == TelemetryHttp.PostResult.OK) {
                    EndpointHealth.markGood(app, outcome.base)
                    prefs.edit()
                        .putString(KEY_LAST_DAY, today)
                        .putInt(KEY_LAST_VERSION, version)
                        .putString(KEY_LAST_PREFIX, prefix)
                        .apply()
                } else {
                    Diag.recordEvent(
                        "stats",
                        "上报未成功（${outcome.result.name}）：" +
                            outcome.detail.ifBlank { "HTTP ${outcome.lastStatus}" },
                        repeatKey = "stats-fail",
                    )
                }
            }.onFailure {
                Log.d(TAG, "统计上报未完成: ${it.javaClass.simpleName}: ${it.message}")
                Diag.recordEvent(
                    "stats",
                    "上报异常：${it.javaClass.simpleName}",
                    repeatKey = "stats-fail",
                )
            }
        } finally {
            inflight.remove(INFLIGHT_KEY)
        }
    }

    /**
     * 上报体：字段即白名单，新增字段前先确认它不含任何个人身份信息。
     * 公共字段来自 [DeviceSnapshot]；这里只追加 4 位前缀与匿名账号标识。
     */
    internal fun buildPayload(
        prefix4: String,
        accountRef: String,
        device: DeviceSnapshot,
    ): String {
        val json = JSONObject()
        device.writeTo(json)
        return json
            .put("prefix4", prefix4)
            .put("accountRef", accountRef)
            .toString()
    }
}
