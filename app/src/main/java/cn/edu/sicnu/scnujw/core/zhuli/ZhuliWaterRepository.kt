package cn.edu.sicnu.scnujw.core.zhuli

import android.content.Context
import kotlinx.coroutines.CancellationException
import java.io.IOException
import java.net.URI
import java.net.URLDecoder

/**
 * 饮水业务状态机。
 *
 * 规则（与官方客户端一致，针对计费写操作收紧）：
 *  - 开始前先查设备、选联网方式、让设备上报在线状态；
 *  - `create_order` 之前先落盘 pending，失败/超时只提示刷新，**不自动重试**；
 *  - 结束用 `remote_end_order`，再以账单为终态；
 *  - 重启后用 `get_staff_consumeing` 找回归属订单。
 */
object ZhuliWaterRepository {

    sealed interface Sync {
        data object None : Sync
        data class Active(val order: ZhuliActive) : Sync
        data class Finished(val bill: ZhuliBill) : Sync
        data class Unknown(val message: String) : Sync
    }

    /** 余额以账户详情为准；失败返回会话里的缓存值。 */
    suspend fun refreshBalance(session: ZhuliSession): String? = try {
        val detail = ZhuliApi.userDetail(session)
        detail.opt("total_balance")?.takeIf { it != org.json.JSONObject.NULL }?.toString()
            ?: detail.opt("balance")?.takeIf { it != org.json.JSONObject.NULL }?.toString()
            ?: session.balance
    } catch (e: CancellationException) {
        throw e
    } catch (_: Exception) {
        session.balance
    }

    suspend fun prepare(session: ZhuliSession, input: String): ZhuliPrepared {
        val id = parseDeviceId(input)
        val device = ZhuliApi.device(session, id)
        if (!device.isDrinking) {
            throw ZhuliException("这不是饮水设备（device_type=${device.deviceType}）")
        }
        if (device.status == 6) throw ZhuliException("设备正在维护中")
        val netType = ZhuliApi.selectNetType(device)
        ZhuliApi.collect(session, device, netType)
        return ZhuliPrepared(device, netType, session.balance)
    }

    suspend fun start(
        ctx: Context,
        session: ZhuliSession,
        prepared: ZhuliPrepared,
    ): ZhuliActive {
        ZhuliOrderStore.load(ctx)?.let {
            throw ZhuliException("还有未完成的订单，请先刷新或结束")
        }
        val startedAt = System.currentTimeMillis()
        val pending = ZhuliOrder(
            orderId = "",
            deviceId = prepared.device.id,
            deviceName = prepared.device.name,
            userId = session.userId,
            startedAt = startedAt,
            phase = "starting",
        )
        // 先落盘再发请求：请求超时/进程被杀时，下一次进入能提示「结果未知」而不是重开。
        ZhuliOrderStore.save(ctx, pending)
        val created = try {
            ZhuliApi.collect(session, prepared.device, prepared.netType)
            ZhuliApi.createOrder(session, prepared.device, prepared.netType)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            ZhuliOrderStore.save(ctx, pending.copy(phase = "unknown"))
            throw ZhuliException("开始结果未确认：${e.message ?: "网络异常"}。请刷新订单，不要重复开始")
        }

        val orderId = created.opt("order_id")?.toString()?.takeIf { it.isNotBlank() && it != "null" }
            ?: created.opt("id")?.toString()?.takeIf { it.isNotBlank() && it != "null" }
            ?: throw run {
                ZhuliOrderStore.save(ctx, pending.copy(phase = "unknown"))
                ZhuliException("平台未返回订单号，请刷新订单确认")
            }

        val active = ZhuliOrder(
            orderId = orderId,
            deviceId = prepared.device.id,
            deviceName = prepared.device.name,
            userId = session.userId,
            startedAt = startedAt,
            phase = "starting",
        )
        ZhuliOrderStore.save(ctx, active)
        return ZhuliActive(
            orderId = orderId,
            deviceId = prepared.device.id,
            deviceName = prepared.device.name,
            startedAt = startedAt,
            phase = "starting",
        )
    }

    suspend fun sync(ctx: Context, session: ZhuliSession): Sync {
        val order = ZhuliOrderStore.load(ctx) ?: return Sync.None
        if (order.userId != session.userId) {
            ZhuliOrderStore.clear(ctx)
            return Sync.None
        }

        if (order.orderId.isBlank()) {
            val running = try {
                ZhuliApi.activeDrinkingOrders(session)
            } catch (e: CancellationException) {
                throw e
            } catch (e: ZhuliException) {
                if (e.needReauth) throw e
                return Sync.Unknown(e.message ?: "无法确认当前订单，请稍后刷新")
            } catch (e: IOException) {
                return Sync.Unknown("网络异常，无法确认当前订单")
            }
            val match = running.firstOrNull { it.optString("device_id") == order.deviceId }
                ?: running.firstOrNull()
                ?: return Sync.Unknown("订单结果未知，请刷新；不要重复开始")
            val orderId = match.opt("order_id")?.toString()?.takeIf { it.isNotBlank() }
                ?: return Sync.Unknown("订单号还未确认，请刷新")
            val adopted = order.copy(orderId = orderId, phase = "running")
            ZhuliOrderStore.save(ctx, adopted)
            return Sync.Active(adopted.toActive(null))
        }

        val bill = try {
            ZhuliApi.bill(session, order.orderId)
        } catch (e: CancellationException) {
            throw e
        } catch (e: ZhuliException) {
            if (e.needReauth) throw e
            return Sync.Unknown(e.message ?: "账单读取失败")
        } catch (e: IOException) {
            return Sync.Unknown("网络异常，账单读取失败")
        }
        if (bill.finished) {
            ZhuliOrderStore.clear(ctx)
            return Sync.Finished(bill)
        }
        val running = order.copy(phase = if (order.phase == "stopping") "stopping" else "running")
        ZhuliOrderStore.save(ctx, running)
        return Sync.Active(running.toActive(bill.amount))
    }

    /** 结束订单；返回账单（可能还没结算，界面继续轮询 [sync]）。 */
    suspend fun stop(ctx: Context, session: ZhuliSession, active: ZhuliActive): ZhuliBill {
        val order = ZhuliOrderStore.load(ctx)
            ?: ZhuliOrder(
                orderId = active.orderId,
                deviceId = active.deviceId,
                deviceName = active.deviceName,
                userId = session.userId,
                startedAt = active.startedAt,
                phase = "running",
            )
        if (order.orderId.isBlank()) {
            throw ZhuliException("订单号还未确认，请先刷新或前往住理生活检查")
        }
        ZhuliOrderStore.save(ctx, order.copy(phase = "stopping"))
        try {
            ZhuliApi.endOrder(session, order.orderId, order.deviceId)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            ZhuliOrderStore.save(ctx, order.copy(phase = "unknown"))
            throw ZhuliException("结束结果未确认，请刷新检查；设备可能仍在计费。${e.message ?: ""}")
        }
        return try {
            val bill = ZhuliApi.bill(session, order.orderId)
            if (bill.finished) ZhuliOrderStore.clear(ctx)
            bill
        } catch (e: CancellationException) {
            throw e
        } catch (_: Exception) {
            // 结束请求已受理但账单还没出来：保留 stopping，界面继续轮询。
            ZhuliBill(order.orderId, "stopping", null)
        }
    }

    /**
     * 设备号/二维码 → 住理设备 id。
     * 二维码只认 `whxinna.com` 域名；路径最后一段或 query 里的
     * `device_id/deviceId/did/id/d`；纯数字设备号直接接受。
     */
    fun parseDeviceId(input: String): String {
        val s = input.trim()
        if (s.isEmpty() || s.length > 2048) throw ZhuliException("请输入设备号或设备二维码")
        if (s.matches(Regex("[0-9]{1,20}"))) return s

        // 用 java.net.URI 而不是 android.net.Uri：这是纯函数，单测里不依赖 Android 运行时。
        val uri = try {
            URI(s)
        } catch (_: Exception) {
            throw ZhuliException("这不是住理设备二维码，请手动输入数字设备号")
        }
        val host = uri.host?.lowercase()
        if (host == null || (host != "whxinna.com" && !host.endsWith(".whxinna.com"))) {
            throw ZhuliException("这不是住理设备二维码，请手动输入数字设备号")
        }
        uri.rawQuery.orEmpty().split('&').forEach { part ->
            val at = part.indexOf('=').takeIf { it > 0 } ?: return@forEach
            val key = decode(part.substring(0, at))
            if (key in DEVICE_QUERY_KEYS) {
                val value = decode(part.substring(at + 1)).trim()
                if (value.isNotEmpty()) return parseDeviceId(value)
            }
        }
        val path = uri.path.orEmpty().trimEnd('/')
        val last = path.substringAfterLast('/')
        if (last.isNotEmpty()) return parseDeviceId(last)
        throw ZhuliException("二维码里没有设备号，请手动输入")
    }

    private fun ZhuliOrder.toActive(amount: String?) = ZhuliActive(
        orderId = orderId,
        deviceId = deviceId,
        deviceName = deviceName,
        startedAt = startedAt,
        phase = phase,
        amount = amount,
    )

    private fun decode(raw: String): String =
        runCatching { URLDecoder.decode(raw, "UTF-8") }.getOrDefault(raw)

    private val DEVICE_QUERY_KEYS = setOf("device_id", "deviceId", "did", "id", "d")
}
