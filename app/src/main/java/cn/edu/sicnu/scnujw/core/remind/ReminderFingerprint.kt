package cn.edu.sicnu.scnujw.core.remind

import java.security.MessageDigest
import java.time.LocalDateTime

/**
 * 「本次不再提醒」的键（2.2.9）。
 *
 * 为什么不是原文：课程名、考场、座位号会进 SharedPreferences；用摘要做键，
 * 备份文件与日志里就看不到学生上什么课、考什么试。这一点参考实现（iSicnu）也是同样做法。
 *
 * 为什么带上账号与时刻：同一门课每周一次，学生只想忽略「这一次」。把 `at` 揉进哈希，
 * 下一次课的指纹自然不同，不用额外存事件表。
 */
object ReminderFingerprint {

    /** 版本前缀：改哈希口径时加一，旧指纹自动失效。 */
    private const val VERSION = "v1"

    fun of(account: String, kind: ReminderKind, key: String, at: LocalDateTime): String {
        val raw = "$VERSION|${account.trim()}|${kind.wire}|$key|$at"
        val digest = MessageDigest.getInstance("SHA-256").digest(raw.toByteArray(Charsets.UTF_8))
        return digest.joinToString("") { "%02x".format(it) }.take(32)
    }
}
