package cn.edu.sicnu.scnujw.ui.common

import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.MenuBook
import androidx.compose.material.icons.filled.Assessment
import androidx.compose.material.icons.filled.Bolt
import androidx.compose.material.icons.filled.Build
import androidx.compose.material.icons.filled.CreditCard
import androidx.compose.material.icons.filled.EventAvailable
import androidx.compose.material.icons.filled.EventNote
import androidx.compose.material.icons.filled.Apps
import androidx.compose.material.icons.filled.Inventory2
import androidx.compose.material.icons.filled.LocalDrink
import androidx.compose.material.icons.filled.Public
import androidx.compose.material.icons.filled.RateReview
import androidx.compose.material.icons.filled.Shower
import androidx.compose.material.icons.filled.Storefront
import androidx.compose.material.icons.filled.Tune
import androidx.compose.material.icons.filled.Weekend
import androidx.compose.ui.graphics.vector.ImageVector

/**
 * 一条服务入口：站内路由与外部链接二选一。
 *
 * 2.2.5 从 `ProfileScreen` 的私有常量上提到这里 —— 「我的」页与「生活广场」现在读同一份清单。
 * 用户确认的口径就是「复用『我的』那两份清单」，两处各写一份必然漂移。
 */
data class ServiceEntry(
    val label: String,
    val icon: ImageVector,
    val route: String? = null,
    val url: String? = null,
    /** 一句话说明，广场卡片上用；「我的」页的行不显示。 */
    val hint: String = "",
)

/**
 * 服务清单的唯一来源（2.2.5）。
 *
 * 每条入口先写成下面这几个私有 `val`，再由四份清单**引用同一批对象**组装 ——
 * 2.2.8 起广场的排法与「我的」页不再一致（用户只要求改广场），如果直接复制字面量，
 * 同一入口的标题/图标就会有两份，改名时必漏一处。
 *
 * 分批口径：
 *  - [life]        生活服务（「我的」页）：淋浴 / 取件 / 一卡通 / 图书馆 / 电费 / 饮水 / 编辑生活服务；
 *  - [school]      学校服务（「我的」页）：成绩 / 考试 / 图书馆 / 假期登记 / 全部功能 / 信息化服务；
 *  - [wsl]         川师微生活（「我的」页）：一个总入口 + 四个已经原生化的子块；
 *  - [campusPlaza] 广场「校园生活」（2.2.8）：快递取件打头，去掉全部功能 / 图书馆 / 假期登记 / 一卡通，
 *                  加入校历 / 桌面小部件 / 打印证明 / QQ频道；
 *  - [wslPlaza]    广场「川师微生活」（2.2.8）：五个子块之后追加图书馆 / 一卡通 / 学习进度 / 假期登记。
 *
 * 「川师微生活」在 [school] 里**不再重复出现** —— 它已经单独成一个板块。
 */
object ServiceCatalog {

    /* ── 入口定义（唯一一份） ── */

    private val shower = ServiceEntry("淋浴热水", Icons.Filled.Shower, route = "shower", hint = "余额与开关水")
    private val pickup = ServiceEntry("快递取件", Icons.Filled.Inventory2, route = "pickup", hint = "取件码与身份码")
    private val vcard = ServiceEntry("一卡通", Icons.Filled.CreditCard, route = "wallet", hint = "余额与付款码")
    private val library = ServiceEntry(
        "图书馆服务", Icons.AutoMirrored.Filled.MenuBook, route = "library", hint = "空位、座位与通知",
    )
    private val electricity = ServiceEntry("宿舍电费", Icons.Filled.Bolt, route = "wsl/electricity", hint = "用电与账单")
    private val water = ServiceEntry("住理饮水", Icons.Filled.LocalDrink, route = "water", hint = "扫码出水")
    private val editServices = ServiceEntry("编辑生活服务", Icons.Filled.Tune, route = "services", hint = "首页卡片的顺序与显隐")

    private val scores = ServiceEntry("成绩", Icons.Filled.Assessment, route = "scores", hint = "学期成绩与绩点")
    private val exams = ServiceEntry("考试", Icons.Filled.EventNote, route = "exams", hint = "考试安排")
    private val holiday = ServiceEntry("假期去向登记", Icons.Filled.EventAvailable, route = "zhxg_holiday", hint = "离校去向")
    private val allFeatures = ServiceEntry("全部功能", Icons.Filled.Apps, route = "features", hint = "站内全部入口")
    private val nic = ServiceEntry(
        "信息化服务", Icons.Filled.Public, url = "https://nic.sicnu.edu.cn/p/38/", hint = "网络与账号",
    )

    private val wslHall = ServiceEntry("服务大厅", Icons.Filled.Storefront, route = "wsl", hint = "全部后勤服务")
    private val wslElectricity = ServiceEntry("智能用电", Icons.Filled.Bolt, route = "wsl/electricity", hint = "余额与账单")
    private val wslSeat = ServiceEntry("座位预约", Icons.Filled.Weekend, route = "wsl/seat", hint = "自习室座位")
    private val wslRepair = ServiceEntry("报修", Icons.Filled.Build, route = "wsl/repair", hint = "提交与查看工单")
    private val wslSupervision = ServiceEntry("服务监督", Icons.Filled.RateReview, route = "wsl/supervision", hint = "意见与回复")

    /**
     * 只出现在广场里的四条：它们在 [FeatureCatalog] 里已经有标题与图标，
     * 这里按 route 取过来，只补一句广场卡片用的 hint —— 不再写第二份标题/图标。
     */
    /**
     * 从 `FeatureCatalog` 取标题与图标；**取不到时返回 null**（2.2.17 修）。
     *
     * 原先是 `requireNotNull`。`ServiceCatalog` 的这些字段是 `object` 初始化时算的，
     * 所以只要 `FeatureCatalog` 里改名或删掉一条 route（2.2.8 就增删过），
     * 第一次打开「我的」或广场就会抛 `IllegalArgumentException` —— 一次纯编排的调整
     * 变成启动崩溃。现在缺项只是这一张卡不出现，其余照常。
     */
    private fun fromFeatures(route: String, hint: String): ServiceEntry? {
        val tile = FeatureCatalog.byRoute(route) ?: return null
        return ServiceEntry(tile.label, tile.icon, route = route, hint = hint)
    }

    private val calendar = fromFeatures("calendar", hint = "开学日与周次")
    private val widgets = fromFeatures("widgets", hint = "课程卡放桌面")
    private val proof = fromFeatures("proof", hint = "学籍与成绩单")
    private val qqChannel = fromFeatures("qqchannel", hint = "官方频道检索")
    private val progress = fromFeatures("progress", hint = "学分与模块")

    /* ── 「我的」页的三份清单 ── */

    val life: List<ServiceEntry> = listOf(
        shower, pickup, vcard, library, electricity, water, editServices,
    )

    val school: List<ServiceEntry> = listOf(
        scores, exams, library, holiday, allFeatures, nic,
    )

    /**
     * 川师微生活的原生子块。四个是已经做完的（`wsl/electricity` / `wsl/seat` /
     * `wsl/repair` / `wsl/supervision`），其余入口仍在 `wsl` 大厅里。
     */
    val wsl: List<ServiceEntry> = listOf(
        wslHall, wslElectricity, wslSeat, wslRepair, wslSupervision,
    )

    /* ── 广场专用（2.2.8） ── */

    /**
     * 广场「校园生活」一栏。
     *
     * 与「我的」页的差别是用户逐条点的，不要"顺手"改回去：
     *  - **快递取件排第一**（校内使用频率最高的那张卡）；
     *  - **移出**：全部功能（广场里没有理由再放一个入口目录）、图书馆服务与一卡通（都归到
     *    「川师微生活」一栏去了）、假期去向登记（同上）；
     *  - **加入**：校历 / 桌面小部件 / 打印证明 / QQ频道。
     */
    val campusPlaza: List<ServiceEntry> = listOfNotNull(
        pickup, shower, electricity, water, editServices,
        scores, exams, calendar, widgets, proof, qqChannel, nic,
    )

    /**
     * 广场「川师微生活」一栏：五个原生子块之后，追加原本散在「校园生活」里的四个入口。
     *
     * 一卡通只放在这里（用户确认：不在两栏各出现一次）。
     */
    val wslPlaza: List<ServiceEntry> = listOfNotNull(
        wslHall, wslElectricity, wslSeat, wslRepair, wslSupervision,
        library, vcard, progress, holiday,
    )

    /* ── 管理员专属（2.2.18） ── */

    /**
     * 还没打磨好、暂时只对管理员开放的模块。
     *
     * 淋浴 / 一卡通 / 住理饮水：三个都是「真金白银 + 第三方系统」的组合，链路一旦
     * 哪天不通，用户看到的是余额是假的或者开关点了没反应 —— 比看不到更糟。
     * 判据与 [FeatureCatalog.ADMIN_ONLY_ROUTES] 同一口径（`AdminGate.visible`）。
     *
     * **清单本体不动**：过滤发生在渲染时，这样管理者与普通用户看到的是同一份数据的两份投影，
     * 而不是两套清单 —— 两套清单必然漂移，上一轮 `fromFeatures` 的崩溃就是这么来的。
     */
    private val ADMIN_ONLY_ROUTES = setOf("shower", "wallet", "water")

    fun isAdminOnly(route: String?): Boolean = route != null && route in ADMIN_ONLY_ROUTES

    /** 按当前身份过滤一份清单。`admin = true` 时原样返回（同一个 List 实例）。 */
    fun visible(entries: List<ServiceEntry>, admin: Boolean): List<ServiceEntry> =
        if (admin) entries else entries.filterNot { isAdminOnly(it.route) }

    /** 全部 route（去重，外链项不参与）。单测用它与 `AppScaffold` 的路由表对账。 */
    val routes: List<String>
        get() = (life + school + wsl + campusPlaza + wslPlaza).mapNotNull { it.route }.distinct()
}
