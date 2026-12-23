package cn.edu.sicnu.scnujw.core.remind

import org.json.JSONObject

/**
 * 小米超级岛（`miui.focus.*`）的 payload（2.2.9）。
 *
 * 这一整套**没有任何官方文档**：键名、结构、模板编号全部来自对 ROM 行为的观察
 * （参考 iSicnu 1.5.0 的实现，见 README「关于 iSicnu」）。所以这里刻意做成纯字符串构造 ——
 * 出错时最多是一条不显示的岛，绝不会影响通知本身。
 *
 * 两条结构约束（照抄参考实现，改之前先看 `技术储备/10` §4.3）：
 *  - 有 `deadline` 时不放 `textInfo`：倒计时数字与标题抢同一块宽度，小米会截断标题；
 *  - `deadline` 已经过去的整段 `sameWidthDigitInfo` 不写：过期的倒计时会显示成负号。
 */
object XiaomiIslandPayload {

    /** 与 [ReminderKind] 一一对应；同一个 business 会**复用同一个岛**而不是并列刷出三条。 */
    fun businessOf(kind: ReminderKind): String = when (kind) {
        ReminderKind.COURSE -> "course"
        ReminderKind.EXAM -> "exam"
        ReminderKind.LIBRARY -> "library_reservation"
    }

    /**
     * @param deadlineMs 目标时刻（事件开始）；已过去或 null 时不写倒计时
     * @param nowMs 当前时刻
     * @param progress 0..100，null 表示不画进度
     * @param accentColor `#RRGGBB`
     */
    fun build(
        business: String,
        title: String,
        content: String,
        subContent: String,
        deadlineMs: Long?,
        nowMs: Long,
        progress: Int?,
        accentColor: String,
        timerTotalMs: Long? = null,
        islandFirstFloat: Boolean = true,
        iconKey: String = "miui.focus.pic_activity",
    ): String {
        val validDeadline = deadlineMs?.takeIf { it > nowMs }

        val leftTop = JSONObject()
            .put("type", 1)
            .put("picInfo", JSONObject().put("type", 1).put("pic", iconKey))
        // 有倒计时就不放标题：见类注释
        if (validDeadline == null) {
            leftTop.put("textInfo", JSONObject().put("title", title))
        }

        val bigArea = JSONObject().put("imageTextInfoLeft", leftTop)
        if (progress != null && validDeadline == null) {
            bigArea.put(
                "progressTextInfo",
                JSONObject().put(
                    "progressInfo",
                    JSONObject().put("progress", progress.coerceIn(0, 100)).put("colorReach", accentColor),
                ),
            )
        }
        if (validDeadline != null) {
            bigArea.put(
                "sameWidthDigitInfo",
                JSONObject().put(
                    "timerInfo",
                    JSONObject()
                        .put("timerType", -1)
                        .put("timerWhen", validDeadline)
                        .put("timerSystemCurrent", nowMs)
                        .put("timerTotal", timerTotalMs?.takeIf { it > 0 } ?: 0L),
                ),
            )
        }

        val param = JSONObject()
            .put("protocol", 1)
            .put("business", business)
            .put("updatable", true)
            .put("islandFirstFloat", islandFirstFloat)
            .put("enableFloat", false)
            // 没有焦点权限时仍然显示（而不是整条丢掉）—— 降级成普通通知由系统自己决定
            .put("filterWhenNoPermission", false)
            .put("aodTitle", title)
            .put(
                "baseInfo",
                JSONObject()
                    .put("type", 1)
                    .put("title", title)
                    .put("content", content)
                    .put("subContent", subContent),
            )
            .put(
                "param_island",
                JSONObject()
                    .put("islandProperty", 1)
                    .put("bigIslandArea", bigArea)
                    // 收缩态只留图标
                    .put("smallIslandArea", JSONObject().put("picInfo", JSONObject().put("type", 1).put("pic", iconKey))),
            )

        if (progress != null) {
            param.put(
                "progressInfo",
                JSONObject()
                    .put("progress", progress.coerceIn(0, 100))
                    .put("colorProgress", accentColor)
                    .put("colorProgressEnd", accentColor),
            )
        }

        return JSONObject()
            .put("param_v2", param)
            .put("picInfo", JSONObject().put("type", 2).put("pic", iconKey))
            .toString()
    }
}
