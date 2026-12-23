package cn.edu.sicnu.scnujw.core.wsl

import android.content.Context
import cn.edu.sicnu.scnujw.core.cache.DiskSnapshot

/**
 * 淋浴与饮水钱包余额的盘快照（2.2.5）。
 *
 * 这两处在 2.2.5 之前都只有「内存 + 各自的 store」：淋浴钱包完全没有盘缓存，
 * 饮水的余额只跟着 Keystore 里的会话走。所以杀进程之后进页必然转一次圈。
 *
 * 分工与一卡通（`VcardSnapshot`）一致：**盘缓存只负责首屏**，刷新频率仍由调用方决定。
 * 键带账号（淋浴用手机号、饮水用 userId），跨账号绝不复用。
 */
object ServiceSnapshots {
    private const val PREFS = "scnu_service_snapshot"

    data class Amount(val value: String, val savedAt: Long)

    fun loadShower(ctx: Context, account: String): Amount? = load(ctx, "shower_" + account)

    fun saveShower(ctx: Context, account: String, money: String) = save(ctx, "shower_" + account, money)

    fun loadWater(ctx: Context, account: String): Amount? = load(ctx, "water_" + account)

    fun saveWater(ctx: Context, account: String, balance: String) = save(ctx, "water_" + account, balance)

    /** 退出登录 / 换账号时按账号清。 */
    fun clear(ctx: Context, account: String?) {
        if (account.isNullOrBlank()) {
            DiskSnapshot.clear(ctx, PREFS)
        } else {
            DiskSnapshot.clear(ctx, PREFS, "shower_$account")
            DiskSnapshot.clear(ctx, PREFS, "water_$account")
        }
    }

    private fun load(ctx: Context, key: String): Amount? {
        if (key.endsWith("_")) return null
        val e = DiskSnapshot.read(ctx, PREFS, key) ?: return null
        if (e.json.isBlank()) return null
        return Amount(e.json, e.savedAt)
    }

    private fun save(ctx: Context, key: String, value: String) {
        if (key.endsWith("_") || value.isBlank()) return
        DiskSnapshot.write(ctx, PREFS, key, value)
    }
}
