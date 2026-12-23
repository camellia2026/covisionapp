package cn.edu.sicnu.scnujw.core.update

import android.content.Context

/**
 * 「忽略该版本」（2.2.13）。
 *
 * 记的是**具体 versionCode**，不是一个「永不提示」的布尔：
 * 用户忽略 2.2.14 之后，2.2.15 出来仍会提醒他。这是商业应用的通行做法 ——
 * 「永不提示」等于让用户永远停在旧版本上，最后连服务端都不兼容了。
 *
 * 用独立的 prefs 而不是复用 `NoticeManager` 的 `seen_ids`：
 * 那是「按任意 id 去重的字符串集合」，语义是通知而非版本，
 * 混在一起以后没人分得清哪个 id 是版本号。
 *
 * 手动「检查更新」会清掉它 —— 用户主动点就是要看结果，不该再被自己上次的忽略挡住。
 */
object UpdateIgnoreStore {
    private const val PREFS = "scnu_update_ignore"
    private const val KEY_VERSION = "ignored_version_code"

    /** 被忽略的版本号；0 表示没有忽略任何版本。 */
    fun ignoredVersionCode(ctx: Context): Long = runCatching {
        ctx.getSharedPreferences(PREFS, Context.MODE_PRIVATE).getLong(KEY_VERSION, 0L)
    }.getOrDefault(0L)

    fun ignore(ctx: Context, versionCode: Long) {
        if (versionCode <= 0) return
        runCatching {
            ctx.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
                .edit().putLong(KEY_VERSION, versionCode).apply()
        }
    }

    fun clear(ctx: Context) {
        runCatching {
            ctx.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
                .edit().remove(KEY_VERSION).apply()
        }
    }

    /**
     * 这个版本要不要因为「已忽略」而跳过。
     *
     * 强制的更新**不受忽略影响** —— 用户忽略过也不能让 major 升级溜掉。
     */
    fun shouldSkip(ctx: Context, versionCode: Long, force: Boolean): Boolean =
        !force && versionCode in 1..Long.MAX_VALUE && ignoredVersionCode(ctx) == versionCode
}
