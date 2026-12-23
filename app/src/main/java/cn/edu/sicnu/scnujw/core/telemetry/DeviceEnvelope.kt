package cn.edu.sicnu.scnujw.core.telemetry

import android.content.Context
import android.os.Build
import cn.edu.sicnu.scnujw.BuildConfig
import cn.edu.sicnu.scnujw.core.identity.DeviceIdentity
import org.json.JSONObject
import java.util.Locale

/**
 * 上报体公共字段：`v / deviceId / appVersion / versionCode / sdk / manufacturer / model / locale`。
 *
 * 更新埋点、使用统计、诊断上报共用同一份字段与截断规则，避免三处各写一遍后
 * 字段名/长度不一致（服务端按固定列解析）。`deviceId` 是 [DeviceIdentity] 生成的随机 UUID，
 * 与学号无关；这里**不包含**学号、姓名、Cookie、票据或任何页面内容。
 */
object DeviceEnvelope {
    /** 上报体 schema 版本。字段只增不改含义；服务端按 v 兼容旧客户端。 */
    const val SCHEMA = 1

    /** 抓取当前设备的公共字段；调用方应在 IO 线程调用（会读 Keystore / prefs）。 */
    fun capture(ctx: Context): DeviceSnapshot {
        val app = ctx.applicationContext
        return DeviceSnapshot(
            deviceId = DeviceIdentity.deviceId(app),
            appVersion = BuildConfig.VERSION_NAME,
            versionCode = BuildConfig.VERSION_CODE,
            sdk = Build.VERSION.SDK_INT,
            manufacturer = Build.MANUFACTURER.take(32),
            model = Build.MODEL.take(48),
            locale = Locale.getDefault().toLanguageTag(),
        )
    }
}

/**
 * 公共字段的纯数据快照：不依赖 Android API，JVM 单测可直接构造并断言字段白名单。
 *
 * 字段顺序即写入 JSON 的顺序（Android 的 JSONObject 保持插入顺序），
 * 与旧版 UpdateTelemetry/StatsReporter/DiagReport 的字段名完全一致。
 */
data class DeviceSnapshot(
    val deviceId: String,
    val appVersion: String,
    val versionCode: Int,
    val sdk: Int,
    val manufacturer: String,
    val model: String,
    val locale: String,
    val schemaVersion: Int = DeviceEnvelope.SCHEMA,
) {
    /** 写入（或覆盖）目标 JSON 的公共字段，保留目标里已有的业务字段。 */
    fun writeTo(json: JSONObject): JSONObject = json
        .put("v", schemaVersion)
        .put("deviceId", deviceId)
        .put("appVersion", appVersion)
        .put("versionCode", versionCode)
        .put("sdk", sdk)
        .put("manufacturer", manufacturer.take(32))
        .put("model", model.take(48))
        .put("locale", locale)

    fun toJson(): JSONObject = writeTo(JSONObject())
}
