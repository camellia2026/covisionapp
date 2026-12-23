package cn.edu.sicnu.scnujw.core.update

import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import androidx.core.app.NotificationCompat
import androidx.core.app.NotificationManagerCompat
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch
import java.io.File

/**
 * 后台下载更新包（2.2.15）。
 *
 * ## 为什么不能只靠弹窗里的协程
 *
 * 2.2.14 之前下载跑在 `UpdateDialog` 的 `rememberCoroutineScope()` 里。那个 scope 的
 * 生命周期等于「弹窗在屏幕上」—— 用户点「下载并安装」，然后切到微信去看消息，
 * 回来就会发现进度条还在但连接早断了；更糟的是有些机型杀后台后
 * `cacheDir/updates/` 下的 `.part` 文件停在半路，下一次要重头试。
 *
 * 现在下载挂在一个**进程级**的 scope 上（[UpdateDownloader] 是 object，生命周期等于
 * 进程），弹窗关掉、切到别的页面、App 退到后台都不影响它。进度写进 [UpdateCenter]，
 * 弹窗只是这份状态的渲染器。
 *
 * ## 为什么不是 Service
 *
 * Android 14 起前台服务要声明 `foregroundServiceType` 并接受审核，而更新下载
 * 是个「几十秒、几十 MB」的一次性任务 —— 用普通协程 + 一条可取消的通知就够，
 * 不值得为它占一个前台服务名额。真的被系统杀掉时，`.part` 还在，下次从断点续传。
 *
 * ## 通知
 *
 * 只在 `POST_NOTIFICATIONS` 已授权时发（Android 13+ 需要用户同意）。没通知也不影响
 * 下载本身 —— 用户回到 App 时弹窗里能看到真实进度。
 */
object UpdateDownloader {

    private const val CHANNEL_ID = "app_update_dl"
    private const val CHANNEL_NAME = "应用更新"
    private const val NOTIFICATION_ID = 0x0A11

    /**
     * 进程级作用域。
     *
     * `SupervisorJob`：一次下载失败不该把整个 scope 干掉（下次还要能下）。
     * `Dispatchers.IO`：下载本身是阻塞 IO，`UpdateManager.download` 内部也会再切一次，
     * 这里指定 IO 是为了让 `launch` 之后立刻就是 IO 线程。
     */
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)

    /** 正在跑的那一个；重复点「下载」时不要起第二个。 */
    private var job: Job? = null

    val running: Boolean get() = job?.isActive == true

    /**
     * 开始下载。**幂等** —— 已经在跑就直接返回。
     *
     * @param onDone 下载完成（已通过签名校验）时回调，参数是安装包文件。
     *   回调在 IO 线程，调用方需要自己切主线程再动 UI。
     * @param onError 失败时回调，参数是给用户看的一句话。
     */
    fun start(
        ctx: Context,
        info: UpdateInfo,
        onProgress: (Float) -> Unit,
        onDone: (File) -> Unit,
        onError: (String) -> Unit,
    ) {
        if (running) return
        val app = ctx.applicationContext
        ensureChannel(app)
        job = scope.launch {
            try {
                val file = UpdateManager.download(app, info) { p ->
                    onProgress(p)
                    notifyProgress(app, info.versionName, p)
                }
                cancelNotification(app)
                onDone(file)
            } catch (e: CancellationException) {
                cancelNotification(app)
                throw e
            } catch (e: Exception) {
                cancelNotification(app)
                onError(e.message ?: "下载失败")
            }
        }
    }

    /** 用户在弹窗里点了取消 / 重试前先停掉。 */
    fun cancel() {
        job?.cancel()
        job = null
    }

    // ── 通知 ────────────────────────────────────────────────

    private fun ensureChannel(ctx: Context) {
        val nm = ctx.getSystemService(NotificationManager::class.java) ?: return
        if (nm.getNotificationChannel(CHANNEL_ID) != null) return
        val channel = NotificationChannel(
            CHANNEL_ID,
            CHANNEL_NAME,
            // LOW：更新下载是「正在发生」的状态，不该响铃震动打断用户
            NotificationManager.IMPORTANCE_LOW,
        ).apply {
            description = "正在下载应用更新"
            setShowBadge(false)
        }
        runCatching { nm.createNotificationChannel(channel) }
    }

    private fun canNotify(ctx: Context): Boolean =
        runCatching { NotificationManagerCompat.from(ctx).areNotificationsEnabled() }.getOrDefault(false)

    private fun notifyProgress(ctx: Context, version: String, progress: Float) {
        if (!canNotify(ctx)) return
        val pct = (progress.coerceIn(0f, 1f) * 100).toInt()
        val notification = NotificationCompat.Builder(ctx, CHANNEL_ID)
            .setSmallIcon(android.R.drawable.stat_sys_download)
            .setContentTitle("正在下载更新 $version")
            .setProgress(100, pct, pct <= 0)
            .setOngoing(true)
            .setSilent(true)
            .setOnlyAlertOnce(true)
            .build()
        runCatching {
            NotificationManagerCompat.from(ctx).notify(NOTIFICATION_ID, notification)
        }
    }

    private fun cancelNotification(ctx: Context) {
        runCatching { NotificationManagerCompat.from(ctx).cancel(NOTIFICATION_ID) }
    }

    /** 安装包就绪：换成一条可点的通知，点它重新进应用继续安装。 */
    fun notifyReady(ctx: Context, version: String) {
        if (!canNotify(ctx)) return
        val launch = ctx.packageManager.getLaunchIntentForPackage(ctx.packageName)
        val pi = launch?.let {
            PendingIntent.getActivity(
                ctx,
                0,
                it.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK),
                PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT,
            )
        }
        val notification = NotificationCompat.Builder(ctx, CHANNEL_ID)
            .setSmallIcon(android.R.drawable.stat_sys_download_done)
            .setContentTitle("更新已下载")
            .setContentText("点这里回到应用完成安装")
            .setAutoCancel(true)
            .setContentIntent(pi)
            .build()
        runCatching {
            NotificationManagerCompat.from(ctx).notify(NOTIFICATION_ID, notification)
        }
    }
}
