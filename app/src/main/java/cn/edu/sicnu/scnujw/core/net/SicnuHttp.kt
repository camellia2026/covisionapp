package cn.edu.sicnu.scnujw.core.net

import android.util.Log
import cn.edu.sicnu.scnujw.BuildConfig
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.Response

/**
 * 手动跟随重定向：每一跳都把 `http://<子域>.sicnu.edu.cn` 升级成 https。
 *
 * 不能只靠 `followRedirects(true)` + interceptor：OkHttp 的 `ConnectInterceptor`
 * 在 network interceptor 之前就建连并做明文检查，重定向目标若是 http 会直接
 * `CLEARTEXT communication not permitted`（debug 全局允许明文，所以只在 release 复现）。
 * 这里把 `followRedirects` 关掉，自己解析 Location，先升级再发下一跳。
 *
 * 只用于 GET 链（登录落地 / 桥接页 / 门户页面）；遇到 303 也不改方法，够用即可。
 */
fun OkHttpClient.executeUpgrading(request: Request, maxRedirects: Int = 5): Response {
    var current = request.upgraded()
    var hops = 0
    while (true) {
        val response = newCall(current).execute()
        if (BuildConfig.DEBUG) {
            // 只打 scheme/host/path：query 里可能有桥接 user token。
            val url = response.request.url
            Log.d("HttpUpgrade", "${response.code} ${url.scheme}://${url.host}${url.encodedPath}")
        }
        if (response.code !in 300..399 || hops >= maxRedirects) return response
        val location = response.header("Location") ?: return response
        val next = response.request.url.resolve(location) ?: return response
        response.close()
        current = current.newBuilder().url(next).build().upgraded()
        hops++
    }
}

/** 同域 http 一律走 https；其余原样。 */
fun Request.upgraded(): Request {
    val url = this.url
    return if (url.scheme == "http" && url.host.endsWith("sicnu.edu.cn")) {
        newBuilder().url(url.newBuilder().scheme("https").build()).build()
    } else {
        this
    }
}
