package cn.edu.sicnu.scnujw.core.update

/**
 * 更新该有多强（2.2.13）。
 *
 * 2.2 起是 `FORCE_ALL_UPDATES = true` —— 检测到任何新版本都强制，没有「稍后」。
 * 那对早期抢修有用，但做成常态就是骚扰：用户每装一个小补丁都被锁一次。
 *
 * ## 2.2.18：三级，patch 不再主动打扰
 *
 * 用户定的规则：**`z`（patch）级不发主动通知，`y`（minor）级才提醒**。
 * 2.2.13 那次分级只分到「跨 major 强制 / 其余提醒」，于是 `2.2.17 → 2.2.18` 这种
 * 纯修补也要在启动时弹一次窗 —— 一个学期下来弹得比通知还频。
 *
 * | 变化 | 档位 | 启动时 | 手动「检查更新」 |
 * |---|---|---|---|
 * | major 变（2.x → 3.x） | [REQUIRED] | 强锁，只能更新 | 强锁 |
 * | minor 变（y，如 2.2 → 2.3） | [OPTIONAL] | 弹窗，「稍后 / 忽略该版本」 | 弹窗 |
 * | 只有 patch 变（z，如 2.2.18 → 2.2.19） | [SILENT] | **不弹** | 弹窗 |
 *
 * 同时保留清单里的 `force` 作为**服务端兜底**：某个 patch 出了严重问题要紧急强推，
 * 改清单即可，不用为此发一个 major。
 */
enum class UpdateSeverity {
    /** 不必更新 */
    NONE,

    /** 只有 patch 位变化：不主动打扰，但用户自己点「检查更新」时要告诉他 */
    SILENT,

    /** 有新版，可以稍后 */
    OPTIONAL,

    /** 必须更新才能继续用 */
    REQUIRED,
}

object UpdatePolicy {

    /**
     * 从 versionCode 反推 major。
     *
     * 规则见 `主线.md`：`versionCode = major*10000 + minor*100 + patch`。
     */
    fun majorOf(versionCode: Long): Long = versionCode / 10_000

    /** 从 versionCode 反推 minor（`20218 → 2`）。 */
    fun minorOf(versionCode: Long): Long = (versionCode / 100) % 100

    /** 只有 patch 位不同：major 与 minor 都相同。 */
    fun isPatchOnly(currentCode: Long, targetCode: Long): Boolean =
        majorOf(currentCode) == majorOf(targetCode) && minorOf(currentCode) == minorOf(targetCode)

    /**
     * 判定这次更新有多强。
     *
     * @param currentCode 本机版本
     * @param targetCode 清单里的版本
     * @param manifestForce 清单声明的 `force`
     * @param minSupported 清单声明的 `minSupportedVersionCode`（0 = 不限）
     * @return [UpdateSeverity.SILENT] 表示「有新版但不主动提醒」，由调用方按
     *   「是不是用户自己点的检查」决定弹不弹。
     */
    fun severityOf(
        currentCode: Long,
        targetCode: Long,
        manifestForce: Boolean = false,
        minSupported: Long = 0L,
    ): UpdateSeverity {
        // 不比本机新就什么都不做 —— 这条必须放最前，
        // 否则「force=true 但版本更旧」的脏清单会把用户锁在设计好的强制页里。
        if (targetCode <= currentCode) return UpdateSeverity.NONE

        if (manifestForce) return UpdateSeverity.REQUIRED
        // `minSupportedVersionCode: N` 的语义是「低于 N 的客户端必须更新」，
        // 即 `currentCode < N`。原来写成了 `N in 1..currentCode`（N 不高于本机），
        // 意思完全相反 —— 那样只有「本机已经够新」时才强锁，永远不会触发。
        if (minSupported > currentCode) return UpdateSeverity.REQUIRED
        // major 跨了：2.x → 3.x 之间可能有协议变更，不能让它被「稍后」跳过
        if (majorOf(targetCode) > majorOf(currentCode)) return UpdateSeverity.REQUIRED
        // 只有 patch 位变：2.2.18 → 2.2.19。启动时不打扰，手动检查时照常提示。
        if (isPatchOnly(currentCode, targetCode)) return UpdateSeverity.SILENT

        return UpdateSeverity.OPTIONAL
    }
}
