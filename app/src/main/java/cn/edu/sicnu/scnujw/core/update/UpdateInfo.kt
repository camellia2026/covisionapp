package cn.edu.sicnu.scnujw.core.update

import org.json.JSONArray
import org.json.JSONObject

/**
 * 人工下载入口：只接受 https 链接。
 *
 * 2.2.22：网盘（蓝奏云 / 夸克）与 Gitee 三个字段全部删除。App 不解析网盘、不自动下载、
 * 不自动安装，而网盘页面还有提取码与人机验证，它们从来就是最容易失效的那一个入口。
 * 现在只保留两个真正能点开的地方：通用下载页与 GitHub Release。
 */
data class ManualLinks(
    val page: String? = null,
    /** GitHub Release 页面（公开仓库）：自建服务器下载不通时的人工入口 */
    val github: String? = null,
) {
    val isEmpty: Boolean
        get() = page == null && github == null
}

/**
 * 服务端下发的更新清单（`GET /latest.json`）。
 *
 * 清单只负责「有没有新版本、去哪下、改了啥」；**是否可信由 APK 签名决定**——
 * 下载完成后会核对「包名 + versionCode + 签名与已安装应用一致」，
 * 因此清单被篡改最多让用户看到假文案，装不上别人的包。
 *
 * 字段（除 versionCode/url 外均可省）：
 * ```json
 * {
 *   "versionCode": 3,
 *   "versionName": "1.1",
 *   "url": "https://host/app-1.1.apk",
 *   "sha256": "…64 hex…",
 *   "size": 14474272,
 *   "notes": ["修复…", "新增…"],
 *   "force": false,
 *   "minSupportedVersionCode": 0,
 *   "ticketUrl": "https://host/v1/update-ticket",
 *   "urls": ["https://cos.example/app-1.1.apk"],
 *   "manual": {
 *     "page": "https://host/",
 *     "github": "https://github.com/<owner>/<repo>/releases"
 *   }
 * }
 * ```
 *
 * `ticketUrl`（兼容字段）：**当前客户端已忽略**，始终直接下载 `url`。
 * 2026-11-08 起服务端清单也不再下发该字段；保留解析只为兼容旧清单。
 * `urls`：APK 备用镜像（仅接受 https），下载失败按顺序换下一个；服务端可随时加
 * 腾讯云 COS / 其它镜像，不需要发新版客户端。`manual`：更新失败弹窗里的人工下载入口（`page` / `github`）。
 */
data class UpdateInfo(
    val versionCode: Long,
    val versionName: String,
    val url: String,
    val sha256: String?,
    val sizeBytes: Long,
    val notes: List<String>,
    val force: Boolean,
    val minSupportedVersionCode: Long,
    /** 取票端点；null = 直接下载 `url`（旧部署或人工镜像） */
    val ticketUrl: String? = null,
    /** APK 备用镜像（仅 https）；`url` 永远排第一 */
    val urls: List<String> = emptyList(),
    /** 人工下载入口（更新失败时展示）；客户端不内置任何地址，全部由清单下发 */
    val manual: ManualLinks? = null,
) {
    /** 实际下载顺序：清单 `url` 优先，再试 `urls` 里的 https 镜像。 */
    val downloadUrls: List<String>
        get() = (listOf(url) + urls).distinct()

    companion object {
        /** 清单体上限：正常不到 1KB，超过这个尺寸按异常处理（不把大块文本读进内存） */
        const val MAX_BYTES = 64 * 1024

        fun parse(json: String): UpdateInfo {
            val o = JSONObject(json)
            val code = o.optLong("versionCode", 0L)
            require(code > 0L) { "清单缺少 versionCode" }
            val url = o.optString("url").trim()
            require(url.startsWith("https://") || url.startsWith("http://")) {
                "清单里的下载地址无效"
            }
            return UpdateInfo(
                versionCode = code,
                versionName = o.optString("versionName").trim().ifBlank { code.toString() },
                url = url,
                sha256 = o.optString("sha256").trim().lowercase().takeIf { it.isNotEmpty() },
                sizeBytes = o.optLong("size", 0L),
                notes = notesOf(o),
                force = o.optBoolean("force", false),
                minSupportedVersionCode = o.optLong("minSupportedVersionCode", 0L),
                ticketUrl = o.optString("ticketUrl").trim()
                    .takeIf { it.startsWith("https://") || it.startsWith("http://") },
                urls = urlsOf(o),
                manual = manualOf(o),
            )
        }

        /** 备用镜像：只收 https（release 不允许明文），去重、最多 6 个。 */
        private fun urlsOf(o: JSONObject): List<String> {
            val arr = o.optJSONArray("urls") ?: return emptyList()
            return (0 until arr.length())
                .map { arr.optString(it).trim() }
                .filter { it.startsWith("https://") }
                .distinct()
                .take(6)
        }

        /** `manual`：任何一项缺失都不影响其它项；全空时返回 null（退回客户端内置地址）。 */
        private fun manualOf(o: JSONObject): ManualLinks? {
            val m = o.optJSONObject("manual") ?: return null
            fun https(key: String): String? =
                m.optString(key).trim().takeIf { it.startsWith("https://") }
            val links = ManualLinks(
                page = https("page"),
                github = https("github"),
            )
            return links.takeUnless { it.isEmpty }
        }

        /** notes 允许是数组，也允许是整段多行文本；去掉常见项目符号，最多 12 条 */
        private fun notesOf(o: JSONObject): List<String> {
            val raw = o.opt("notes") ?: return emptyList()
            val items = if (raw is JSONArray) {
                List(raw.length()) { raw.optString(it) }
            } else {
                raw.toString().split('\n')
            }
            return items
                .map { it.trim().trimStart('-', '*', '·', '•').trim() }
                .filter { it.isNotEmpty() }
                .take(12)
        }
    }
}
