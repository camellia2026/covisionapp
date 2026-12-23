package cn.edu.sicnu.scnujw.core.wsl.auth

import android.Manifest
import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.content.pm.ServiceInfo
import android.os.Build
import android.os.Handler
import android.os.IBinder
import android.os.Looper
import android.util.Log
import androidx.core.app.NotificationCompat
import cn.edu.sicnu.scnujw.BuildConfig
import androidx.core.app.NotificationManagerCompat
import androidx.core.content.ContextCompat
import cn.edu.sicnu.scnujw.MainActivity
import cn.edu.sicnu.scnujw.core.auth.AccountIdentityStore
import cn.edu.sicnu.scnujw.core.wsl.WslSession
import cn.edu.sicnu.scnujw.core.wsl.WslSessionStore
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.runBlocking
import org.json.JSONObject
import java.util.UUID
import java.util.concurrent.Executors

/**
 * 微生活微信绑定的前台服务。
 *
 * ## 为什么必须由服务持有回调
 *
 * 用户去微信授权期间，App 处于后台；页面可能被回收，进程也可能被系统冻结或杀掉。
 * 以前回调 ServerSocket 和换码协程都挂在 Composable 上：
 * - 页面销毁 → `onDispose` 关端口，微信 302 回来连不上；
 * - 进程被冻结 → 收码后 UI 协程不跑，等回到前台 code 已过期。
 *
 * 现在服务在前台运行并持有回调端口；收到 code 后**在服务线程同步换 openid、加密落盘**，
 * 再更新 [WslBindBus] 与通知。页面只是观察者，来去都不影响绑定。
 *
 * 生命周期：
 * - 进入绑定页 → [start]；已有 pending 复用同一 host/port/token，链接不变；
 * - 收到 code → 成功/失败后自停；code 过期 → 自动生成新码继续等；
 * - 6 分钟无结果 → 超时自停并清理 pending；
 * - 用户显式返回 → [stop] 停止并清理。
 */
class WslBindService : Service() {

    private val handler = Handler(Looper.getMainLooper())
    private val worker = Executors.newSingleThreadExecutor()

    private var server: WslOAuthCallbackServer? = null
    private var pending: WslBindPending? = null

    /** 同一个 code 只换一次：手动提交与回调可能同时到达。 */
    private var exchanging = false

    /** 是否已经停掉前台通知；服务销毁时据此决定是否清理。 */
    private var terminalPosted = false

    override fun onCreate() {
        super.onCreate()
        ensureChannel()
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        // Android 要求 startForegroundService 后 5 秒内 startForeground。
        foreground("等待微信授权…")
        when (intent?.action) {
            ACTION_STOP -> {
                WslBindStateStore.clear(this)
                WslBindBus.reset()
                stopSelf()
                return START_NOT_STICKY
            }

            ACTION_SUBMIT_CODE -> {
                val code = intent.getStringExtra(EXTRA_CODE).orEmpty()
                if (code.isNotBlank()) {
                    foreground("正在校验微信授权…")
                    worker.execute { exchange(code, fromManual = true) }
                }
                return START_NOT_STICKY
            }

            else -> {
                begin(intent?.getBooleanExtra(EXTRA_FORCE_NEW, false) == true)
                return START_NOT_STICKY
            }
        }
    }

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onDestroy() {
        handler.removeCallbacksAndMessages(null)
        closeServer()
        worker.shutdownNow()
        if (!terminalPosted) {
            // 用户主动返回 / 系统销毁：移除等待通知并清掉 pending，避免下次误复用旧链接。
            if (Build.VERSION.SDK_INT >= 24) {
                stopForeground(STOP_FOREGROUND_REMOVE)
            } else {
                @Suppress("DEPRECATION")
                stopForeground(true)
            }
            WslBindStateStore.clear(this)
            if (WslBindBus.state.value.phase != WslBindBus.Phase.Success) WslBindBus.reset()
        }
        super.onDestroy()
    }

    // ── 等待与回调 ────────────────────────────────────────────────

    private fun begin(forceNew: Boolean) {
        if (exchanging) return
        if (!forceNew && server != null) {
            // 页面重建时重复 start：保持原链接，只刷新状态。
            pending?.let {
                WslBindBus.set(WslBindBus.State(WslBindBus.Phase.Waiting, authUrl = it.authUrl))
                scheduleTimeout()
            }
            return
        }
        closeServer()
        val saved = if (forceNew) null else WslBindStateStore.load(this)
        if (saved != null && !isStaleLoopback(saved) && resume(saved)) return
        if (saved != null) WslBindStateStore.clear(this)
        createNew(notice = null)
    }

    /**
     * 旧版本在 Android 16 上会把地址错误地退回 127.0.0.1；升级后如果已经能拿到
     * 局域网 IP，不能继续复用这个微信打不开的链接，直接重新生成。
     */
    private fun isStaleLoopback(saved: WslBindPending): Boolean {
        if (saved.host != "127.0.0.1") return false
        if (!WslLocalNetworkAccess.isGranted(this)) return false
        return !runCatching { WslLanAddress.firstSiteLocalIpv4() }.getOrNull().isNullOrBlank()
    }

    /** 复用进程被杀前已经发给微信的 host/port/token；端口被占则返回 false 重新生成。 */
    private fun resume(saved: WslBindPending): Boolean {
        val s = WslOAuthCallbackServer(saved.token) { code -> exchange(code, fromManual = false) }
        val port = runCatching { s.start(saved.host, saved.port) }.getOrElse {
            s.close()
            return false
        }
        if (port != saved.port) {
            // 没能拿回原端口，旧链接已经不可达，直接重新生成。
            s.close()
            return false
        }
        server = s
        pending = saved
        WslBindBus.set(WslBindBus.State(WslBindBus.Phase.Waiting, authUrl = saved.authUrl))
        foreground("等待微信授权（6 分钟内有效）")
        scheduleTimeout()
        return true
    }

    private fun createNew(notice: String?) {
        // 只有 targetSdk >= 37 且 Android 17+ 才需要 ACCESS_LOCAL_NETWORK。
        // target 36（当前）在 Android 17 有 INTERNET 隐式授权，Android 16 本地网络默认开放；
        // 在这些组合下检查该权限只会被判成 DENIED，把地址错误地退回 127.0.0.1。
        val localAllowed = WslLocalNetworkAccess.isGranted(this)
        if (BuildConfig.DEBUG) {
            Log.i(
                TAG,
                "本地网络 target=${applicationInfo.targetSdkVersion} sdk=${Build.VERSION.SDK_INT} " +
                    "allowed=$localAllowed",
            )
        }
        val preferredHost = if (localAllowed) {
            runCatching { WslLanAddress.firstSiteLocalIpv4() }.getOrNull() ?: "127.0.0.1"
        } else {
            "127.0.0.1"
        }
        val effectiveNotice = notice ?: if (!localAllowed) {
            "未允许本地网络，微信可能无法自动回调；可用「分享到微信」或手动粘贴 code。"
        } else {
            null
        }
        val token = UUID.randomUUID().toString().replace("-", "")
        val srv = WslOAuthCallbackServer(token) { code -> exchange(code, fromManual = false) }

        var host = preferredHost
        val port = runCatching { srv.start(host) }.getOrElse {
            // 局域网接口不可绑（VPN/热点切换）时退回回环；同机微信仍可打开。
            host = "127.0.0.1"
            runCatching { srv.start("127.0.0.1") }.getOrElse { error ->
                srv.close()
                fail("无法启动本机回调：${error.message ?: error.javaClass.simpleName}")
                return
            }
        }

        val front = "http://$host:$port/wsl/cb/$token"
        val p = WslBindPending(
            token = token,
            host = host,
            port = port,
            authUrl = WslOAuth.authUrl(front),
            createdAt = System.currentTimeMillis(),
        )
        server = srv
        pending = p
        WslBindStateStore.save(this, p)
        WslBindBus.set(WslBindBus.State(WslBindBus.Phase.Waiting, authUrl = p.authUrl, notice = effectiveNotice))
        foreground(
            if (effectiveNotice != null) "已生成新的二维码，请重新扫码" else "等待微信授权（6 分钟内有效）"
        )
        scheduleTimeout()
    }

    /**
     * 收到 code 后立刻换 openid 并落盘。
     *
     * 运行在回调线程或 [worker] 上，不依赖 UI 协程——这是后台不丢 code 的关键。
     * @return 是否绑定成功；回调服务据此决定浏览器页面显示成功还是失败。
     */
    private fun exchange(code: String, fromManual: Boolean): Boolean {
        synchronized(this) {
            if (exchanging) return false
            exchanging = true
        }
        foreground("正在校验微信授权…")
        WslBindBus.update { it.copy(phase = WslBindBus.Phase.Exchanging) }

        val outcome = runCatching {
            val student = AccountIdentityStore.load(this)?.studentCode?.takeIf { it.isNotBlank() }
            val session = runBlocking(Dispatchers.IO) {
                WslOAuth.bind(code, boundStudent = student)
            }
            // 防串号：微生活 status=3 时会带学号；与当前 CAS 学号不一致就拒绝。
            val boundNumber = runCatching {
                JSONObject(session.userInfo).optString("number").trim()
            }.getOrNull().orEmpty()
            if (!student.isNullOrBlank() && boundNumber.isNotBlank() && boundNumber != student) {
                throw IllegalStateException("这个微信绑定的微生活账号（$boundNumber）与当前学号不一致")
            }
            WslSessionStore.save(this, session)
            if (!WslSessionStore.hasSession(this)) {
                throw IllegalStateException("本机安全存储不可用，绑定未保存")
            }
            session
        }
        exchanging = false

        return outcome.fold(
            onSuccess = { session ->
                success(session)
                true
            },
            onFailure = { e ->
                val message = e.message?.takeIf { it.isNotBlank() } ?: "绑定失败，请重试"
                when {
                    // code 过期/已用过：同一串重试没有意义，静默换新码继续等。
                    WslBindErrors.isExpiredCode(message) -> {
                        closeServer()
                        WslBindStateStore.clear(this)
                        createNew(notice = "上次授权码已过期，已生成新的二维码")
                        false
                    }

                    // 手动粘贴写错：留在等待页，让用户改完重贴。
                    fromManual -> {
                        WslBindBus.update { it.copy(phase = WslBindBus.Phase.Waiting, error = message) }
                        false
                    }

                    else -> {
                        fail(message)
                        false
                    }
                }
            },
        )
    }

    private fun success(session: WslSession) {
        handler.removeCallbacksAndMessages(null)
        WslBindStateStore.clear(this)
        WslBindBus.set(WslBindBus.State(WslBindBus.Phase.Success, session = session))
        terminal("绑定成功，微生活身份已保存")
        stopSelf()
    }

    private fun fail(message: String) {
        handler.removeCallbacksAndMessages(null)
        WslBindStateStore.clear(this)
        WslBindBus.set(WslBindBus.State(WslBindBus.Phase.Failed, error = message))
        terminal("绑定失败：$message")
        stopSelf()
    }

    private fun scheduleTimeout() {
        handler.removeCallbacksAndMessages(null)
        handler.postDelayed({
            val phase = WslBindBus.state.value.phase
            if (phase == WslBindBus.Phase.Waiting || phase == WslBindBus.Phase.Exchanging) {
                fail("授权已超时，请重新获取二维码")
            }
        }, TIMEOUT_MS)
    }

    private fun closeServer() {
        runCatching { server?.close() }
        server = null
    }

    // ── 通知 ─────────────────────────────────────────────────────

    private fun foreground(text: String) {
        val n = buildNotification(text, ongoing = true)
        if (Build.VERSION.SDK_INT >= 34) {
            startForeground(NOTIF_ID, n, ServiceInfo.FOREGROUND_SERVICE_TYPE_SPECIAL_USE)
        } else {
            startForeground(NOTIF_ID, n)
        }
    }

    /** 结束前台状态：有通知权限就留一条结果通知，没有就移除，避免「等待授权」一直挂着。 */
    private fun terminal(text: String) {
        terminalPosted = true
        val canNotify = Build.VERSION.SDK_INT < 33 ||
            ContextCompat.checkSelfPermission(this, Manifest.permission.POST_NOTIFICATIONS) ==
            PackageManager.PERMISSION_GRANTED
        if (!canNotify) {
            if (Build.VERSION.SDK_INT >= 24) {
                stopForeground(STOP_FOREGROUND_REMOVE)
            } else {
                @Suppress("DEPRECATION")
                stopForeground(true)
            }
            return
        }
        if (Build.VERSION.SDK_INT >= 24) {
            stopForeground(STOP_FOREGROUND_DETACH)
        } else {
            @Suppress("DEPRECATION")
            stopForeground(false)
        }
        runCatching {
            NotificationManagerCompat.from(this).notify(NOTIF_ID, buildNotification(text, ongoing = false))
        }
    }

    private fun buildNotification(text: String, ongoing: Boolean): Notification {
        val open = PendingIntent.getActivity(
            this,
            0,
            Intent(this, MainActivity::class.java).apply {
                flags = Intent.FLAG_ACTIVITY_SINGLE_TOP or Intent.FLAG_ACTIVITY_CLEAR_TOP
            },
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
        )
        return NotificationCompat.Builder(this, CHANNEL_ID)
            .setSmallIcon(android.R.drawable.stat_sys_warning)
            .setContentTitle("川师微生活")
            .setContentText(text)
            .setContentIntent(open)
            .setOngoing(ongoing)
            .setOnlyAlertOnce(true)
            .setSilent(true)
            .setPriority(NotificationCompat.PRIORITY_LOW)
            .build()
    }

    private fun ensureChannel() {
        if (Build.VERSION.SDK_INT < 26) return
        val nm = getSystemService(NotificationManager::class.java) ?: return
        nm.createNotificationChannel(
            NotificationChannel(CHANNEL_ID, "微生活绑定", NotificationManager.IMPORTANCE_LOW).apply {
                description = "等待微信授权与绑定结果"
            }
        )
    }

    companion object {
        private const val TAG = "WslBindService"
        private const val CHANNEL_ID = "scnu_wsl_bind"
        private const val NOTIF_ID = 4201
        private const val TIMEOUT_MS = 6 * 60_000L

        private const val ACTION_START = "cn.edu.sicnu.scnujw.wsl.bind.START"
        private const val ACTION_STOP = "cn.edu.sicnu.scnujw.wsl.bind.STOP"
        private const val ACTION_SUBMIT_CODE = "cn.edu.sicnu.scnujw.wsl.bind.SUBMIT_CODE"
        private const val EXTRA_CODE = "code"
        private const val EXTRA_FORCE_NEW = "forceNew"

        /** 进入绑定页时调用；已有 pending 会复用原链接。 */
        fun start(context: Context, forceNew: Boolean = false) {
            ContextCompat.startForegroundService(
                context,
                Intent(context, WslBindService::class.java)
                    .setAction(ACTION_START)
                    .putExtra(EXTRA_FORCE_NEW, forceNew),
            )
        }

        /** 用户显式返回：停止等待并清理 pending。 */
        fun stop(context: Context) {
            context.stopService(Intent(context, WslBindService::class.java))
        }

        /** 手动粘贴兜底：把 code 交给服务立即校验。 */
        fun submitCode(context: Context, code: String) {
            ContextCompat.startForegroundService(
                context,
                Intent(context, WslBindService::class.java)
                    .setAction(ACTION_SUBMIT_CODE)
                    .putExtra(EXTRA_CODE, code),
            )
        }
    }
}
