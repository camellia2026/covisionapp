package cn.edu.sicnu.scnujw.ui.wsl.apps

import android.graphics.BitmapFactory
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import cn.edu.sicnu.scnujw.core.net.SessionManager
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import okhttp3.Request
import java.util.Collections

/**
 * 报修/服务监督里的图片缩略图。
 *
 * 项目没有图片库（只有 okhttp），这里就着一个很小的内存 LRU 手写：列表里的图 80dp、
 * 详情里 96dp，够看清「有没有图、大概是什么」。不写磁盘缓存——这两处的图都是私人照片，
 * 落盘反而要额外的清理与脱敏口径。
 */
@Composable
internal fun RemoteThumb(url: String, size: Dp = 80.dp, modifier: Modifier = Modifier) {
    var bitmap by remember(url) { mutableStateOf<ImageBitmap?>(null) }
    LaunchedEffect(url) { bitmap = ImageCache.load(url) }
    Box(
        modifier
            .size(size)
            .clip(RoundedCornerShape(8.dp))
            .background(androidx.compose.material3.MaterialTheme.colorScheme.surfaceVariant),
    ) {
        bitmap?.let {
            Image(it, contentDescription = null, modifier = Modifier.fillMaxSize(), contentScale = ContentScale.Crop)
        }
    }
}

private object ImageCache {
    private const val MAX = 24
    private val lru: MutableMap<String, ImageBitmap> = Collections.synchronizedMap(
        object : LinkedHashMap<String, ImageBitmap>(8, 0.75f, true) {
            override fun removeEldestEntry(eldest: MutableMap.MutableEntry<String, ImageBitmap>?): Boolean =
                size > MAX
        }
    )

    suspend fun load(url: String): ImageBitmap? = withContext(Dispatchers.IO) {
        lru[url]?.let { return@withContext it }
        val bitmap = runCatching {
            val req = Request.Builder().url(url).build()
            SessionManager.followClient.newCall(req).execute().use { resp ->
                if (!resp.isSuccessful) return@use null
                val bytes = resp.body?.bytes() ?: return@use null
                BitmapFactory.decodeByteArray(bytes, 0, bytes.size)?.asImageBitmap()
            }
        }.getOrNull()
        if (bitmap != null) lru[url] = bitmap
        bitmap
    }
}
