package cn.edu.sicnu.scnujw.core.cloud

/**
 * 首次同步要不要先问用户（2.2.13）。
 *
 * ## 为什么需要它
 *
 * `CloudSync.run` 的顺序是「先拉 → 应用远端 → 算差分 → 推」。
 * 对一台已经在用同一账号的设备，这个顺序是对的。
 * 但对「Guest 用了几周才注册/登录」的人，第一轮同步会**先**把云端的内容写进本机 ——
 * 本机 Guest 期间的待办、笔记就这么被覆盖了。
 *
 * 所以「从未同步过」的这一次要停下来问一句：合并 / 只用云端 / 只用本地。
 *
 * ## 判定
 *
 * 同时满足才算首次：
 *  1. 本地址的同步基线是空的（`SyncState.EMPTY`，从没成功同步过）；
 *  2. 本机确实有东西（`localCount > 0`）。
 *
 * 只满足第 1 条、本机是空的时候不用问 —— 没有任何东西会丢，直接同步即可，
 * 多弹一个窗只会让人以为出了事。
 *
 * 基线按服务器地址分开存（换服务器等于换一份数据），所以调用方必须传
 * 目标地址对应的那一份，不能拿「上一次连的是哪」来凑。
 */
object FirstSyncPolicy {

    /** 用户在弹窗里选了什么。 */
    enum class Choice {
        /** 云端与本机取并集，冲突按记录时间取新的。即 `CloudSync.run` 的默认行为。 */
        MERGE,

        /** 丢掉本机，以云端为准。「只用云端」= 本机数据被覆盖。 */
        REMOTE_ONLY,

        /** 以本机为准全量推上去，不拉云端。 */
        LOCAL_ONLY,
    }

    /**
     * 需不需要弹「怎么合并」。
     *
     * @param hasBaseline 该服务器地址下是否已有同步基线（即同步成功过）
     * @param localCount 本机准备推送的记录条数
     */
    fun shouldAsk(hasBaseline: Boolean, localCount: Int): Boolean =
        !hasBaseline && localCount > 0

    /**
     * 界面的短键 → 枚举。
     *
     * 界面用的是 `merge` / `remote` / `local` 这种短键（要写进 SharedPreferences，
     * 改名等于丢用户的待处理选择），枚举名却是 `MERGE` / `REMOTE_ONLY` / `LOCAL_ONLY`。
     * 直接 `valueOf(shortKey.uppercase())` 对后两个**必然失败** —— 而失败后若静默回落，
     * 用户选了「只用云端」却按「合并」执行，这是会覆盖数据的静默错误。
     * 所以映射只留这一份，并配单测穷举。
     *
     * 认不出时返回 null，由调用方决定怎么办（不要在这里猜一个「差不多」的）。
     */
    fun fromKey(key: String?): Choice? = when (key?.trim()?.lowercase()) {
        "merge" -> Choice.MERGE
        "remote" -> Choice.REMOTE_ONLY
        "local" -> Choice.LOCAL_ONLY
        else -> null
    }

    /**
     * 不弹窗时走哪一条。
     *
     * 恒为 [Choice.MERGE]：已有基线时它就是正常的增量同步；
     * 没有基线但本机是空的，合并同样安全（远端全量落下来，本地无物可推）。
     * 保留这个函数是为了让调用方两条路径合一，而不是到处写 if。
     */
    fun defaultChoice(): Choice = Choice.MERGE
}
