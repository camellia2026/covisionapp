package cn.edu.sicnu.scnujw.ui.remind

import android.content.Context
import cn.edu.sicnu.scnujw.core.remind.ReminderProjection
import java.io.File

/**
 * 考试与预约投影的落盘（2.2.9）。
 *
 * 与课表快照同一层（`filesDir/score_cache/`）、同一套按学号校验的做法：
 * 读的时候 `studentCode` 对不上就当没有，**顺手删掉** —— 换号之后旧账号的考试
 * 绝不能弹到新账号的提醒里（这条与 `ScheduleCache.read` 的口径一致）。
 *
 * 写失败（磁盘满、权限异常）一律静默：投影只是「更稳一点」，不该让提醒本身失败。
 */
object ReminderInputStore {

    private const val FILE = "reminder_inputs.json"

    private fun file(ctx: Context) = File(File(ctx.filesDir, "score_cache"), FILE)

    fun read(ctx: Context, studentCode: String?): ReminderProjection.Snapshot? {
        val owner = studentCode?.trim().orEmpty()
        if (owner.isEmpty()) return null
        val f = file(ctx)
        if (!f.isFile) return null
        val raw = runCatching { f.readText() }.getOrNull() ?: return null
        val snapshot = ReminderProjection.decode(raw) ?: return null
        if (snapshot.studentCode != owner) {
            // 归属不符：删掉，别让下一个人读到别人的数据
            runCatching { f.delete() }
            return null
        }
        return snapshot
    }

    fun write(ctx: Context, snapshot: ReminderProjection.Snapshot) {
        if (snapshot.studentCode.isBlank()) return
        runCatching {
            val f = file(ctx)
            f.parentFile?.mkdirs()
            f.writeText(ReminderProjection.encode(snapshot))
        }
    }

}
