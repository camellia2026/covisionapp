package cn.edu.sicnu.scnujw.core.qqchannel

import org.json.JSONObject

/**
 * 本人在频道里的成员 id（tinyid）（2.2.9）。
 *
 * 发帖、评论、回复都要带「我是谁」；QQ 频道用 `tinyid` 而不是 QQ 号。
 *
 * 取法：`get_user_info` 的响应里找 `tinyid / tinyId / tiny_id / uint64Tinyid`。
 * 找不到就抛 [QqChannelException] —— **不猜**：tinyid 写错不会报错，只会把帖子记到别人名下，
 * 或者发出一条无作者的帖子。宁可让用户看到「暂时无法核实」。
 */
data class QqMember(
    val tinyId: String,
    val nickName: String,
)

object QqMemberParser {

    private val ID_KEYS = listOf(
        "tinyid", "tinyId", "tiny_id", "uint64Tinyid", "uint64_tinyid", "memberTinyid", "member_tinyid",
    )

    /**
     * 从 `get_user_info` 的 structuredContent 里取。
     *
     * 只认「纯数字且不超过 24 位」的值：这个字段在不同网关下有时给字符串、有时给数字，
     * 偶尔还会给成昵称（字段串位）。格式不对就当作没取到。
     */
    fun parse(structured: JSONObject): QqMember? {
        val id = findTinyId(structured) ?: return null
        val nick = QqChannelParser.nickName(structured).orEmpty()
        return QqMember(id, nick)
    }

    private fun findTinyId(obj: JSONObject): String? {
        ID_KEYS.forEach { key ->
            val value = obj.opt(key)
            if (value == null || value == JSONObject.NULL) return@forEach
            val text = when (value) {
                is String -> value.trim()
                is Number -> value.toString()
                else -> ""
            }
            if (text.isNotEmpty() && text.length <= 24 && text.all { it.isDigit() } && text.any { it != '0' }) {
                return text
            }
        }
        // 再往下一层找：`get_user_info` 有时把资料包在 msgUserInfo / userInfo 里
        val keys = obj.keys()
        while (keys.hasNext()) {
            val child = obj.optJSONObject(keys.next()) ?: continue
            findTinyId(child)?.let { return it }
        }
        return null
    }
}
