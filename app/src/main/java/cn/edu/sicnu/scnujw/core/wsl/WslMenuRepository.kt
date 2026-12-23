package cn.edu.sicnu.scnujw.core.wsl

import android.content.Context
import android.util.Log
import cn.edu.sicnu.scnujw.core.net.SessionManager
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import okhttp3.Request
import org.json.JSONObject
import java.io.File
import java.io.IOException

/**
 * 服务大厅目录的取数与缓存（`filesDir/wsl_menu.json`）。
 *
 * 目录本身**不涉及账号**：`menu/list` 无需鉴权、内容与登录人无关，所以缓存不按学号隔离，
 * 换号/登出也不清（清了只是白跑一次网络）。有效期 1 天：菜单变更不频繁，但也不能长期钉死——
 * 校方随时可能下线/新增入口。
 *
 * 失败时返回缓存的旧目录（哪怕过期）：进不了服务大厅比看着昨天的入口难受得多。
 */
object WslMenuRepository {
    private const val TAG = "WslMenu"
    private const val URL = "https://saas-api.sicnu.edu.cn/api/wap/vcard/menu/list"
    private const val FILE = "wsl_menu.json"
    private const val TTL_MS = 24L * 60 * 60 * 1000

    @Volatile private var memory: List<WslMenuCategory>? = null

    /** 已解析好的目录（内存 → 磁盘）。给「点进去后找不到条目」的兜底查表用。 */
    fun cached(context: Context): List<WslMenuCategory>? {
        memory?.let { return it }
        val raw = readFile(context) ?: return null
        val list = runCatching { WslMenuParser.parse(raw.body) }.getOrNull() ?: return null
        memory = list
        return list
    }

    fun findItem(context: Context, id: Int): WslMenuItem? = cached(context)
        ?.asSequence()
        ?.flatMap { it.items.asSequence() }
        ?.firstOrNull { it.id == id }

    /**
     * @param force 手动刷新（页头刷新按钮）；否则 24h 内直接用缓存
     * @return 成功时是新目录；失败时是旧缓存（可能 null）
     */
    suspend fun load(context: Context, force: Boolean = false): Result<List<WslMenuCategory>> =
        withContext(Dispatchers.IO) {
            val file = readFile(context)
            if (!force && file != null && System.currentTimeMillis() - file.fetchedAt < TTL_MS) {
                WslMenuParser.parse(file.body).takeIf { it.isNotEmpty() }?.let {
                    memory = it
                    return@withContext Result.success(it)
                }
            }
            runCatching {
                val raw = fetch()
                writeFile(context, raw)
                WslMenuParser.parse(raw).also { memory = it }
            }.recoverCatching { e ->
                val stale = file?.let { WslMenuParser.parse(it.body) }?.takeIf { it.isNotEmpty() }
                if (stale != null) {
                    Log.w(TAG, "取目录失败，用缓存兜底: ${e.javaClass.simpleName}")
                    memory = stale
                    stale
                } else {
                    throw e
                }
            }
        }

    private fun fetch(): String {
        val req = Request.Builder()
            .url(URL)
            .header("tenantCode", WslMenuParser.TENANT_CODE)
            .header("Accept", "application/json")
            .build()
        SessionManager.followClient.newCall(req).execute().use { resp ->
            if (!resp.isSuccessful) throw IOException("HTTP ${resp.code}")
            val body = resp.body?.string().orEmpty()
            if (body.isBlank()) throw IOException("空响应")
            // 解析一次当校验：拿到的不是预期结构就别写盘，免得把坏数据缓存一整天
            if (WslMenuParser.parse(body).isEmpty()) throw IOException("目录为空")
            return body
        }
    }

    private class Cached(val body: String, val fetchedAt: Long)

    private fun file(context: Context) = File(context.filesDir, FILE)

    private fun readFile(context: Context): Cached? {
        val f = file(context)
        if (!f.isFile) return null
        return runCatching {
            val o = JSONObject(f.readText())
            Cached(o.getString("body"), o.optLong("fetchedAt"))
        }.getOrNull()
    }

    private fun writeFile(context: Context, body: String) {
        runCatching {
            // 存原文而不是解析结果：解析规则改进后不用等接口再变一次
            val o = JSONObject().put("fetchedAt", System.currentTimeMillis()).put("body", body)
            file(context).writeText(o.toString())
        }.onFailure { Log.w(TAG, "写缓存失败: ${it.javaClass.simpleName}") }
    }
}
