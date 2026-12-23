package cn.edu.sicnu.scnujw.core.jw

import cn.edu.sicnu.scnujw.core.diag.Diag
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.IOException
import java.util.Base64

/**
 * 打印证明取页：GET 首屏 → 必要时一次回发 → 图片内联 → 离线 HTML。
 *
 * 关键约束（都来自服务端行为，别改成「更聪明」的写法）：
 * - 只用**一次** POST，`__EVENTTARGET` 取第一个值发生变化的筛选控件，其余筛选值作为普通字段一并提交；
 *   实测服务端只处理 target 控件，多改的筛选项不保证生效，所以必须在响应里回读真值。
 * - `selected` 一律取最终页面 `option[selected]`，不是请求参数：服务端会忽略部分筛选并回显旧值，
 *   按请求参数回填下拉会让界面显示一个并未生效的学期。
 * - 图片**逐个串行**下载：教务是 ASP.NET Session，一个请求全程占住会话锁，并发下载只会互相排队到超时。
 * - 单张图片失败不拖垮整页（水印同理），只在 notices 里说明，预览仍可用。
 */
suspend fun JwClient.fetchProofPage(
    proof: SchoolProof,
    selection: Map<String, String> = emptyMap(),
): SelfPrintPage = withContext(Dispatchers.IO) {
    val baseUrl = "http://202.115.194.60/${proof.path}"
    var doc = get(proof.path)
    var parsed = SelfPrintParser.parse(doc.html(), baseUrl)

    // ① 校验请求参数：key 必须对应当前页面真实控件，value 必须在该控件 option 里。
    // 只记控件名与路径，不记值（值可能来自上层状态，没有诊断价值）。
    selection.forEach { (name, value) ->
        val filter = parsed.filters.firstOrNull { it.name == name }
        if (filter == null) {
            Diag.recordEvent("parse", "证明筛选参数无对应控件：${proof.path}")
        } else if (filter.options.none { it.value == value }) {
            Diag.recordEvent("parse", "证明筛选值不在选项内：${proof.path}（${filter.name}）")
        }
    }

    // 非法值回退到服务端当前选中值，保证 extraFields 里每个控件都有合法值
    val wanted = parsed.filters.associate { f ->
        val raw = selection[f.name]
        val value = if (raw != null && f.options.any { it.value == raw }) raw else f.selected
        f.name to value
    }

    // ② 第一个变化的筛选才当 __EVENTTARGET；没有变化就不回发（GET 首屏即最终页）
    val target = parsed.filters.firstOrNull { wanted[it.name] != it.selected }
    if (target != null) {
        doc = postBack(
            proof.path,
            doc,
            target.name,
            extraFields = parsed.filters.associate { it.name to (wanted[it.name] ?: it.selected) },
            slow = true,
        )
        parsed = SelfPrintParser.parse(doc.html(), baseUrl)
    }

    // ③ 下拉选中项以响应为准（服务端可能忽略本次筛选）
    val selected = parsed.filters.associate { it.name to it.selected }

    if (parsed.empty) {
        return@withContext SelfPrintPage(
            html = "",
            baseUrl = baseUrl,
            filters = parsed.filters,
            selected = selected,
            landscape = parsed.landscape,
            empty = true,
            notices = emptyList(),
        )
    }

    suspend fun loadImage(img: ProofImage): String? = try {
        val bin = getBinary(img.path, SelfPrintParser.MAX_IMAGE_BYTES)
        val mime = proofImageMime(bin.contentType)
            ?: throw IOException("校方图片类型不支持")
        "data:$mime;base64," + Base64.getEncoder().encodeToString(bin.bytes)
    } catch (e: CancellationException) {
        // 取消必须原样上抛，否则离页会继续占着会话锁把其他模块拖到超时
        throw e
    } catch (e: Exception) {
        Diag.recordEvent("parse", "证明图片不可用：${img.path}（${e.javaClass.simpleName}）")
        null
    }

    val images = linkedMapOf<String, String>()
    var failedImages = 0
    for (img in parsed.images) {
        val data = loadImage(img)
        if (data == null) failedImages++ else images[img.path] = data
    }
    val watermark = parsed.watermark?.let { loadImage(it) }

    val notices = buildList {
        if (!parsed.directionDetected) add("未能识别纸张方向，已按纵向预览。")
        if (failedImages > 0) add("部分图片未能加载，已省略。")
        if (parsed.watermarkExpected && watermark == null) add("水印未能加载，预览不含水印。")
    }

    SelfPrintPage(
        html = SelfPrintParser.renderOffline(parsed, images, watermark),
        baseUrl = baseUrl,
        filters = parsed.filters,
        selected = selected,
        landscape = parsed.landscape,
        empty = false,
        notices = notices,
    )
}

/**
 * 只接受 png/jpeg/gif：服务端偶尔把 jpg 写成 image/jpg，统一归一为 image/jpeg，
 * 否则 WebView 的 data: URL 会因类型不被识别而不渲染。
 */
private fun proofImageMime(contentType: String?): String? =
    when (contentType?.substringBefore(';')?.trim()?.lowercase()) {
        "image/png" -> "image/png"
        "image/jpeg", "image/jpg" -> "image/jpeg"
        "image/gif" -> "image/gif"
        else -> null
    }
