package cn.edu.sicnu.scnujw.core.qqchannel

import java.io.ByteArrayOutputStream
import java.util.Base64

/**
 * `get_share_url` 的 `businessParam`：照抄官方客户端的手写 protobuf + Base64。
 *
 * 结构（逆向资料里的 `QqChannelApi.Companion.businessParam`）：
 *   inner = field1(string) + field2(varint) + field3(varint)
 *   outer = field1(varint=2) + field2(bytes=inner)
 * 只用于「打开官方分享短链」，不参与鉴权、不写日志；参数是 [feedId] 这类公开标识。
 *
 * 用 `java.util.Base64`（minSdk 31）而不是 `android.util.Base64`，这样纯 JVM 单测能覆盖。
 */
object QqBusinessParam {
    fun of(text: String, a: Long = 0L, b: Long = 0L): String {
        val inner = ByteArrayOutputStream().apply {
            write(fieldBytes(1, text.toByteArray(Charsets.UTF_8)))
            write(fieldVarint(2, a))
            write(fieldVarint(3, b))
        }.toByteArray()
        val outer = ByteArrayOutputStream().apply {
            write(fieldVarint(1, 2L))
            write(fieldBytes(2, inner))
        }.toByteArray()
        return Base64.getEncoder().encodeToString(outer)
    }

    internal fun fieldBytes(field: Int, data: ByteArray): ByteArray =
        ByteArrayOutputStream().apply {
            write(varint(((field shl 3) or 2).toLong()))
            write(varint(data.size.toLong()))
            write(data)
        }.toByteArray()

    internal fun fieldVarint(field: Int, value: Long): ByteArray =
        varint((field shl 3).toLong()) + varint(value)

    internal fun varint(value: Long): ByteArray {
        var n = value
        val out = ByteArrayOutputStream()
        while (n > 0x7FL) {
            out.write(((n and 0x7F) or 0x80).toInt())
            n = n ushr 7
        }
        out.write(n.toInt())
        return out.toByteArray()
    }
}
