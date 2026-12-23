package cn.edu.sicnu.scnujw.core.pickup

import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update

/**
 * 取件页写穿给首页的进程内快照。
 *
 * 京东与菜鸟都要登录后在官方页里才能读到待取件，首页不能独立拉取；
 * 取件页每读到一次结果就记一笔，首页只读，打开 App / 下拉刷新时先显示旧值。
 * 不落盘：进程结束即清，避免把过期的件数或别处的登录态带到下一次启动。
 *
 * 两个源各存一份计数，不合并成一个总数：京东有 2 件、菜鸟有 1 件时要能分别说清。
 */
data class PickupStatus(
    val jdLoggedIn: Boolean? = null,
    val jdPending: Int? = null,
    val cainiaoReady: Boolean? = null,
    val cainiaoPending: Int? = null,
    /** 顺丰官网登录态；身份码不在网页端，这里只统计待取件/取件码。 */
    val sfLoggedIn: Boolean? = null,
    val sfPending: Int? = null,
    val fetchedAt: Long = 0L,
)

object PickupStatusRepository {
    private val _status = MutableStateFlow(PickupStatus())
    val status: StateFlow<PickupStatus> = _status.asStateFlow()

    fun snapshot(): PickupStatus = _status.value

    /**
     * 京东抽到身份码即已登录；[pending] 为 null 表示登录了但还没读到运单数。
     * 未登录时计数一律清空，避免旧件数挂在「去登录」态上。
     */
    fun recordJd(loggedIn: Boolean, pending: Int?) {
        val at = System.currentTimeMillis()
        _status.update { current ->
            current.copy(
                jdLoggedIn = loggedIn,
                jdPending = if (loggedIn) pending?.coerceAtLeast(0) else null,
                fetchedAt = at,
            )
        }
    }

    /** 菜鸟要求条码与实人认证同时成立；[ready] 为 false 时计数同样清空。 */
    fun recordCainiao(ready: Boolean, pending: Int?) {
        val at = System.currentTimeMillis()
        _status.update { current ->
            current.copy(
                cainiaoReady = ready,
                cainiaoPending = if (ready) pending?.coerceAtLeast(0) else null,
                fetchedAt = at,
            )
        }
    }

    /** 顺丰官网读到运单/取件码即已登录；未登录时计数清空。 */
    fun recordSf(loggedIn: Boolean, pending: Int?) {
        val at = System.currentTimeMillis()
        _status.update { current ->
            current.copy(
                sfLoggedIn = loggedIn,
                sfPending = if (loggedIn) pending?.coerceAtLeast(0) else null,
                fetchedAt = at,
            )
        }
    }

    /** 只清京东：退出京东登录不影响菜鸟的登录态与件数。 */
    fun clearJd() {
        _status.update { it.copy(jdLoggedIn = null, jdPending = null) }
    }

    /** 只清顺丰：不影响京东/菜鸟。 */
    fun clearSf() {
        _status.update { it.copy(sfLoggedIn = null, sfPending = null) }
    }

    /** 进程内全部复位（测试与「退出登录」清理用）。 */
    fun clearAll() {
        _status.value = PickupStatus()
    }
}
