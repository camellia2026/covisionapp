package cn.edu.sicnu.scnujw.ui.print

import android.content.ContentValues
import android.content.Context
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.Picture
import android.graphics.Rect
import android.graphics.pdf.PdfDocument
import android.net.Uri
import android.os.Build
import android.os.Environment
import android.provider.MediaStore
import android.util.Log
import android.view.View
import android.webkit.WebView
import androidx.annotation.RequiresApi
import androidx.core.content.FileProvider
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.ByteArrayOutputStream
import java.io.File
import java.io.FileOutputStream
import java.io.IOException

/**
 * 证明页导出 A4 单页 PDF。
 *
 * 版式遵循 iSicnu 的单页规则，但缩放基准必须是正文而不是 Picture：
 *  - `capturePicture()` 只能拿软件层的 Picture，所以截图前强制 LAYER_TYPE_SOFTWARE；
 *  - `capturePicture()` 的尺寸是 WebView 视口，不是正文。`loadWithOverviewMode` 把 1060px
 *    的页面缩到屏宽后，视口在 Picture 坐标系里比正文高出一大截（成绩证明实测 2.4 倍），
 *    直接按 Picture 尺寸算 scale 会把正文连同空白一起缩小，正文只剩四成；
 *  - 因此先把 Picture 半分辨率光栅化，量出非白包围盒，只按正文尺寸缩放；空白不参与排版；
 *  - 2x 位图 + `translate(pw - w*scale, 28)` + `scale(scale*2)`：位移量 28 是位图像素，
 *    整张位图再缩一半画进页面，落到 PDF 是上下各 14pt、水平居中；高度限死时左右留白更大。
 *    这不是居中失败，别改成 28pt 或别的位移；
 *  - 只出单页：超长成绩单整体缩小塞进一页，不分页（原版同此）。
 */
object ProofPdf {
    private const val TAG = "ProofPdf"
    private const val NOT_READY = "预览未就绪，请稍后再试。"
    private const val SAVE_FAILED = "保存失败，请重试。"
    private const val FALLBACK_NAME = "证明"

    /** A4 的上下排版余量（pt）；正文始终水平居中 */
    private const val MARGIN = 14f

    /** 量白边时的降采样倍数：1/2 分辨率足够找到正文外框，内存只有 1:1 的四分之一 */
    private const val INK_DIVISOR = 2

    /** 判白阈值：任一通道低于它就算墨迹（表格线是浅灰，阈值不能太高） */
    private const val INK_THRESHOLD = 250

    // 文件名里不能出现的字符；换行/制表符一并去掉，避免 MediaStore 或文件系统吃名字
    private val BAD_NAME_CHARS = Regex("""[\\/:*?"<>|\r\n\t]""")

    sealed interface Result {
        /** uri 指向实际落盘的那份文件，供界面「打开」直接使用（路径由本类决定，调用方不判断版本） */
        data class Success(val message: String, val uri: Uri) : Result
        data class Failure(val message: String) : Result
    }

    @Suppress("DEPRECATION") // capturePicture 自 API 23 标记 deprecated，但离线页只有它拿到整页 Picture
    suspend fun save(
        context: Context,
        webView: WebView,
        title: String,
        landscape: Boolean,
    ): Result {
        return try {
            val pic = withContext(Dispatchers.Main) {
                webView.setLayerType(View.LAYER_TYPE_SOFTWARE, null)
                webView.capturePicture()
            }
            if (pic == null || pic.width <= 0 || pic.height <= 0) return Result.Failure(NOT_READY)

            val name = fileNameOf(title)
            val written = withContext(Dispatchers.IO) {
                val bytes = renderA4(pic, landscape)
                // API 29 走 MediaStore（公开 Download，卸载后仍保留）；26–28 只能落应用私有
                // 下载目录，且不申请存储权限
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                    writeToMediaStore(context, name, bytes)
                } else {
                    writeToAppDownloads(context, name, bytes)
                }
            }
            Result.Success(written.first, written.second)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            // 技术细节只进 logcat；Exception.message 可能是英文/空串，不能进界面
            Log.w(TAG, "保存证明 PDF 失败: ${e.javaClass.simpleName}", e)
            Result.Failure(SAVE_FAILED)
        }
    }

    /** 只把 Picture 里的正文画进 PdfDocument 并序列化；位图/文档的生命周期都在这里收口 */
    private fun renderA4(pic: Picture, landscape: Boolean): ByteArray {
        val pw = if (landscape) 842 else 595
        val ph = if (landscape) 595 else 842
        // 缩放基准是正文包围盒，不是 Picture：视口空白不能参与排版
        val ink = measureInk(pic)
        val scale = minOf(
            (pw - 2 * MARGIN) / ink.width().toFloat(),
            (ph - 2 * MARGIN) / ink.height().toFloat(),
        )
        val bmp = Bitmap.createBitmap(pw * 2, ph * 2, Bitmap.Config.ARGB_8888)
        val pdf = PdfDocument()
        try {
            val canvas = Canvas(bmp)
            canvas.drawColor(Color.WHITE)
            // bmp 是页面的 2 倍：位移按位图像素写，落到 PDF 就是水平居中 + 上下 14pt
            canvas.translate(pw - ink.width() * scale, MARGIN * 2)
            canvas.scale(scale * 2f, scale * 2f)
            // 裁掉包围盒之外的白边，再按包围盒原点落笔
            canvas.translate(-ink.left.toFloat(), -ink.top.toFloat())
            canvas.drawPicture(pic)

            val page = pdf.startPage(PdfDocument.PageInfo.Builder(pw, ph, 1).create())
            page.canvas.drawBitmap(bmp, null, Rect(0, 0, pw, ph), Paint(Paint.FILTER_BITMAP_FLAG))
            pdf.finishPage(page)

            return ByteArrayOutputStream().use { out ->
                pdf.writeTo(out)
                out.toByteArray()
            }
        } finally {
            bmp.recycle()
            pdf.close()
        }
    }

    /**
     * 量出 Picture 里非白像素的包围盒（单位：Picture 像素，与 WebView 视口的设备像素一致）。
     *
     * `capturePicture()` 返回的是 WebView 视口：overview 缩放后视口在画面坐标系里比正文高
     * 出一截，空白全在 Picture 内。只取正文包围盒，缩放才不会被空白拖小。
     * 半分辨率足够找出表格外框；整张全白时退回整张 Picture，保证返回非空矩形。
     */
    private fun measureInk(pic: Picture): Rect {
        val w = (pic.width + INK_DIVISOR - 1) / INK_DIVISOR
        val h = (pic.height + INK_DIVISOR - 1) / INK_DIVISOR
        val raster = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888)
        return try {
            Canvas(raster).apply {
                drawColor(Color.WHITE)
                scale(1f / INK_DIVISOR, 1f / INK_DIVISOR)
                drawPicture(pic)
            }
            val ink = inkBounds(raster)
            if (ink == null) {
                Rect(0, 0, pic.width, pic.height)
            } else {
                Rect(
                    (ink.left * INK_DIVISOR).coerceAtMost(pic.width),
                    (ink.top * INK_DIVISOR).coerceAtMost(pic.height),
                    (ink.right * INK_DIVISOR).coerceAtMost(pic.width),
                    (ink.bottom * INK_DIVISOR).coerceAtMost(pic.height),
                )
            }
        } finally {
            raster.recycle()
        }
    }

    /** 逐行扫描第一个/最后一个非白像素，返回 [left, top, right, bottom)；整张全白返回 null */
    private fun inkBounds(bitmap: Bitmap): Rect? {
        val w = bitmap.width
        val h = bitmap.height
        val row = IntArray(w)
        var left = w
        var right = -1
        var top = -1
        var bottom = -1
        for (y in 0 until h) {
            bitmap.getPixels(row, 0, w, 0, y, w, 1)
            var rowLeft = -1
            var rowRight = -1
            for (x in 0 until w) {
                if (isInk(row[x])) {
                    if (rowLeft < 0) rowLeft = x
                    rowRight = x
                }
            }
            if (rowRight >= 0) {
                if (top < 0) top = y
                bottom = y + 1
                if (rowLeft < left) left = rowLeft
                if (rowRight >= right) right = rowRight + 1
            }
        }
        return if (right < 0) null else Rect(left, top, right, bottom)
    }

    private fun isInk(color: Int): Boolean {
        val r = (color shr 16) and 0xFF
        val g = (color shr 8) and 0xFF
        val b = color and 0xFF
        return r < INK_THRESHOLD || g < INK_THRESHOLD || b < INK_THRESHOLD
    }

    @RequiresApi(Build.VERSION_CODES.Q)
    private fun writeToMediaStore(context: Context, name: String, bytes: ByteArray): Pair<String, Uri> {
        val resolver = context.contentResolver
        val values = ContentValues().apply {
            put(MediaStore.MediaColumns.DISPLAY_NAME, name)
            put(MediaStore.MediaColumns.MIME_TYPE, "application/pdf")
            put(MediaStore.MediaColumns.RELATIVE_PATH, Environment.DIRECTORY_DOWNLOADS)
            put(MediaStore.MediaColumns.IS_PENDING, 1)
        }
        val uri = resolver.insert(MediaStore.Downloads.EXTERNAL_CONTENT_URI, values)
            ?: throw IOException("无法创建 PDF")
        try {
            val out = resolver.openOutputStream(uri) ?: throw IOException("无法写入 PDF")
            out.use { it.write(bytes) }
            val done = ContentValues().apply { put(MediaStore.MediaColumns.IS_PENDING, 0) }
            // update 必须恰好命中 1 行，否则文件停留在 pending 态、相册/文件管理器看不到
            if (resolver.update(uri, done, null, null) != 1) throw IOException("无法完成 PDF")
        } catch (e: Exception) {
            runCatching { resolver.delete(uri, null, null) } // 回滚半成品，避免留下 0 字节 PDF
            throw e
        }
        // 返回实际插入的 uri：提示文案仍用请求名，但「打开」必须指向真正落盘的那份
        return "已保存到 Download/$name" to uri
    }

    private fun writeToAppDownloads(context: Context, name: String, bytes: ByteArray): Pair<String, Uri> {
        // 回退目录放在 filesDir/Download 而不是 filesDir 根：FileProvider 只需暴露这一个子目录
        val dir = context.getExternalFilesDir(Environment.DIRECTORY_DOWNLOADS)
            ?: File(context.filesDir, Environment.DIRECTORY_DOWNLOADS)
        if (!dir.exists()) dir.mkdirs()
        val file = uniqueFile(dir, name)
        FileOutputStream(file).use { it.write(bytes) }
        val uri = FileProvider.getUriForFile(context, "${context.packageName}.fileprovider", file)
        return "已保存到应用下载目录/${file.name}" to uri
    }

    /** 竖/横版同名的第二份开始追加 " (2)"，与系统下载器习惯一致 */
    private fun uniqueFile(dir: File, name: String): File {
        var file = File(dir, name)
        if (!file.exists()) return file
        val base = name.removeSuffix(".pdf")
        var index = 2
        while (file.exists()) {
            file = File(dir, "$base ($index).pdf")
            index++
        }
        return file
    }

    private fun fileNameOf(title: String): String {
        val cleaned = title.replace(BAD_NAME_CHARS, "").trim()
        return (cleaned.ifEmpty { FALLBACK_NAME }) + ".pdf"
    }
}
