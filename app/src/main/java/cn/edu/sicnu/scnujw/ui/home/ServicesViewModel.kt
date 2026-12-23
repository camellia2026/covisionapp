package cn.edu.sicnu.scnujw.ui.home

import android.content.Context
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.lifecycle.ViewModel
import cn.edu.sicnu.scnujw.ui.common.AdminGate
import cn.edu.sicnu.scnujw.ui.common.HomeCardPrefs

/**
 * 「我的 → 生活服务」页的卡片顺序 / 显隐编辑状态（2.1.0 起从首页搬出）。
 *
 * 数据与落盘规则完全沿用 [HomeCardPrefs]（`scnu_prefs/home_cards_v1`，别名归一在 UI 层），
 * 这里只负责编辑态：开始 → 拖拽/显隐 → 完成 / 放弃 / 恢复默认。
 * 从 [HomeViewModel] 拆出来的原因：首页不再展示这些卡，而「我的」页首屏也不该为一个子页
 * 常驻 6 张联网卡的状态。
 */
class ServicesViewModel : ViewModel() {

    /** 内存中的编辑结果（HomeCardPrefs 的 route 标识）。 */
    var cardOrder by mutableStateOf(HomeCardPrefs.defaultOrder)
        private set

    var cardHidden by mutableStateOf<Set<String>>(emptySet())
        private set

    var editing by mutableStateOf(false)
        private set

    /** 编辑态提示：目前只有「至少保留 1 张快捷卡」。 */
    var cardMessage by mutableStateOf<String?>(null)
        private set

    private var savedOrder: List<String> = HomeCardPrefs.defaultOrder
    private var savedHidden: Set<String> = emptySet()

    /**
     * 当前身份看不到的卡（2.2.18）：非管理员看不到 淋浴 / 一卡通 / 住理饮水。
     *
     * 由 [load] 里的 `AdminGate.visible(ctx)` 算一次，**不改 [HomeCardPrefs]** ——
     * 偏好里仍是五张，管理员看到的就是五张。渲染层过滤的好处是：
     * 管理员把某个模块放出来时，用户原来排好的顺序原样还在。
     */
    private var hiddenByRole: Set<String> = emptySet()

    val quickOrder: List<String>
        get() = cardOrder.filterNot { it in hiddenByRole }.map(::publicCardId)

    val quickHidden: Set<String>
        get() = cardHidden.filterNot { it in hiddenByRole }.map(::publicCardId).toSet()

    val cardDirty: Boolean
        get() = cardOrder != savedOrder || cardHidden != savedHidden

    /** 进页读偏好（同步、无网络）。 */
    fun load(ctx: Context) {
        // 身份过滤每次进页重算：管理员身份可能刚在「账户」页变过（云端 role 是本地缓存的）。
        hiddenByRole = if (AdminGate.visible(ctx)) emptySet() else ROLE_HIDDEN
        if (editing) return
        val state = HomeCardPrefs.load(ctx)
        cardOrder = state.order
        cardHidden = state.hidden
        savedOrder = state.order
        savedHidden = state.hidden
    }

    fun beginEdit(ctx: Context) {
        load(ctx)
        cardMessage = null
        editing = true
    }

    fun finishEdit(ctx: Context) {
        val state = HomeCardPrefs.sanitize(
            rawOrder = cardOrder.joinToString(","),
            savedHidden = cardHidden.joinToString(","),
        )
        HomeCardPrefs.save(ctx, state)
        cardOrder = state.order
        cardHidden = state.hidden
        savedOrder = state.order
        savedHidden = state.hidden
        cardMessage = null
        editing = false
    }

    fun cancelEdit() {
        cardOrder = savedOrder
        cardHidden = savedHidden
        cardMessage = null
        editing = false
    }

    fun resetCards() {
        cardOrder = HomeCardPrefs.defaultOrder
        cardHidden = emptySet()
        cardMessage = null
    }

    /** HomeQuickCards 的拖拽回调：id 是 shower / library / electricity … */
    fun setQuickOrder(order: List<String>) {
        val mapped = order.mapNotNull(::prefCardId)
            .filter { it in HomeCardPrefs.defaultOrder }
            // 角色隐藏的卡不在界面上，拖拽也不会带它们；这里再挡一次，
            // 免得把「没传」误当成「删掉」（mapped + 补齐那一步本来就会补回来）。
            .filterNot { it in hiddenByRole }
            .distinct()
        cardOrder = mapped + HomeCardPrefs.defaultOrder.filterNot { it in mapped }
    }

    fun toggleQuickHidden(id: String) {
        val pref = prefCardId(id) ?: return
        if (pref !in HomeCardPrefs.defaultOrder) return
        // 角色隐藏的卡在编辑态里也不出现，所以这个回调根本不会被触发；
        // 真被旧状态触发一次也不该改动偏好。
        if (pref in hiddenByRole) return
        val next = if (pref in cardHidden) cardHidden - pref else cardHidden + pref
        // 至少保留 1 张可见卡（PAGE_LAYOUTS §3.2）
        if (cardOrder.all { it in next }) {
            cardMessage = "至少保留 1 张快捷卡"
            return
        }
        cardHidden = next
        cardMessage = null
    }

    private fun publicCardId(pref: String): String = when (pref) {
        "pickup" -> CARD_PICKUP
        "vcard" -> CARD_VCARD
        "libic" -> CARD_LIBRARY
        "wsl/electricity" -> CARD_ELECTRICITY
        "water" -> CARD_WATER
        else -> pref
    }

    private fun prefCardId(cardId: String): String? = when (cardId) {
        CARD_PICKUP -> "pickup"
        CARD_VCARD -> "vcard"
        CARD_LIBRARY -> "libic"
        CARD_ELECTRICITY -> "wsl/electricity"
        CARD_WATER -> "water"
        "shower" -> "shower"
        else -> null
    }

    private companion object {
        /**
         * 非管理员看不到的卡（2.2.18）：淋浴 / 一卡通 / 住理饮水。
         *
         * 用 `HomeCardPrefs.defaultOrder` 里的**偏好 id**，不是 `HomeQuickCards` 的公共 id
         * —— 两套 id 的映射在 [prefCardId] / [publicCardId] 里，混用会静默失效。
         */
        private val ROLE_HIDDEN = setOf("shower", "vcard", "water")

        private const val CARD_PICKUP = "pickup"
        private const val CARD_VCARD = "vcard"
        private const val CARD_LIBRARY = "library"
        private const val CARD_ELECTRICITY = "electricity"
        private const val CARD_WATER = "water"
    }
}
