package cn.edu.sicnu.scnujw.feature.shower.model

/** 水控厂商。MVP 只实现凯路（趣智校园）；卡德先留位，拿到协议后再加适配器。 */
enum class ShowerVendor {
    KLCX,
    CARDE
}

/** 控制通道。AUTO 先走云端，云端回 306 再由界面确认切蓝牙。 */
enum class ShowerTransport {
    AUTO,
    TCP,
    BLE
}

/**
 * 用户在本机“绑定”的一台水控设备。
 *
 * 绑定是纯客户端概念：服务端只认 snCode/mac，没有“绑定设备”接口。
 * 用 snCode 做稳定主键，不要用设备名或 MAC（两者都可能变）。
 */
data class BoundDevice(
    val snCode: String,
    val mac: String,
    val name: String,
    val room: String = "",
    /**
     * 用户备注名。空 = 没有备注，退回 [name]。
     *
     * 字段可空是刻意的：旧版本 `boundDevices` 的 JSON 里没有这个字段，Gson 会给出
     * `null`（不会跑 Kotlin 默认值）。用可空类型 + 访问器兜底，升级后不会 NPE。
     */
    val alias: String? = null,
    /** 服务端设备类型说明（「卫生间热水器」「洗手台热水器」…），用于选择器副标题。 */
    val typeLabel: String? = null,
    /** 服务端原始 `deviceName`，保留用于排障与将来重新解析。 */
    val rawName: String? = null,
    val vendor: ShowerVendor = ShowerVendor.KLCX,
    val transport: ShowerTransport = ShowerTransport.AUTO,
    val addedAt: Long = System.currentTimeMillis(),
    val lastUsedAt: Long = 0L
) {
    /** 单台设备的主显示名：备注优先，没有备注退回绑定时的显示名。 */
    fun displayLabel(): String = alias?.trim().orEmpty().ifBlank { name }

    /**
     * 多台设备一起显示时的主显示名。
     *
     * 备注/显示名和别的设备撞车时追加 MAC 后 4 位，保证界面上至少能区分；
     * 不重名时与 [displayLabel] 完全相同。
     */
    fun displayLabelAmong(all: List<BoundDevice>): String {
        val base = displayLabel()
        if (all.count { it.displayLabel() == base } <= 1) return base
        val suffix = mac.filter { it.isLetterOrDigit() }.takeLast(4).uppercase()
        return if (suffix.isBlank()) base else "$base · $suffix"
    }
}
