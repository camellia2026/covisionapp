package cn.edu.sicnu.scnujw.ui.login

/**
 * 认证落地后「该往哪走」的判定（2.2.18）。
 *
 * ## 为什么要单独抽出来
 *
 * 这段逻辑本来内联在 `AuthWebViewScreen.handleLanding()` 与 `MfaWebViewScreen.finish()` 里，
 * 两份逐行相同。它出过一次真事故：**冷启动首次登录后整页白屏**。而 `NavController`
 * 拿不到 JVM 单测里（项目没有 robolectric），所以只能把「判定」抽成纯函数，
 * 让四种栈形态在单测里锁死；`NavController` 的调用留给真机。
 *
 * ## 事故本身（别把它改回去）
 *
 * 2.2.2 的写法是：
 *
 * ```kotlin
 * if (!hasHome) nav.navigate("home") { popUpTo(nav.graph.id) { inclusive = false } }
 * if (ret == "home") nav.popBackStack()
 * ```
 *
 * `popBackStack()` 的语义是「弹掉**当前**目的」（`popBackStack(currentDestination.id,
 * inclusive = true)`，navigation-runtime 2.9.0 的字节码如此）。当栈里本来没有 home 时，
 * 上一行刚把 home 压进去，它就成了当前页 —— 于是这一行把**刚进来的 home 自己弹掉**，
 * 留下一条空返回栈：NavHost 没有可画的 entry（整页只剩背景色）、底栏因为
 * `tabParentFor(null)` 返回 null 而消失、按返回直接退出应用。
 *
 * 所以判定必须回答的是「这一步之后 home 还在不在」，而不是「要不要走两个动作」。
 */
internal sealed interface Landing {

    /** 栈里已经有 home，且目标就是 home：弹掉认证页本身即可。 */
    data object PopAuth : Landing

    /** 栈里已经有 home，目标在栈上：弹到它（保留它下面整串）。 */
    data class PopTo(val route: String) : Landing

    /** 栈里已经有 home，但目标已不在栈上：普通跳转过去。 */
    data class Navigate(val route: String) : Landing

    /** 栈里根本没有 home（冷启动 / 登出后重登）：**一次**导航进 home 当栈底，之后不再弹。 */
    data object SeedHome : Landing
}

/**
 * @param hasHome 落地时返回栈里是否已经有 `home`（调用方用 `route.startsWith("home")` 判）。
 * @param ret 认证页的 `ret` 参数：认证完成后要么回到它，要么落在 home。
 * @param retOnStack 目标 `ret` 是否仍在返回栈上。只在 `hasHome == true` 且 `ret != "home"`
 *   时才有意义；调用方传 `nav.popBackStack(ret, inclusive = false)` 之外的探测结果，
 *   或者直接调 [landingOrPop]。
 */
internal fun landingDestination(hasHome: Boolean, ret: String, retOnStack: Boolean): Landing = when {
    // ① 冷启动：栈里只有 login（或连 login 都没有）。home 当栈底，一次到位。
    //    **绝不能**在这条路后面再跟一次 popBackStack —— 那正是白屏的成因。
    !hasHome -> Landing.SeedHome
    ret == "home" -> Landing.PopAuth
    retOnStack -> Landing.PopTo(ret)
    else -> Landing.Navigate(ret)
}

/**
 * 先判 `ret` 在不在栈上，再给出结论。
 *
 * 调用方把「按 route 查一遍返回栈」这件事交进来，是为了让这个文件保持纯函数
 * （`NavController` 只在调用点出现，单测完全不碰它）。
 */
internal fun landingDestination(
    hasHome: Boolean,
    ret: String,
    isOnBackStack: (String) -> Boolean,
): Landing = landingDestination(hasHome, ret, retOnStack = isOnBackStack(ret))
