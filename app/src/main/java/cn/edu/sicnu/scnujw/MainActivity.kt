package cn.edu.sicnu.scnujw

import android.content.Intent
import android.content.res.Configuration
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import cn.edu.sicnu.scnujw.core.auth.AuthGuard
import cn.edu.sicnu.scnujw.core.auth.SessionProbe
import cn.edu.sicnu.scnujw.core.diag.Diag
import cn.edu.sicnu.scnujw.core.jw.UsualPrefetch
import cn.edu.sicnu.scnujw.core.net.SessionManager
import cn.edu.sicnu.scnujw.ui.AppIntentRouter
import cn.edu.sicnu.scnujw.ui.AppScaffold
import cn.edu.sicnu.scnujw.ui.theme.EffectPrefsState
import cn.edu.sicnu.scnujw.ui.theme.ScnuJwTheme
import cn.edu.sicnu.scnujw.ui.theme.ThemeModeState
import cn.edu.sicnu.scnujw.ui.update.UpdateHost

class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        // 桌面小部件点进来时会带 OPEN_ROUTE；必须在 setContent 之前读到，
        // 否则首帧 AppScaffold 看不到这条待处理路由。
        //
        // 只在**冷启动**（savedInstanceState == null）读一次：系统在进程被回收后重建
        // Activity 时会把原始 Intent 原样再投一次，若照读，恢复出来的返回栈会被这条
        // 「去首页」立刻弹平 —— 用户看到的就是「退出再进来总是回到首页」。
        if (savedInstanceState == null) AppIntentRouter.handle(intent)
        SessionManager.init(this)
        AuthGuard.init(this)
        ThemeModeState.init(this)
        EffectPrefsState.init(this)
        // 屏幕版式（自动/手机/平板）、主题色、字号：都在首帧之前落位，避免先画一帧再跳版式。
        cn.edu.sicnu.scnujw.ui.common.LayoutPrefsState.init(this)
        cn.edu.sicnu.scnujw.ui.theme.AccentPrefsState.init(this)
        cn.edu.sicnu.scnujw.ui.theme.FontScaleState.init(this)
        // 提醒的三个开关（2.2.9）：与外观偏好一样，在首帧之前落位，避免设置页先画一帧再跳
        cn.edu.sicnu.scnujw.ui.remind.ReminderPrefs.init(this)
        // 诊断日志需要应用级 Context（JwClient 等对象拿不到 Activity）
        Diag.init(this)
        // 交互日志（2.2.4）：与抓包分开的一份 Markdown 记录，默认关，管理员测试版里可开。
        cn.edu.sicnu.scnujw.core.diag.InteractionLog.init(this)
        installCrashRecorder()
        enableEdgeToEdge()
        setContent {
            ScnuJwTheme(darkTheme = ThemeModeState.isDark) {
                // UpdateHost 包在导航外面：更新弹窗要能盖住任意页面（含登录页）
                UpdateHost { AppScaffold() }
            }
        }
        // 首帧之后再在后台把三个下游系统的真实状态探一遍（无凭据时直接返回，
        // 需要人工验证只落状态、不弹窗、不导航）；不阻塞启动。
        SessionProbe.kick(this)
    }

    /**
     * 已在栈里的实例收到新的外部入口（桌面小部件再次点按）。
     * launchMode=singleTop：不重建 Activity，也不会把第二个课表页压到栈上。
     */
    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        setIntent(intent)
        AppIntentRouter.handle(intent)
        // 消费掉就不再留在这个 Intent 上：否则下一次 Activity 重建又会把它当成新入口。
        intent.removeExtra(AppIntentRouter.EXTRA_ROUTE)
    }

    override fun onConfigurationChanged(newConfig: Configuration) {
        super.onConfigurationChanged(newConfig)
        val night = newConfig.uiMode and Configuration.UI_MODE_NIGHT_MASK ==
            Configuration.UI_MODE_NIGHT_YES
        ThemeModeState.onSystemDarkChanged(night)
    }

    /**
     * 崩溃事件：记一条诊断（类名 + 前几帧堆栈），**然后必须转交原 handler**。
     *
     * 两点都不能省：
     *  - 不吞崩溃：吞掉会让进程「静默消失」，用户与系统都拿不到 ANR/崩溃反馈；
     *  - 同步写：uncaught handler 返回后进程立刻被杀，走单线程池排队大概率丢记录
     *    （[Diag.recordEvent] 的 awaitWrite）。
     *
     * 记录内容的构造也包在 runCatching 里：构造若抛错（如 OOM）同样不能跳过转交。
     * [installedOnce] 保证只装一层：Activity 每次重建都会进 onCreate，无条件重装
     * 会让 handler 链越叠越长，同一次崩溃被记 N 遍、层层同步各等 2s。
     */
    private fun installCrashRecorder() {
        if (installedOnce.getAndSet(true)) return
        val previous = Thread.getDefaultUncaughtExceptionHandler()
        Thread.setDefaultUncaughtExceptionHandler { thread, error ->
            runCatching {
                Diag.recordEvent(
                    "crash",
                    buildString {
                        append(error.javaClass.name).append(": ").append(error.message.orEmpty())
                        error.stackTrace.take(8).forEach { append("\n    at ").append(it) }
                    },
                    awaitWrite = true,
                )
            }
            if (previous != null) previous.uncaughtException(thread, error) else throw error
        }
    }

    private companion object {
        val installedOnce = java.util.concurrent.atomic.AtomicBoolean(false)
    }
}
