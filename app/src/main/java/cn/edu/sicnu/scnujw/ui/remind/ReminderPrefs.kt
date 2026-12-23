package cn.edu.sicnu.scnujw.ui.remind

import android.content.Context
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import cn.edu.sicnu.scnujw.core.remind.ReminderKind
import cn.edu.sicnu.scnujw.core.remind.ReminderSettings
import org.json.JSONObject

/**
 * 提醒的三个开关与「已忽略」集合（2.2.9），存在 `scnu_prefs`。
 *
 * 两种读法分工明确：
 *  - **界面**读 [course] / [exam] / [library] 三个 Compose 状态（`MainActivity` 里 [init] 一次）；
 *  - **接收器 / 引擎**读 [read]，直接从盘上取值，不依赖 `init` —— 广播可能在任何进程状态下到，
 *    那时没有任何 UI 初始化过。
 *
 * 已忽略的存法是「指纹 → 事件 epoch 秒」的 JSON 对象，而不是裸 `Set<String>`：
 * 裸集合没法判断哪条已经过期，会无界增长。上界 200 条、事件过去一天就剪。
 */
object ReminderPrefs {
    private const val PREFS = "scnu_prefs"
    private const val KEY_COURSE = "remind_course"
    private const val KEY_EXAM = "remind_exam"
    private const val KEY_LIBRARY = "remind_library"
    private const val KEY_DISMISSED = "remind_dismissed_v1"

    /** 已忽略集合的上界。 */
    private const val DISMISSED_MAX = 200

    /** 事件过去多久之后可以从「已忽略」里删掉。 */
    private const val DISMISSED_TTL_SECONDS = 24L * 3600

    var course by mutableStateOf(true)
        private set

    var exam by mutableStateOf(false)
        private set

    var library by mutableStateOf(false)
        private set

    fun init(context: Context) {
        val prefs = context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
        course = prefs.getBoolean(KEY_COURSE, true)
        exam = prefs.getBoolean(KEY_EXAM, false)
        library = prefs.getBoolean(KEY_LIBRARY, false)
    }

    fun setKind(kind: ReminderKind, value: Boolean, context: Context) {
        when (kind) {
            ReminderKind.COURSE -> course = value
            ReminderKind.EXAM -> exam = value
            ReminderKind.LIBRARY -> library = value
        }
        val key = when (kind) {
            ReminderKind.COURSE -> KEY_COURSE
            ReminderKind.EXAM -> KEY_EXAM
            ReminderKind.LIBRARY -> KEY_LIBRARY
        }
        context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
            .edit().putBoolean(key, value).apply()
    }

    /** 接收器与引擎用：直接读盘，不需要 [init]。 */
    fun read(context: Context): ReminderSettings {
        val prefs = context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
        return ReminderSettings(
            course = prefs.getBoolean(KEY_COURSE, true),
            exam = prefs.getBoolean(KEY_EXAM, false),
            library = prefs.getBoolean(KEY_LIBRARY, false),
            dismissed = readDismissed(prefs.getString(KEY_DISMISSED, null)),
        )
    }

    /** 记下「这一次不再提醒」。`atSeconds` 用来判断何时可以剪掉。 */
    fun dismiss(context: Context, fingerprint: String, atSeconds: Long) {
        if (fingerprint.isBlank()) return
        val prefs = context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
        val current = rawDismissed(prefs.getString(KEY_DISMISSED, null))
        current.put(fingerprint, atSeconds)
        if (current.length() > DISMISSED_MAX) {
            // 超界时按事件时刻从旧到新砍掉多余的
            val keys = current.keys().asSequence().toList()
                .sortedBy { current.optLong(it) }
                .take(current.length() - DISMISSED_MAX)
            keys.forEach { current.remove(it) }
        }
        prefs.edit().putString(KEY_DISMISSED, current.toString()).apply()
    }

    /** 剪掉事件已经过去一天以上的指纹。引擎每次醒来跑一次即可。 */
    fun pruneDismissed(context: Context, nowSeconds: Long) {
        val prefs = context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
        val raw = prefs.getString(KEY_DISMISSED, null) ?: return
        val obj = rawDismissed(raw)
        val stale = obj.keys().asSequence()
            .filter { obj.optLong(it, 0L) + DISMISSED_TTL_SECONDS < nowSeconds }
            .toList()
        if (stale.isEmpty()) return
        stale.forEach { obj.remove(it) }
        prefs.edit().putString(KEY_DISMISSED, obj.toString()).apply()
    }

    private fun rawDismissed(raw: String?): JSONObject =
        if (raw.isNullOrBlank()) JSONObject() else runCatching { JSONObject(raw) }.getOrElse { JSONObject() }

    private fun readDismissed(raw: String?): Set<String> {
        val obj = rawDismissed(raw)
        return obj.keys().asSequence().toSet()
    }
}
