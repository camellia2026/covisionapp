package cn.edu.sicnu.scnujw.ui.wsl.apps

import android.Manifest
import android.content.Context
import android.content.pm.PackageManager
import android.location.Location
import android.location.LocationListener
import android.location.LocationManager
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import androidx.core.content.ContextCompat
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.withContext
import kotlin.coroutines.resume
import kotlin.math.asin
import kotlin.math.cos
import kotlin.math.pow
import kotlin.math.sin
import kotlin.math.sqrt

/**
 * 座位签到用的定位。
 *
 * 座位接口**不上送经纬度**，只上送一个 `Range`（人↔座位距离，米），服务端拿它和 200 米比。
 * 官方 H5 在首页写死 `10`、签退写死 `1111`（等于跳过校验）；这里按接口语义**如实计算**，
 * 超出半径就让服务端拒——不做「假装在座位旁边」那种事。
 */
internal fun hasLocationPermission(ctx: Context): Boolean =
    ContextCompat.checkSelfPermission(ctx, Manifest.permission.ACCESS_FINE_LOCATION) ==
        PackageManager.PERMISSION_GRANTED ||
        ContextCompat.checkSelfPermission(ctx, Manifest.permission.ACCESS_COARSE_LOCATION) ==
        PackageManager.PERMISSION_GRANTED

/** 取一次当前位置；先看最近 5 分钟的缓存，拿不到才真正申请一次更新（8 秒超时） */
internal suspend fun currentLocation(ctx: Context, timeoutMs: Long = 8_000): Location? =
    withContext(Dispatchers.Main.immediate) {
        if (!hasLocationPermission(ctx)) return@withContext null
        val lm = ctx.getSystemService(Context.LOCATION_SERVICE) as? LocationManager
            ?: return@withContext null

        val now = System.currentTimeMillis()
        val last = listOf(
            LocationManager.GPS_PROVIDER,
            LocationManager.NETWORK_PROVIDER,
            LocationManager.PASSIVE_PROVIDER,
        ).mapNotNull { p -> runCatching { lm.getLastKnownLocation(p) }.getOrNull() }
            .maxByOrNull { it.time }
        if (last != null && now - last.time < 5 * 60_000) return@withContext last

        suspendCancellableCoroutine { cont ->
            val listener = object : LocationListener {
                override fun onLocationChanged(location: Location) {
                    if (cont.isActive) cont.resume(location)
                    runCatching { lm.removeUpdates(this) }
                }

                override fun onProviderEnabled(provider: String) = Unit
                override fun onProviderDisabled(provider: String) = Unit

                @Deprecated("Android 29 起废弃，仅为兼容 minSdk 26 保留")
                override fun onStatusChanged(provider: String?, status: Int, extras: Bundle?) = Unit
            }
            runCatching {
                lm.requestLocationUpdates(LocationManager.NETWORK_PROVIDER, 0L, 0f, listener, Looper.getMainLooper())
                lm.requestLocationUpdates(LocationManager.GPS_PROVIDER, 0L, 0f, listener, Looper.getMainLooper())
            }
            val handler = Handler(Looper.getMainLooper())
            val timeout = Runnable {
                if (cont.isActive) cont.resume(null)
                runCatching { lm.removeUpdates(listener) }
            }
            handler.postDelayed(timeout, timeoutMs)
            cont.invokeOnCancellation {
                handler.removeCallbacks(timeout)
                runCatching { lm.removeUpdates(listener) }
            }
        }
    }

/** 球面距离（米）。座位坐标来自预约记录里的 `Longitude`/`Latitude`。 */
internal fun distanceMeters(lat1: Double, lon1: Double, lat2: Double, lon2: Double): Double {
    val r = 6_371_000.0
    val dLat = Math.toRadians(lat2 - lat1)
    val dLon = Math.toRadians(lon2 - lon1)
    val a = sin(dLat / 2).pow(2) +
        cos(Math.toRadians(lat1)) * cos(Math.toRadians(lat2)) * sin(dLon / 2).pow(2)
    return 2 * r * asin(sqrt(a))
}
