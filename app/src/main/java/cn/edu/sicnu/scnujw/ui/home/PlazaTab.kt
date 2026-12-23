package cn.edu.sicnu.scnujw.ui.home

/**
 * 生活广场内部的四个顶栏 Tab（2.2.5 引入，2.2.6 由五项收为四项，2.2.8「发现」改名「推荐」）。
 *
 * **不是全局导航**：底栏、`TabPrefs` 的五槽结构、`AppScaffold` 的 Scaffold/NavHost 一律不动，
 * `plaza` 仍然只是一个 route。这里管的是「进了广场之后看哪一栏」。
 *
 * 各项的变化：
 *  - 「校园生活」：2.2.6 把「生活服务」与「学校服务」合成一栏；2.2.8 按用户要求重排
 *    （快递取件打头，去掉全部功能/图书馆/假期登记/一卡通，加入校历/小部件/打印证明/QQ频道），
 *    见 `ServiceCatalog.campusPlaza`；
 *  - 「推荐」：2.2.8 从「发现」改名而来，内部再分二级分类（`RecommendTab`），
 *    对标小红书「顶栏 T + 子分类栏」的形态；本轮只有骨架，没有内容；
 *  - 默认页仍是第一项「校园生活」：进广场是为了用，不是为了看占位。
 *
 * 「AFP」那一栏的名字**不改**：AFP 是项目组名（应用本身叫「玩转川狮」/ CoVision），
 * 这一栏本来就是放项目组自己的内容。
 */
internal enum class PlazaTab(val label: String) {
    /** 生活服务 + 学校服务重排后的一栏。常量名用 CAMPUS 而不是 LIFE：它装的不再只是「生活服务」。 */
    CAMPUS("校园生活"),
    AFP("AFP"),
    /** 2.2.8：原名「发现」。常量名 RECOMMEND 与「推荐」对齐，别再用 FEED。 */
    RECOMMEND("推荐"),
    WSL("川师微生活"),
    ;

    companion object {
        /** 默认页 = 校园生活。 */
        val DEFAULT = CAMPUS

        /** route/名字 → Tab；坏值回默认，不抛。 */
        fun of(name: String?): PlazaTab =
            entries.firstOrNull { it.name == name } ?: DEFAULT
    }
}
