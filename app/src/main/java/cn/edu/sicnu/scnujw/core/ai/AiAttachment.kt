package cn.edu.sicnu.scnujw.core.ai

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.net.Uri
import android.util.Base64
import org.json.JSONObject
import java.io.File
import java.security.MessageDigest

/**
 * AI 助手的附件（2.2.19）。
 *
 * ## 两类，两条不同的路
 *
 * - **图片**：走 OpenAI 兼容的 content parts（`{"type":"image_url","image_url":{"url":"data:…"}}`）。
 *   官方中转**已经整段透传 `messages`**（`server/src/aiRelay.ts` 的 `FORWARD_FIELDS`
 *   含 `messages`，`buildUpstreamBody` 只覆盖 model / stream），所以服务端不用改。
 *   上游模型不支持视觉时，它会自己说看不到 —— 我们不假装。
 * - **文本**：读成字符串，直接拼进消息正文。
 *
 * **PDF / docx / xlsx 这一版明确不支持**：本机没有任何解析器（全仓零实现），
 * 与其做一个半吊子的解压，不如直接告诉用户「截成图片发」。
 *
 * ## 为什么要压缩
 *
 * 手机相册里随手一张就是 4–12 MB、4000px 宽。原图发上去有两个问题：
 * 一次请求几 MB（弱网直接超时），而且绝大多数模型会把长边缩到 1568px 以下 ——
 * 传过去的大部分字节是被丢掉的分辨率。这里先缩到 1600px、JPEG q=82，
 * 目标 ≤ 1 MB，视觉上对模型完全等价。
 *
 * ## 存哪
 *
 * `filesDir/ai_attach/<sha256>.jpg`，按内容寻址 —— 同一张图选两次只占一份。
 * 消息里只记路径与 mime，落盘的是「引用」而不是 base64（存档会小一个数量级）。
 */
data class AiAttachment(
    /** 本机文件路径（图片为压缩后的 jpg；文本为原文件）。 */
    val path: String,
    /** `image/jpeg` 或 `text/plain`。 */
    val mime: String,
    /** 界面显示用的名字（原文件名 / 图片取 "图片"）。 */
    val name: String = "",
    /** 文本附件的正文；图片为空。 */
    val text: String = "",
) {
    val isImage: Boolean get() = mime.startsWith("image/")
}

object AiAttachments {

    /** 单张图片压缩后的目标上限。与项目里报修上传的 8 MB 硬限不同 —— 这里更严，因为要过模型。 */
    private const val MAX_IMAGE_BYTES = 1024 * 1024

    /** 长边上限。主流视觉模型都在 1568px 左右做内部缩放，再大只是浪费带宽。 */
    private const val MAX_EDGE = 1600

    /** 文本附件的上限。再大就该让用户贴关键段落了。 */
    const val MAX_TEXT_CHARS = 60_000

    /** 认得出、也愿意收的图片类型。 */
    private val IMAGE_MIMES = setOf("image/png", "image/jpeg", "image/webp", "image/heic", "image/heif")

    fun isSupportedImage(mime: String?): Boolean = mime?.lowercase() in IMAGE_MIMES

    /**
     * 把用户选中的图片读进来、压好、落盘。
     *
     * 失败返回 null（调用方给一句「这张图读不了」），不抛 —— 选择器回来的 URI
     * 可能是刚被删掉的文件、可能是云端占位符，都会失败。
     */
    fun importImage(ctx: Context, uri: Uri): AiAttachment? = runCatching {
        val resolver = ctx.contentResolver
        val mime = resolver.getType(uri)?.lowercase().orEmpty()
        if (!isSupportedImage(mime)) return null

        val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
        resolver.openInputStream(uri)?.use { BitmapFactory.decodeStream(it, null, bounds) }
        if (bounds.outWidth <= 0 || bounds.outHeight <= 0) return null

        // inSampleSize 必须是 2 的幂（Android 的约定），先粗降到不比目标小太多，
        // 再用 createScaledBitmap 精缩到正好 1600 —— 一次到位会把小图也放大。
        var sample = 1
        var longest = maxOf(bounds.outWidth, bounds.outHeight)
        while (longest / 2 >= MAX_EDGE) {
            sample *= 2
            longest /= 2
        }

        val opts = BitmapFactory.Options().apply { inSampleSize = sample }
        val decoded = resolver.openInputStream(uri)?.use { BitmapFactory.decodeStream(it, null, opts) }
            ?: return null

        val scaled = scaleToLimit(decoded)
        val bytes = compress(scaled)
        if (scaled !== decoded) decoded.recycle()
        scaled.recycle()
        if (bytes == null || bytes.isEmpty()) return null

        val file = store(ctx, bytes)
        AiAttachment(path = file.absolutePath, mime = "image/jpeg", name = "图片")
    }.getOrNull()

    /**
     * 读一个文本文件。超过 [MAX_TEXT_CHARS] 截断并注明 —— 静默截断比报错更糟。
     *
     * **边读边数**（2.2.20）：2.2.19 是 `readText()` 整文件进内存再 `take`，
     * 选一个几十 MB 的日志就是一次 OOM。现在只读到上限那一块就停。
     *
     * 调用方**必须在后台线程**调它（见 `AiInputCard` 的选择器回调）。
     */
    fun importText(ctx: Context, uri: Uri, displayName: String): AiAttachment? = runCatching {
        val buf = CharArray(8192)
        val sb = StringBuilder()
        var truncated = false
        ctx.contentResolver.openInputStream(uri)?.use { input ->
            input.bufferedReader(Charsets.UTF_8).use { reader ->
                while (sb.length <= MAX_TEXT_CHARS) {
                    val n = reader.read(buf)
                    if (n <= 0) break
                    sb.append(buf, 0, n)
                }
                // 读满了还有下一块 → 后面确实被截掉了，而不是刚好读完
                truncated = sb.length > MAX_TEXT_CHARS || reader.read() >= 0
            }
        } ?: return null
        if (sb.isBlank()) return null
        val raw = sb.toString()
        val cut = if (truncated) {
            raw.take(MAX_TEXT_CHARS) + "\n\n（后面的内容太长，已截断）"
        } else {
            raw
        }
        AiAttachment(path = uri.toString(), mime = "text/plain", name = displayName, text = cut)
    }.getOrNull()

    /** 把一张图片转成请求体里的 parts 元素。读不到文件时返回 null（调用方跳过这张图）。 */
    fun imagePart(att: AiAttachment): JSONObject? = runCatching {
        val bytes = File(att.path).readBytes()
        if (bytes.isEmpty()) return null
        val dataUrl = "data:" + att.mime + ";base64," + Base64.encodeToString(bytes, Base64.NO_WRAP)
        JSONObject()
            .put("type", "image_url")
            .put("image_url", JSONObject().put("url", dataUrl))
    }.getOrNull()

    private fun scaleToLimit(src: Bitmap): Bitmap {
        val long = maxOf(src.width, src.height)
        if (long <= MAX_EDGE) return src
        val ratio = MAX_EDGE.toFloat() / long
        val w = (src.width * ratio).toInt().coerceAtLeast(1)
        val h = (src.height * ratio).toInt().coerceAtLeast(1)
        return Bitmap.createScaledBitmap(src, w, h, true)
    }

    /** 先按 q=86 压一次；超过 1 MB 再降到 70。两次都超就接受大一点（总比发不出去好）。 */
    private fun compress(bmp: Bitmap): ByteArray? {
        for (q in intArrayOf(86, 70)) {
            val out = java.io.ByteArrayOutputStream()
            bmp.compress(Bitmap.CompressFormat.JPEG, q, out)
            val bytes = out.toByteArray()
            if (bytes.size <= MAX_IMAGE_BYTES) return bytes
        }
        val out = java.io.ByteArrayOutputStream()
        bmp.compress(Bitmap.CompressFormat.JPEG, 60, out)
        return out.toByteArray()
    }

    /**
     * 删掉不再被任何会话引用的图片（2.2.20）。
     *
     * `ai_attach/` 是按内容寻址的，2.2.19 只写不删 —— 删会话、删附件、发出去之后文件都留着，
     * 没有任何上限，也没有给用户清理入口。引用集是**完整**的：会话消息不会被裁到「只剩用过的」
     * 为止（`AiSessionStore.MAX_MESSAGES = 2000`，压缩只影响发给模型的部分，记录本身全留），
     * 所以 `sessions` 里出现的每一条 path 都还在用。
     *
     * 在 `AiViewModel.load()` 的 IO 段里跑一次，不进热路径。
     */
    fun sweep(ctx: Context, referenced: Set<String>) {
        runCatching {
            val dir = File(ctx.filesDir, "ai_attach")
            if (!dir.isDirectory) return
            dir.listFiles()?.forEach { f ->
                if (f.isFile && f.absolutePath !in referenced) runCatching { f.delete() }
            }
        }
    }

    /** 按内容寻址落盘：同一张图反复选只存一份。 */
    private fun store(ctx: Context, bytes: ByteArray): File {
        val dir = File(ctx.filesDir, "ai_attach").apply { mkdirs() }
        val digest = MessageDigest.getInstance("SHA-256").digest(bytes)
        val name = digest.joinToString("") { "%02x".format(it) } + ".jpg"
        val file = File(dir, name)
        if (!file.exists() || file.length() != bytes.size.toLong()) file.writeBytes(bytes)
        return file
    }
}
