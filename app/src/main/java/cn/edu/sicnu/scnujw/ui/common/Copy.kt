package cn.edu.sicnu.scnujw.ui.common

/**
 * 公共文案常量出口（COPY_TRIM_PLAN §C 统一术语表）。
 *
 * 所有跨页复用的用户文案在这里落一份唯一写法，各页只引用常量、不再自写同义句。
 * 本轮仍是 Kotlin 硬编码（不引入 strings.xml），落常量是为将来资源化铺路。
 *
 * 不收进本文件的项：
 * - 错误面板模板「<主语>读取失败，<原因>。」留在 [issueCopy]（DataIssue.kt 已是集中出口）；
 * - 空态「<主体>暂无数据」沿用 DataIssue.kt 现有口径；
 * - 角标/加载态「更新中…」沿用 UiKit.kt 既有；
 * - 图书馆取消规则原文以 LibicSeatModels.kt 的 LIBIC_CANCEL_RULE 为唯一来源。
 */

/** 失败重试动作的唯一写法；DataIssue.kt 错误面板的默认动作键引用它 */
const val RETRY = "重试"

/** 首屏加载（整页占位）的唯一写法 */
const val LOADING_FIRST = "正在读取…"

/** 后台局部加载（行内/卡内小字）的唯一写法；注意不带句号、不加省略号 */
const val LOADING_INLINE = "读取中"

/** 川师微生活未绑定的徽标写法（4 个 WSL 页 + 框架页） */
const val WSL_UNBOUND_BADGE = "未绑定"

/** 川师微生活未绑定的正文提示写法 */
const val WSL_UNBOUND_HINT = "还没有绑定川师微生活。"

/** 无网络的降级 hint 唯一写法；限流场景由调用方追加「（服务端限流，请稍候）」 */
const val NETWORK_HINT = "检查网络后重试。"

/** 二次确认的否定键唯一写法；废除「再想想/再检查一下/稍后（否定）」等变体 */
const val CANCEL = "取消"

/** 课表列表清除动作词唯一写法（搜索与筛选一并清）；正文描述类允许「清除搜索或筛选」 */
const val CLEAR_SEARCH = "清除搜索"

/** 成绩侧滑移除的标签唯一写法（本机隐藏、云端仍在）；与 confirmValueChange/contentDescription 同批改 */
const val HIDE_LOCAL = "隐藏（本机移除）"

/** 隐藏成绩后的恢复入口唯一写法 */
const val RESTORE_HIDDEN = "恢复已隐藏"

/** 图书馆登录的默认密码说明唯一写法（身份证后 6 位） */
const val LIBIC_DEFAULT_PWD = "身份证后 6 位"

/**
 * 刷新失败但有旧值时的降级提示模板：
 * 现状各页手拼「刷新失败：<原因>，当前显示上次缓存」族（如 ScheduleViewModel.kt:164、
 * ScoresScreen.kt:154-194），这里收成一个出口。
 *
 * [short] 是失败原因短语（通常传 dataIssueShort 的结果，可为空串）；
 * [shown] 是「已显示…」尾巴的缓存描述，默认「上次缓存」；证明页传「上次预览」，
 * 考试页两分支按 ExamTermNotice 的短模板单独传——尾巴不能写死（见 §C 复核要求）。
 */
fun staleNotice(short: String, shown: String = "上次缓存"): String =
    if (short.isBlank()) "刷新失败，已显示$shown"
    else "刷新失败：$short，已显示$shown"

/** 川师微生活未绑定的完整绑定指引句（COPY_TRIM_PLAN §B WSL 行）：WslH5Screen / WslAppScreen 共用一份，替代各自 removeSuffix 拼接 */
const val WSL_UNBOUND_BIND =
    "还没有绑定川师微生活。点「微信绑定」，用微信扫码授权即可自动完成，不需要抓包或手动导入。"

/** 数据来源「实时」标注的唯一写法（COPY_TRIM_PLAN A12）；「缓存」等对立态由各页自持 */
const val DATA_SOURCE_LIVE = "实时"

/** 数据来源「本机」标注：教务一条都读不到时，培养计划用的就是内置方案 + 手录 */
const val DATA_SOURCE_LOCAL = "本机"

/** 图书馆座位预约二次确认短句（COPY_TRIM_PLAN §B 图书馆行）；取消规则全文仍以 LIBIC_CANCEL_RULE 为唯一来源 */
const val LIBIC_BOOK_CONFIRM = "确认后生成预约；当天预约需到馆签到后才能取消"

/** 学分进度行的唯一写法（COPY_TRIM_PLAN §C「已修 X / 应修 Y 学分」）；[earned]/[required] 传已格式化的学分值 */
fun creditProgressLine(earned: String, required: String): String =
    "已修 $earned / 应修 $required 学分"
