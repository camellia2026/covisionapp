package cn.edu.sicnu.scnujw.core.telemetry

import android.content.Context
import android.net.ConnectivityManager
import android.net.Network
import android.util.Log
import cn.edu.sicnu.scnujw.core.jw.ScoreCache
import cn.edu.sicnu.scnujw.core.stats.StatsReporter
import cn.edu.sicnu.scnujw.core.update.UpdateTelemetry
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch
import java.io.Closeable

/**
 * 网络恢复时补发积压事件：`registerDefaultNetworkCallback` 的 `onAvailable` 里
 * 触发出队队列 flush 与一次统计检查。
 *
 * 为什么不用 WorkManager：这里只需要「有网了立刻试一次」，不要求保证执行；
 * 进程不在时由下次启动的 [UpdateTelemetry.flush] 与 `UpdateHost` 的 ON_START 兜底。
 *
 * [start] 返回的 [Closeable] 由调用方（`UpdateHost` 的 `DisposableEffect`）在离开时关闭，
 * 解除系统回调，避免 Activity 重建后叠加多份回调。未授予 ACCESS_NETWORK_STATE 时静默降级为空实现。
 */
object ConnectivityFlush {
    private const val TAG = "ConnectivityFlush"

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)

    fun start(ctx: Context): Closeable {
        val app = ctx.applicationContext
        val cm = app.getSystemService(Context.CONNECTIVITY_SERVICE) as? ConnectivityManager
            ?: return Closeable { }
        val callback = object : ConnectivityManager.NetworkCallback() {
            override fun onAvailable(network: Network) {
                // 参考实现里 onAvailable 可能在主线程/系统线程回调：两个入口都只做「派发」，不做网络与文件 IO
                runCatching { UpdateTelemetry.flush(app) }
                runCatching {
                    scope.launch {
                        // profileCode 会读 profile.json（文件 IO），不能留在回调线程上
                        val prefix = runCatching { ScoreCache.profileCode(app)?.take(4) }.getOrNull()
                        StatsReporter.onAppStart(app, prefix)
                    }
                }
            }
        }
        return try {
            cm.registerDefaultNetworkCallback(callback)
            Closeable { runCatching { cm.unregisterNetworkCallback(callback) } }
        } catch (e: Exception) {
            // 权限缺失 / 系统限制：补发还有启动与 ON_START 两条路径，不影响主流程
            Log.d(TAG, "网络回调未注册: ${e.javaClass.simpleName}")
            Closeable { }
        }
    }
}
