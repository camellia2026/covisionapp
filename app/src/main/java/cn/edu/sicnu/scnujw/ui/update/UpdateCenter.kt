package cn.edu.sicnu.scnujw.ui.update

import cn.edu.sicnu.scnujw.core.update.UpdateIgnoreStore
import android.content.Context
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import cn.edu.sicnu.scnujw.core.update.UpdateCheck
import cn.edu.sicnu.scnujw.core.update.UpdateInfo
import cn.edu.sicnu.scnujw.core.update.UpdateManager
import cn.edu.sicnu.scnujw.core.update.UpdateSeverity
import java.io.File

/** 更新弹窗的阶段。下载进度与已下载文件都挂在同一个状态里，避免弹窗和协程各存一份 */
enum class UpdatePhase { Offer, Downloading, NeedPermission, Installing, Failed }

data class UpdateUiState(
    val info: UpdateInfo,
    val force: Boolean,
    val phase: UpdatePhase = UpdatePhase.Offer,
    val progress: Float = 0f,
    val message: String? = null,
    /** 已下载且通过签名校验的安装包；NeedPermission / Installing 阶段复用 */
    val pendingFile: File? = null,
)

/**
 * 更新弹窗的全局状态。放在 object 里是因为两个入口要共用同一个弹窗：
 *  - `UpdateHost` 在启动后自动检查；
 *  - 「我的」页脚「检查更新」手动触发。
 * 弹窗本身由 `UpdateHost` 在 NavHost 之上渲染，所以无论当前在哪个页面都能看到。
 */
object UpdateCenter {
    var state by mutableStateOf<UpdateUiState?>(null)
        private set

    fun offer(info: UpdateInfo, force: Boolean) {
        state = UpdateUiState(info, force)
    }

    fun update(block: (UpdateUiState) -> UpdateUiState) {
        state = state?.let(block)
    }

    fun dismiss() {
        state = null
    }

    /**
     * 检查更新。
     *
     * [manual] = true 表示用户自己点了「检查更新」：**先清掉「忽略该版本」的记录**，
     * 再照常检查。用户主动点就是要看结果，不该被自己上次的忽略挡住。
     *
     * 自动检查则遵守忽略记录：这次跳过的版本，下一次（新版本号）会重新提醒。
     * 强制更新不受忽略影响 —— 见 [UpdateIgnoreStore.shouldSkip]。
     *
     * ## 2.2.18：patch 级（z）不在启动时弹
     *
     * 用户定的规则是「z 级不发主动通知，y 级才提醒」。所以自动检查（`manual = false`）
     * 遇到 [UpdateSeverity.SILENT] 直接不弹 —— 但**仍然返回这个结果**，
     * 「我的 → 检查更新」那条路自己会用它给一句 Toast，用户主动问了就该看到答案。
     *
     * `manual = true` 不看 SILENT：用户点那一下就是要看结果，不该被自己的规则挡住。
     */
    suspend fun checkNow(ctx: Context, manual: Boolean = false): UpdateCheck {
        if (manual) UpdateIgnoreStore.clear(ctx)
        val result = UpdateManager.check(ctx)
        if (result is UpdateCheck.Available) {
            val silent = !manual && result.severity == UpdateSeverity.SILENT
            val skip = silent || UpdateIgnoreStore.shouldSkip(ctx, result.info.versionCode, result.force)
            if (!skip) offer(result.info, result.force)
        }
        return result
    }
}
