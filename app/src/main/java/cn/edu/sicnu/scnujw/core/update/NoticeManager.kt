package cn.edu.sicnu.scnujw.core.update

import android.content.Context
import android.util.Log
import cn.edu.sicnu.scnujw.BuildConfig
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.withContext
import okhttp3.OkHttpClient
import okhttp3.Request
import java.io.IOException
import java.util.concurrent.TimeUnit

/**
 * 应用内通知：从更新清单同目录拉 `notices.json`，按本机版本过滤，过滤掉已读 ID。
 *
 * 设计边界：
 *  - **只读**：不向服务器上传设备号、学号或阅读状态；已读只存本机 `scnu_notices`；
 *  - **一次启动拉一次**：不轮询、不后台定时；失败静默，下次启动再试；
 *  - **与更新清单同源**：`latest.json` 换成 `notices.json`，不新增构建配置项；
 *    多个清单地址（逗号分隔）全部尝试，按 id 去重。
 */
object NoticeManager {
    private const val TAG = "Notice"
    private const val PREFS = "scnu_notices"
    private const val KEY_SEEN = "seen_ids"
    private const val MAX_SEEN = 200

    private val client: OkHttpClient by lazy {
        OkHttpClient.Builder()
            .connectTimeout(6, TimeUnit.SECONDS)
            .readTimeout(10, TimeUnit.SECONDS)
            .build()
    }

    /** `https://host/path/latest.json` → `https://host/path/notices.json`。 */
    internal fun noticeUrls(): List<String> = UpdateManager.manifestUrls()
        .mapNotNull { manifest ->
            val clean = manifest.substringBefore('?').substringBefore('#')
            val slash = clean.lastIndexOf('/')
            if (slash <= "https://".length) {
                null
            } else {
                clean.substring(0, slash + 1) + "notices.json"
            }
        }
        .distinct()

    /**
     * 拉取当前版本可见、且本机还没读过（没点过「知道了」）的通知。
     *
     * 三通道**并发**拉取（单个 10s 超时，总耗时不再叠加），按 id 合并：
     * CloudBase 优先，Azure/Gitee 只补 CloudBase 没有的通知。任何一个失败都静默跳过。
     */
    suspend fun loadUnread(ctx: Context): List<AppNotice> = withContext(Dispatchers.IO) {
        val urls = noticeUrls()
        if (urls.isEmpty()) return@withContext emptyList()

        val merged = LinkedHashMap<String, AppNotice>()
        coroutineScope {
            urls.map { url ->
                async {
                    try {
                        fetch(UpdateManager.withNonce(url))
                    } catch (e: kotlinx.coroutines.CancellationException) {
                        throw e
                    } catch (e: Exception) {
                        Log.d(TAG, "通知拉取失败（${url.take(48)}…）: ${e.javaClass.simpleName}")
                        null
                    }
                }
            }.awaitAll().forEach { list ->
                list.orEmpty().forEach { notice -> merged.putIfAbsent(notice.id, notice) }
            }
        }
        if (merged.isEmpty()) return@withContext emptyList()

        val active = AppNotice.activeFor(
            notices = merged.values.toList(),
            versionCode = BuildConfig.VERSION_CODE.toLong(),
            nowSeconds = System.currentTimeMillis() / 1000L,
        )
        val seen = seenIds(ctx)
        active.filterNot { it.id in seen }
    }

    /** 用户点过「知道了」/「打开链接」后把 ID 记到本机；最多保留 200 条。 */
    fun markSeen(ctx: Context, id: String) {
        if (id.isBlank()) return
        val prefs = ctx.applicationContext.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
        val current = prefs.getStringSet(KEY_SEEN, emptySet()).orEmpty().toMutableSet()
        if (!current.add(id)) return
        val trimmed = current.toList().takeLast(MAX_SEEN).toSet()
        prefs.edit().putStringSet(KEY_SEEN, trimmed).apply()
    }

    private fun seenIds(ctx: Context): Set<String> =
        ctx.applicationContext.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
            .getStringSet(KEY_SEEN, emptySet())
            .orEmpty()

    private fun fetch(url: String): List<AppNotice> {
        val req = Request.Builder()
            .url(url)
            .header("Cache-Control", "no-cache, no-store")
            .header("Pragma", "no-cache")
            .header("Accept", "application/json")
            .build()
        client.newCall(req).execute().use { resp ->
            if (!resp.isSuccessful) throw IOException("HTTP ${resp.code}")
            val body = resp.body ?: return emptyList()
            val length = body.contentLength()
            if (length > AppNotice.MAX_BYTES) throw IOException("通知文件过大")
            val bytes = body.bytes()
            if (bytes.size > AppNotice.MAX_BYTES) throw IOException("通知文件过大")
            return AppNotice.parseList(bytes.toString(Charsets.UTF_8))
        }
    }
}
