package cn.edu.sicnu.scnujw.ui.ai

import androidx.compose.ui.text.style.TextAlign
import androidx.activity.compose.BackHandler
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInHorizontally
import androidx.compose.animation.slideOutHorizontally
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.Image
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.layout.wrapContentWidth
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.Menu
import androidx.compose.material.icons.filled.MoreVert
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.viewmodel.compose.viewModel
import androidx.navigation.NavController
import cn.edu.sicnu.scnujw.R
import cn.edu.sicnu.scnujw.core.ai.AiSession
import cn.edu.sicnu.scnujw.core.cloud.CloudSessionStore
import cn.edu.sicnu.scnujw.core.ai.AiWaiting
import cn.edu.sicnu.scnujw.ui.common.AiIcons
import cn.edu.sicnu.scnujw.ui.common.LocalScnuNavBarInset
import cn.edu.sicnu.scnujw.ui.common.ScnuButtonVariant
import cn.edu.sicnu.scnujw.ui.common.ScnuDivider
import cn.edu.sicnu.scnujw.ui.common.ScnuInputDialog
import cn.edu.sicnu.scnujw.ui.common.ScnuNotice
import cn.edu.sicnu.scnujw.ui.common.ScnuNoticeTone
import cn.edu.sicnu.scnujw.ui.common.ScnuPage
import cn.edu.sicnu.scnujw.ui.common.ScnuPrimaryButton
import cn.edu.sicnu.scnujw.ui.common.ScnuTopBarAction
import cn.edu.sicnu.scnujw.ui.common.ScnuResizableSplit
import cn.edu.sicnu.scnujw.ui.common.ScnuSectionTitle
import cn.edu.sicnu.scnujw.ui.common.ScnuDialog
import cn.edu.sicnu.scnujw.ui.common.rememberTwoPane
import cn.edu.sicnu.scnujw.ui.common.scnuTopInset
import cn.edu.sicnu.scnujw.ui.theme.LocalScnuMotion
import cn.edu.sicnu.scnujw.ui.theme.ScnuMotion
import cn.edu.sicnu.scnujw.ui.theme.ScnuGeometry
import cn.edu.sicnu.scnujw.ui.theme.ScnuSpace
import cn.edu.sicnu.scnujw.ui.theme.ScnuType
import kotlinx.coroutines.launch

/**
 * AI 助手（route `ai`）—— 2.1.9 重做。
 *
 * 版式：
 *  - **手机**：学豆包 —— 左上 `(≡)` 打开左侧抽屉（约 45% 宽 / 最多 380dp），
 *    抽屉里是「新建对话 / 对话记录 / 记忆 / 配置摘要」；聊天占满其余空间。
 *  - **平板**：抽屉变成左列常驻（可拖动分隔线），聊天在右列。
 *
 * 与 2.1.8 的关键差别：
 *  - **未配置也有聊天框**：配置缺失只在消息区给一张说明卡，输入栏一直在；
 *  - **真流式**：回复逐字上屏，发送键在生成中变「停止」，停止后保留已生成部分；
 *  - **Markdown**：助手消息走 `MarkdownText`（标题/列表/代码块/表格），用户消息保持纯文本。
 */
@Composable
fun AiScreen(
    nav: NavController,
    vm: AiViewModel = viewModel(),
) {
    val ctx = LocalContext.current
    // 2.2.14：按会话 token 做 key。`LaunchedEffect(Unit)` 只在首次进入跑一次，
    // 从账号页登录回来不会重跑 —— 用户会看到「未登录」的引导页，以为没登上。
    // 登录 / 登出 / 换账号都会让 token 变，其余情况不重复加载。
    //
    // 2.2.17：读盘放进 `remember`。`CloudSessionStore.load` 是 Keystore AES/GCM
    // 解密 + 一段 JSON 解析，而这一行在组合体里 —— 下面的 `tail` 读到流式内容，
    // 每来一段增量整个 `AiScreen` 就重组一次，等于每次增量都做一次主线程解密。
    // 键用 `vm.owner`：它会随登录/登出变化，换账号时重新读一次，其余时候不读。
    val sessionKey = remember(vm.owner) { runCatching { CloudSessionStore.load(ctx).token }.getOrNull().orEmpty() }
    LaunchedEffect(sessionKey) { vm.onSessionChanged(ctx) }

    val twoPane = rememberTwoPane()
    var drawerOpen by rememberSaveable { mutableStateOf(false) }
    // 2.2.6：头像开关在这一层持有 —— 手机抽屉与平板左栏都要读到它，
    // 而气泡在 `ChatColumn` 里。两处各读一次盘也行，但读完换不了另一处。
    var avatarOn by remember { mutableStateOf(AiAvatarPrefs.isOn(ctx)) }
    val listState = rememberLazyListState()

    // 从配置页返回：配置可能刚被填好，重读一次
    LaunchedEffect(Unit) {
        vm.refreshConfig(ctx)
    }
    // 换过人设之后（人设页回来）重读一次；会话里钉住的不受影响
    LaunchedEffect(Unit) {
        vm.refreshPersona(ctx)
    }
    // 2.2.15：全校公共课表快照。管理每月传一次，这里每天最多拉一次（内部有闸门），
    // 拉到的存本机供 AI 的「全校课表」技能读 —— 普通用户看不到那个入口，但 AI 要用。
    LaunchedEffect(Unit) {
        vm.syncSchoolTimetable(ctx)
    }

    // 新内容进来就滚到底（流式期间每来一段都滚，看起来才像在「往下写」）
    val tail = vm.messages.lastOrNull()?.content?.length ?: 0
    LaunchedEffect(vm.messages.size, tail, vm.quotaExhausted) {
        val count = vm.messages.size
        if (count > 0) {
            // 2.2.15：枯花卡现在是列表最后一项，额度用完时应该停在**它**上面。
            // 顺带修掉一处 off-by-one —— 卡在头部时消息整体后移一位，
            // 原来的 `count - 1` 实际停在倒数第二条。
            val last = if (vm.quotaExhausted) count else count - 1
            // 正在流式时用 scrollTo（不打断用户的滚动惯性时也不会有长动画）
            if (vm.sending) listState.scrollToItem(last) else listState.animateScrollToItem(last)
        }
    }

    // 2.2.15：**不再在离开页面时取消生成**。
    //
    // 原来这里是 `onDispose { if (vm.sending) vm.cancel() }`，理由是「省流量、避免后台
    // 一直写」。但用户实际遇到的是：AI 正在回答，切去看个课表再回来，答案就断在半句上。
    // 这是手机聊天产品里最反直觉的一件事 —— 微信、豆包、ChatGPT 都不会这样。
    //
    // 现在离开页面就让它在后台跑完，回来时消息已经写好了。
    // 真要停仍然是输入栏上那朵山茶花（点它 = 停止）。
    //
    // 流量上的代价很小：一轮回答本来就只有几十 KB，而中途打断后重新问一遍要重发整个上下文。
    //
    // **2.2.18 才真正兑现这句话**：2.2.15 的注释写「`AiViewModel` 挂在 Activity 作用域」，
    // 但当时 `AiScreen(nav, vm = viewModel())` 拿到的是 `ai` 这条 `NavBackStackEntry` 的
    // `ViewModelStore`。底栏切 tab 走 `saveState = true` 侥幸能活；**按返回**离开是
    // `saveState = false` → `NavControllerViewModel.clear(entry.id)` → VM 被清 →
    // `viewModelScope` 取消 → `runStreaming` 轮询抛 `CancellationException`，回答断在半句。
    // 现在实例由 `AppScaffold` 持有（与 `todoVm` 同一写法），见 AppScaffold 里的注释。

    // 抽屉打开时返回键先关抽屉
    BackHandler(enabled = drawerOpen) { drawerOpen = false }

    // 2.2.18：**没有可用配置就整页换成登录引导**，不画消息列表、不画输入卡。
    //
    // 判据是 `vm.configured`（= `AiConfigStore.activeFor` 给出的配置 `usable`），
    // 未登录时它恒为 false —— 自配接口在 2.2.13 起也要求登录。
    // 2.2.17 曾经把「未登录」只写在空态卡里，而开场白又把空态吃掉，于是未登录的人
    // 直接看到聊天界面；输入区禁用只是错觉，发出去才得到一句「需要先登录」。
    if (!vm.configured) {
        SignedOutChatGuide(nav)
        return
    }

    ScnuPage(
        // 2.2.15：给这一页一条真正的顶栏。
        //
        // 2.2.1 当时的取舍是「底栏已经有『AI 助手』了，顶栏再写一遍是同一句话摆两处」，
        // 于是 `title = null` 让 ScnuPage 整条不画，菜单与「新对话」变成两个浮在
        // 正文上的按钮。实测下来这一页看起来「简陋」正是因为没有任何一条栏 ——
        // 豆包 / Qwen 那种「标题 + 右上动作」是聊天产品的视觉基准。
        //
        // 标题跟着**当前会话**走（可改名的那个），所以它同时回答「我在哪个对话里」。
        // `largeTitle = false`：大标题的收起动画会把首屏顶下去一截，聊天页不需要。
        //
        // 学习模式开着时副标题位显示一枚标记（2.2.20）：教学模式改变了回答的方式与节奏，
        // 学生往上翻两屏之后很容易忘了自己还在里面 —— 而输入卡上那个胶囊不在视野里。
        title = vm.title,
        subtitle = if (vm.studyMode) "学习模式" else null,
        largeTitle = false,
        // 2.2.17：实心封顶。消息列表要有明确的上边界，不该有字从标题底下钻出来。
        solidBar = true,
        // 标题居中 —— 聊天产品的位置惯例，也让「≡ / 标题 / +」构成对称的三段。
        centerTitle = true,
        navigation = {
            ScnuTopBarAction(
                icon = Icons.Filled.Menu,
                contentDescription = "对话记录",
                onClick = { drawerOpen = true },
            )
        },
        actions = {
            ScnuTopBarAction(
                icon = Icons.Filled.Add,
                contentDescription = "新对话",
                onClick = { vm.newSession() },
            )
        },
    ) { padding ->
        // adjustResize supplies the IME inset; apply it to the chat column, not the entire page.
        // This keeps the drawer/menu and top content fixed while the weighted message list shrinks,
        // and keeps the input above the keyboard. It is unconditional so sending cannot remove it.
        // 2.2.17：实心顶栏不再有半透明区域兜住内容，页面必须**自己让位**。
        // 让位加在这一层而不是 `ChatColumn` 里：平板左栏的 `DrawerContent` 与右栏的
        // `ChatColumn` 都要让，一条 padding 同时管住；2.2.15 删掉的那一层回到这里。
        Box(Modifier.fillMaxSize().padding(padding).padding(top = scnuTopInset())) {
            if (twoPane) {
                ScnuResizableSplit(
                    id = "ai",
                    // 2.2.13：1.8 : 8.2，可拖 12%–35%
                    defaultFraction = 0.18f,
                    minFraction = 0.12f,
                    maxFraction = 0.35f,
                    legacyDefaults = listOf(0.16f, 0.20f, 0.26f, 0.25f),
                    // 2.2.15：顶栏已经占了位，不再自己让 topInset。
                    modifier = Modifier.fillMaxSize(),
                    left = {
                        DrawerContent(
                            vm = vm,
                            nav = nav,
                            modifier = Modifier.fillMaxSize(),
                            compact = true,
                            avatarOn = avatarOn,
                            onAvatarChange = { avatarOn = it },
                        )
                    },
                    right = {
                        ChatColumn(
                            vm = vm,
                            nav = nav,
                            listState = listState,
                            modifier = Modifier.fillMaxSize(),
                            avatarOn = avatarOn,
                            wide = true,
                        )
                    },
                )
            } else {
                ChatColumn(
                    vm = vm,
                    nav = nav,
                    listState = listState,
                    modifier = Modifier.fillMaxSize(),
                    avatarOn = avatarOn,
                )
                // 2.2.15：原来钉在正文上沿的两个浮层（≡ 与「新对话」）搬进顶栏了。
                DrawerOverlay(
                    open = drawerOpen,
                    onClose = { drawerOpen = false },
                ) {
                    DrawerContent(
                        vm = vm,
                        nav = nav,
                        modifier = Modifier.fillMaxHeight().fillMaxWidth(),
                        compact = false,
                        avatarOn = avatarOn,
                        onAvatarChange = { avatarOn = it },
                        onNavigate = { drawerOpen = false },
                    )
                }
            }
        }
    }
}

/* ─────────────────────────── 聊天列 ─────────────────────────── */

@Composable
private fun ChatColumn(
    vm: AiViewModel,
    nav: NavController,
    listState: androidx.compose.foundation.lazy.LazyListState,
    modifier: Modifier = Modifier,
    /** 2.2.6：头像开关。由 [AiScreen] 持有，因为左侧抽屉里的开关与气泡要同一份状态。 */
    avatarOn: Boolean = false,
    /** 平板：左对齐且头像用大一号。手机不传。 */
    wide: Boolean = false,
) {
    // 2.2.19：本轮已用时长**从 ViewModel 的起点算**，不再是这里的 remember。
    //
    // 这五行是整个「切走页面后『正在思考』消失」的一半原因：`remember` 活在 `ChatColumn`
    // 的组合里，切 tab 就销毁，回来重建时从 0 开始，而 `AiWaiting.tipFor(0)` 返回 null ——
    // 「N 秒 · 提示语」那一行因此消失，只剩一句「正在回答…」。
    // 起点提到 VM 之后，切回来秒数接着走、提示语也还在。
    //
    // 剩下那一半（空气泡被磁盘重放抹掉）在 `AiViewModel.applySnapshot` 里修。
    // 初值取「此刻」而不是 0（2.2.20 修）：`LaunchedEffect` 要等首帧合成完才跑，
    // 那之前 `nowTick = 0` 会让 `elapsedMs` 算成 0，`AiWaiting.tipFor(0)` 返回 null ——
    // 切回页面时会闪一帧「没有秒数、没有提示语」的样子。取此刻则首帧就是真实值。
    var nowTick by remember { mutableStateOf(System.currentTimeMillis()) }
    LaunchedEffect(vm.sending, vm.turnStartedAt) {
        if (!vm.sending || vm.turnStartedAt <= 0L) return@LaunchedEffect
        while (true) {
            nowTick = System.currentTimeMillis()
            kotlinx.coroutines.delay(500)
        }
    }
    val elapsedMs = if (vm.sending && vm.turnStartedAt > 0L) {
        (nowTick - vm.turnStartedAt).coerceAtLeast(0L)
    } else {
        0L
    }

    // 2.2.15：枯花动画「播过了没有」提到这一层。
    //
    // 之前它是 `QuotaExhaustedCard` 内部的 `remember`，而那张卡是 LazyColumn 的一项 ——
    // 滚出屏幕被回收、滚回来重建，`playedOnce` 就重置成 false，9.6 秒的动画重播一遍。
    // 卡移到列表末尾之后这个毛病会被踩得更频繁（它本来就在最底下）。
    var wiltPlayed by remember { mutableStateOf(false) }

    // 2.2.6：平板上靠左，不居中。
    //
    // 聊天列有 860dp 的阅读宽度上限；居中不居中在手机上看不出差别（列本来就是满宽），
    // 但在平板的右栏里会在左边留出一截空白 —— 头像与气泡跟着往右缩，
    // 看起来就像「头像没贴左」。靠左排，字行仍然在 860dp 内，适读性不变。
    Box(
        modifier,
        contentAlignment = if (wide) Alignment.TopStart else Alignment.TopCenter,
    ) {
        Column(
            Modifier
                .widthIn(max = 860.dp)
                .fillMaxSize()
                .imePadding(),
        ) {
            LazyColumn(
                state = listState,
                modifier = Modifier.weight(1f).fillMaxWidth(),
                contentPadding = PaddingValues(
                    start = ScnuSpace.m,
                    end = ScnuSpace.m,
                    top = ScnuSpace.s,
                    bottom = ScnuSpace.s,
                ),
                verticalArrangement = Arrangement.spacedBy(ScnuSpace.s),
            ) {
                // 2.2.17：开场白马上就到，别再叠一个「问点什么吧」——
                // 两句话同时出现在一个空页面上，反而像加载失败。
                //
                // 2.2.18：`!vm.configured` 已经到不了这里（`AiScreen` 顶部整页换成引导页），
                // 所以只剩这两种空态，`EmptyState` 也不用再写未登录那一套文案。
                if (vm.messages.isEmpty() && vm.greeting) {
                    item("ai-empty") { GreetingPlaceholder() }
                } else if (vm.messages.isEmpty()) {
                    item("ai-empty") { EmptyState() }
                }
                itemsIndexed(vm.messages) { _, msg ->
                    val isLast = msg === vm.messages.last()
                    // 2.2.17：开场白的「还在酝酿」只对**问候**那条说。
                    //
                    // 它不能复用 `streaming`：那会走 `WaitingLine` 那套「N 秒 · 正在回答」
                    // 加每 7 秒轮换的提示，用在开场白上是错位的文案 —— 那时既没有在回答，
                    // 也没有在跑工具。这里单独给一句更轻的话。
                    val greetingPending = msg.greet && vm.greeting && isLast
                    MessageBubble(
                        role = msg.role,
                        content = msg.content,
                        streaming = vm.sending && isLast,
                        // 工具往返期间气泡是空的：用工具的实际动作说明顶替「正在回答…」，
                        // 否则学生看到的就是一段长时间没有任何变化的空白。
                        activity = if (isLast && vm.sending) vm.toolActivity else null,
                        elapsedMs = if (isLast) elapsedMs else 0L,
                        greetingPending = greetingPending,
                        showAvatar = avatarOn,
                        wide = wide,
                    )
                }
                // 2.2.15：枯花卡从列表**头部**移到**末尾**（随滚动）。
                //
                // 用户要的是「额度用完了，在这段对话的结尾告诉我」，而不是每次
                // 进页面先看一遍花瓣掉光。历史消息照常可滚 —— 这一天用户最想
                // 回看的恰恰是刚才聊到一半的内容。
                if (vm.quotaExhausted) {
                    item("ai-quota-out") {
                        QuotaExhaustedCard(
                            name = vm.persona?.name.orEmpty(),
                            played = wiltPlayed,
                            onPlayed = { wiltPlayed = true },
                        )
                    }
                }
            }

            // 学习模式的题目（2.2.19；2.2.21 改成一行入口）。
            //
            // 2.2.19/2.2.20 这里是一整张卡片，而它是 `LazyColumn` **之外**的固定兄弟节点 ——
            // 消息区是这一页唯一的 `weight(1f)`，卡片每高 1dp，可见的历史就少 1dp。
            // 题干一长、参考答案一展开，上文 AI 刚讲完的概念整段被挤出屏幕。
            // 现在只留一行「有一道题等你作答 →」，题目本体在独立的作答页里（`ai_answer`）。
            val openQuestion = vm.pendingQuestion
            val answeredQuestion = vm.answeredStudy
            if (openQuestion != null) {
                PendingQuestionBar(
                    question = openQuestion,
                    answered = false,
                    onClick = {
                        nav.navigate("ai_answer?callId=" + android.net.Uri.encode(openQuestion.callId))
                    },
                )
            } else if (answeredQuestion != null) {
                PendingQuestionBar(
                    question = answeredQuestion.first,
                    answered = true,
                    onClick = {
                        nav.navigate("ai_answer?callId=" + android.net.Uri.encode(answeredQuestion.first.callId))
                    },
                )
            }


            vm.pendingWrites?.let { pending ->
                ApprovalCard(
                    pending = pending,
                    onApprove = { ids -> vm.approve(ids) },
                    onCancel = { vm.cancelPending() },
                )
            }

            // 这一段读的都是「偶发状态」（工具活动 / 提示条 / 审批卡），不是每次按键都变；
            // 真正高频的输入内容在 `AiInputCard` 内部读，所以打字不会带着这一列一起重组。
            vm.notice?.let { text ->
                ScnuNotice(
                    text = text,
                    tone = ScnuNoticeTone.Info,
                    modifier = Modifier.padding(horizontal = ScnuSpace.m),
                    action = {
                        ScnuPrimaryButton(
                            text = "知道了",
                            onClick = { vm.clearNotice() },
                            variant = ScnuButtonVariant.Text,
                        )
                    },
                )
            }

            vm.lastError?.let { err ->
                ScnuNotice(
                    text = err,
                    tone = ScnuNoticeTone.Error,
                    modifier = Modifier.padding(horizontal = ScnuSpace.m),
                    action = {
                        ScnuPrimaryButton(
                            text = "配置",
                            onClick = { nav.navigate("ai_service") },
                            variant = ScnuButtonVariant.Text,
                        )
                    },
                )
            }

            // 2.2.17：换成输入卡。`vm.input` 在**卡片内部**读，不在这里读 ——
            // 这一层读的话，每敲一个字整个消息列表都会重组一次。
            AiInputCard(vm)
            Spacer(Modifier.height(LocalScnuNavBarInset.current))
        }
    }
}

/**
 * 已经配置好、但开场白还没画出来的那一瞬（2.2.17）。
 *
 * 只放一行「我先跟你打个招呼…」。不放引导语、不放按钮：那一句马上就要被问候替换掉，
 * 底下多挂一行说明会让页面闪一下。
 */
@Composable
private fun GreetingPlaceholder() {
    val cs = MaterialTheme.colorScheme
    Row(
        Modifier.fillMaxWidth().padding(horizontal = ScnuSpace.s, vertical = ScnuSpace.l),
        horizontalArrangement = Arrangement.Center,
        verticalAlignment = Alignment.CenterVertically,
    ) {
        CircularProgressIndicator(Modifier.size(14.dp), strokeWidth = 2.dp)
        Spacer(Modifier.width(ScnuSpace.xs))
        Text("我先跟你打个招呼…", style = ScnuType.Description, color = cs.onSurfaceVariant)
    }
}

/**
 * 「已就绪但还没开口」的空态（2.2.18 起只剩这一种）。
 *
 * 未配置 / 未登录那种情况在 [AiScreen] 顶部就整页换成 [SignedOutChatGuide] 了，
 * 不会再落到这里 —— 所以这里不再需要 `vm` 参数，也不需要「去登录」按钮。
 */
@Composable
private fun EmptyState() {
    val cs = MaterialTheme.colorScheme
    Column(
        Modifier.fillMaxWidth().padding(horizontal = ScnuSpace.s, vertical = ScnuSpace.xl),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        Icon(
            AiIcons.Sparkles,
            contentDescription = null,
            tint = cs.primary,
            modifier = Modifier.size(40.dp),
        )
        Spacer(Modifier.height(ScnuSpace.m))
        Text(
            "问点什么吧",
            style = ScnuType.RowTitle,
            color = cs.onSurface,
            textAlign = TextAlign.Center,
        )
        Spacer(Modifier.height(ScnuSpace.xxs))
        Text(
            "课程安排、选课建议、竞赛准备、怎么写论文都可以问。",
            style = ScnuType.RowSummary,
            color = cs.onSurfaceVariant,
            textAlign = TextAlign.Center,
            modifier = Modifier.padding(horizontal = ScnuSpace.l),
        )
    }
}

/**
 * 未登录（或没有可用配置）时的整页引导（2.2.18）。
 *
 * 与 `AiServiceScreen.SignedOutGuide` 同一套卖点、同一句文案：那两页看的是同一件事
 * ——「AI 是登录后的能力」，两处说法不一致会让人以为是两个功能。
 *
 * 页面自己画一条紧凑顶栏（`largeTitle = false`）：这一屏没有「当前会话」可展示，
 * 抽屉与「新对话」也没有意义，只留返回。
 */
@Composable
private fun SignedOutChatGuide(nav: NavController) {
    val cs = MaterialTheme.colorScheme
    ScnuPage(
        title = "AI 助手",
        largeTitle = false,
        solidBar = true,
        onBack = { nav.navigateUp() },
    ) { padding ->
        Column(
            Modifier
                .fillMaxSize()
                .padding(padding)
                .padding(top = scnuTopInset())
                .padding(horizontal = ScnuSpace.l),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.Center,
        ) {
            Icon(
                AiIcons.Sparkles,
                contentDescription = null,
                tint = cs.primary,
                modifier = Modifier.size(56.dp),
            )
            Spacer(Modifier.height(ScnuSpace.m))
            Text(
                "登录后即可使用 AI 助手",
                style = ScnuType.RowTitle,
                color = cs.onSurface,
                textAlign = TextAlign.Center,
            )
            Spacer(Modifier.height(ScnuSpace.xxs))
            Text(
                "校内服务咨询、学业规划、课表问答样样精通。" +
                    "登录 Dreamcamellia 账号后默认就能用，不需要自己申请接口或填 Key。",
                style = ScnuType.RowSummary,
                color = cs.onSurfaceVariant,
                textAlign = TextAlign.Center,
            )
            Spacer(Modifier.height(ScnuSpace.m))
            ScnuPrimaryButton(
                text = "去登录 / 注册",
                onClick = { nav.navigate("account") },
            )
        }
    }
}

/**
 * 头像边长。它不是装饰：宽度上的取舍与它直接相关（见 [MessageBubble] 的上限换算）。
 *
 * 平板用大一号（2.2.6 真机反馈）：小平板上 28dp 的头像贴着一屏大的气泡，看起来像一枚小徽章。
 */
private val AiAvatarSizePhone = 28.dp
private val AiAvatarSizeWide = 40.dp

/** 头像与气泡之间的缝隙。 */
private val AiAvatarGap = ScnuSpace.xs

/**
 * 一条消息（2.2.6 重做气泡几何。
 *
 * 三件事改了：
 *  1. **气泡宽度按内容自适应**。之前固定 `fillMaxWidth(0.86f)`，一句「你好」
 *     也占满 86% 宽并靠左排，右侧留下一大片空白；现在是 `widthIn(max = 上限)` + 自然宽。
 *  2. **助手侧加头像**（可关）。头像占掉的宽度从气泡上限里扣，
 *     否则「头像 + 气泡」会比开头像时更宽，屏幕上看起来是两套版式。
 *  3. **等待超过 3 秒就有话说**：转圈旁边加秒数与一句会轮换的说明
 *     （[AiWaiting]）。之前只有一句静态的「正在回答…」，分不清在干活还是卡死了。
 *
 * 用户消息**不加头像**：不对称更像聊天工具，而且少一个占位。
 */
@Composable
private fun MessageBubble(
    role: String,
    content: String,
    streaming: Boolean,
    activity: String? = null,
    elapsedMs: Long = 0L,
    /** 这一条是开场白，且模型那句还在路上（2.2.17）。 */
    greetingPending: Boolean = false,
    showAvatar: Boolean = false,
    wide: Boolean = false,
) {
    val cs = MaterialTheme.colorScheme
    val isUser = role == "user"
    val withAvatar = showAvatar && !isUser
    val avatarSize = if (wide) AiAvatarSizeWide else AiAvatarSizePhone

    // 上限按容器宽度算：有头像时 **95% 减头像位**，无头像 86%。
    //
    // 为什么不写死一个 dp：手机与平板宽差一倍，固定 dp 在平板上会很窄、在窄屏上会溢出。
    BoxWithConstraints(Modifier.fillMaxWidth()) {
        val avatarSlot = if (withAvatar) avatarSize + AiAvatarGap else 0.dp
        val maxBubble = if (withAvatar) maxWidth * 0.95f - avatarSlot else maxWidth * 0.86f
        Row(
            Modifier.fillMaxWidth(),
            horizontalArrangement = if (isUser) Arrangement.End else Arrangement.Start,
            verticalAlignment = Alignment.Top,
        ) {
            if (withAvatar) {
                AiAvatar(size = avatarSize)
                Spacer(Modifier.width(AiAvatarGap))
            }
            Box(
                Modifier
                    .widthIn(max = maxBubble)
                    .wrapContentWidth()
                    .clip(RoundedCornerShape(14.dp))
                    .background(if (isUser) cs.primaryContainer else cs.surface)
                    .padding(ScnuSpace.s),
            ) {
                when {
                    greetingPending -> GreetingPendingLine(hasText = content.isNotEmpty())
                    content.isEmpty() && streaming -> WaitingLine(activity = activity, elapsedMs = elapsedMs)
                    isUser -> Text(content, style = ScnuType.Body, color = cs.onPrimaryContainer)
                    else -> MarkdownText(text = content, color = cs.onSurface)
                }
            }
        }
    }
}

/** 助手头像。圆形裁切；源图是白底贴纸，四角留一圈白是预期效果（看起来像贴纸本身）。 */
@Composable
private fun AiAvatar(size: androidx.compose.ui.unit.Dp) {
    Image(
        painter = painterResource(R.drawable.ic_ai_avatar),
        contentDescription = null,
        contentScale = ContentScale.Crop,
        modifier = Modifier
            .size(size)
            .clip(RoundedCornerShape(percent = 50)),
    )
}

/**
 * 「今天的额度用完了」—— 枯萎的山茶花 + 一句温柔的话（2.2.14）。
 *
 * ## 只播一次
 *
 * 动画全长约 9.6 秒。`playedOnce` 记在**这个组合的生命周期里**，
 * 页面切走再回来不会重播 —— 否则每次回来看历史都要先等花瓣掉完。
 * 这个状态不落盘：重启 App 之后额度多半已经重置了。
 *
 * ## 为什么钉在列表里而不是覆盖整屏
 *
 * 用户要能继续往上翻刚才聊的内容。整屏替换会把历史全盖掉，
 * 而额度用完的那一天，恰恰是最想看回刚才聊到一半的东西。
 */
@Composable
private fun QuotaExhaustedCard(
    name: String,
    /** 这个会话里已经播过一次了 —— 直接画末帧。状态由 [ChatColumn] 持有。 */
    played: Boolean,
    onPlayed: () -> Unit,
) {
    val cs = MaterialTheme.colorScheme
    // 再保险一层：即使 LazyColumn 把这一项重建了，只要 played 还是 true，
    // 文字就不该再淡入一次。
    var textVisible by remember(played) { mutableStateOf(played) }

    // 2.2.19：**去掉白底**。
    //
    // 原来这里是 `.clip(CardShape).background(cs.surface)` —— surface 是纯白 #FFFFFF，
    // 而页底是 #F5F7F5 加一层花瓣渐变，明度只差 4%，于是那圈边界看起来既不像卡片
    // 也不像背景，就是一道「不同颜色的框」。用户的原话：「边界感太强，直接跟背景色一样即可」。
    //
    // 现在不画底，让页底的渐变自己透上来；位置感交给留白。
    Column(
        Modifier
            .fillMaxWidth()
            .padding(vertical = ScnuSpace.m),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        // 2.2.18：花太小是几何问题 —— `CamelliaWilt` 的可视花径只有盒子的约 57%。
        // 180dp 高的盒子里花只有约 103dp，看起来空。`petalFillRatio = 1.25` 提到约 129dp，
        // 与卡片宽度相称。关掉动效时直接画末帧（`stillOpen`），不播。
        val motion = LocalScnuMotion.current
        androidx.compose.ui.viewinterop.AndroidView(
            // `finishedOnly` / `stillOpen` / `petalFillRatio` 都只在 attach 时读，
            // 所以必须在这里设而不是 update 里。
            factory = { context ->
                CamelliaWilt(context).apply {
                    setBackgroundColor(android.graphics.Color.TRANSPARENT)
                    petalFillRatio = 1.25f
                    if (motion) finishedOnly = played else stillOpen = true
                }
            },
            modifier = Modifier
                .fillMaxWidth()
                .height(180.dp),
            update = { view ->
                view.onFinished = {
                    onPlayed()
                    textVisible = true
                }
            },
        )
        // 动画结束才淡入，否则文字和飘落的花瓣抢注意力
        androidx.compose.animation.AnimatedVisibility(
            visible = textVisible,
            enter = androidx.compose.animation.fadeIn(
                androidx.compose.animation.core.tween(600),
            ),
        ) {
            Column(
                Modifier.padding(horizontal = ScnuSpace.l, vertical = ScnuSpace.s),
                horizontalAlignment = Alignment.CenterHorizontally,
            ) {
                Text(
                    "今天的对话额度用完啦",
                    style = ScnuType.RowTitle,
                    color = cs.onSurface,
                    textAlign = TextAlign.Center,
                )
                Spacer(Modifier.height(ScnuSpace.xxs))
                Text(
                    buildString {
                        append("明天 0 点就恢复了。")
                        if (name.isNotBlank()) append("我是$name，明天还在这里等你。")
                        append("先去课表和待办那边转转吧～")
                    },
                    style = ScnuType.RowSummary,
                    color = cs.onSurfaceVariant,
                    textAlign = TextAlign.Center,
                )
            }
        }
    }
}

/**
 * 开场白正在酝酿（2.2.17）。
 *
 * 与 [WaitingLine] 分开写，不只是文案不同：那一套是「正在回答 / 正在查数据」的语气，
 * 而且每 7 秒换一句；开场白通常一两秒就回来，套上去反而像出了问题。
 *
 * @param hasText 兜底文案已经画出来了。那时这一行只是个后缀，不是整颗气泡的内容。
 */
@Composable
private fun GreetingPendingLine(hasText: Boolean) {
    val cs = MaterialTheme.colorScheme
    Row(verticalAlignment = Alignment.CenterVertically) {
        CircularProgressIndicator(Modifier.size(12.dp), strokeWidth = 2.dp)
        Spacer(Modifier.width(ScnuSpace.xs))
        Text(
            if (hasText) "再稍等一下，我换个说法…" else "我先跟你打个招呼…",
            style = ScnuType.Description,
            color = cs.onSurfaceVariant,
        )
    }
}

/**
 * 等待行：转圈 + （超过 [AiWaiting.THRESHOLD_MS]）秒数与提示语。
 *
 * 门槛只在 `AiWaiting` 里定一次（开发时 10 秒，真机反馈后改 3 秒），
 * 这里不写死数字 —— 否则改一处就会与文案脱节。
 *
 * 硬要求：门槛前只显示工具的实际动作（[activity]）或「正在回答…」；
 * 到了才说话。秒数用等宽数字，跳动时不会把文字拉来拉去。
 */
@Composable
private fun WaitingLine(activity: String?, elapsedMs: Long) {
    val cs = MaterialTheme.colorScheme
    val tip = AiWaiting.tipFor(elapsedMs)
    Row(verticalAlignment = Alignment.CenterVertically) {
        CircularProgressIndicator(Modifier.size(14.dp), strokeWidth = 2.dp)
        Spacer(Modifier.width(ScnuSpace.xs))
        if (tip == null) {
            Text(activity ?: "正在回答…", style = ScnuType.Description, color = cs.onSurfaceVariant)
        } else {
            Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
                Text(
                    "${elapsedMs / 1000} 秒 · " + (activity ?: "正在回答"),
                    // 等宽数字：秒数从 9 跳到 10、从 99 跳到 100 时，文字不会横向抖一下。
                    // `ScnuType.Description` 本身不带 `tnum`，这里单独补。
                    style = ScnuType.Description.copy(fontFeatureSettings = "tnum"),
                    color = cs.onSurfaceVariant,
                )
                Text(tip, style = ScnuType.Description, color = cs.onSurfaceVariant)
            }
        }
    }
}

/**
 * 待确认的写操作（2.2.3）。
 *
 * 逐项勾选，默认全选 —— 用户要的是「改之前让我看一眼」，不是「每次都手动点一遍」。
 * 取消按钮在取消时也要走一次循环（见 `AiViewModel.cancelPending`），
 * 因为模型必须收到每一条 tool 回复，否则下一轮会等一个永远不会来的结果。
 */
@Composable
private fun ApprovalCard(
    pending: List<cn.edu.sicnu.scnujw.core.ai.PendingWrite>,
    onApprove: (Set<String>) -> Unit,
    onCancel: () -> Unit,
) {
    val cs = MaterialTheme.colorScheme
    val selected = remember(pending) {
        androidx.compose.runtime.mutableStateMapOf<String, Boolean>()
            .apply { pending.forEach { put(it.call.id, true) } }
    }
    Column(
        Modifier
            .fillMaxWidth()
            .padding(horizontal = ScnuSpace.m, vertical = ScnuSpace.xxs)
            .clip(RoundedCornerShape(12.dp))
            .background(cs.secondaryContainer.copy(alpha = 0.5f))
            .padding(ScnuSpace.s),
    ) {
        Text("AI 想修改你的数据，逐项确认：", style = ScnuType.RowTitle, color = cs.onSurface)
        Spacer(Modifier.height(ScnuSpace.xxs))
        pending.forEach { item ->
            Row(
                Modifier
                    .fillMaxWidth()
                    .clickable { selected[item.call.id] = !(selected[item.call.id] ?: true) }
                    .padding(vertical = 2.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                androidx.compose.material3.Checkbox(
                    checked = selected[item.call.id] ?: true,
                    onCheckedChange = { selected[item.call.id] = it },
                )
                Text(
                    item.action.label,
                    style = ScnuType.RowSummary,
                    color = cs.onSurface,
                    modifier = Modifier.weight(1f),
                )
            }
        }
        Spacer(Modifier.height(ScnuSpace.xs))
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(ScnuSpace.xs)) {
            val count = pending.count { selected[it.call.id] ?: true }
            ScnuPrimaryButton(
                text = if (count == 0) "写入所选" else "写入所选（$count）",
                onClick = { onApprove(pending.filter { selected[it.call.id] ?: true }.map { it.call.id }.toSet()) },
                enabled = count > 0,
                modifier = Modifier.weight(1f),
            )
            ScnuPrimaryButton(
                text = "全部取消",
                onClick = onCancel,
                variant = ScnuButtonVariant.Secondary,
                modifier = Modifier.weight(1f),
            )
        }
    }
}

/* ─────────────────────────── 抽屉 ─────────────────────────── */

/** 手机上的覆盖式抽屉：遮罩 + 从左侧滑入。 */
@Composable
private fun DrawerOverlay(
    open: Boolean,
    onClose: () -> Unit,
    content: @Composable () -> Unit,
) {
    val cs = MaterialTheme.colorScheme
    val motionOn = LocalScnuMotion.current
    AnimatedVisibility(
        visible = open,
        enter = if (motionOn) fadeIn(tween(ScnuMotion.enterMillis)) else fadeIn(tween(0)),
        exit = if (motionOn) fadeOut(tween(ScnuMotion.exitMillis)) else fadeOut(tween(0)),
    ) {
        Box(
            Modifier
                .fillMaxSize()
                .background(Color.Black.copy(alpha = 0.32f))
                .clickable(onClick = onClose),
        ) {
            AnimatedVisibility(
                visible = open,
                enter = if (motionOn) {
                    slideInHorizontally(tween(ScnuMotion.enterMillis)) { -it }
                } else {
                    slideInHorizontally(tween(0)) { -it }
                },
                exit = if (motionOn) {
                    slideOutHorizontally(tween(ScnuMotion.exitMillis)) { -it }
                } else {
                    slideOutHorizontally(tween(0)) { -it }
                },
            ) {
                Box(
                    Modifier
                        .fillMaxWidth(0.45f)
                        .widthIn(max = 380.dp)
                        .fillMaxHeight()
                        .background(cs.surface)
                        // 抽屉本体吞掉点击，避免点内容时把抽屉关掉
                        .clickable(enabled = false) { },
                ) {
                    content()
                }
            }
        }
    }
}

/**
 * 抽屉内容（手机覆盖层 / 平板左列共用）：
 * 新建对话 → 对话记录 → 记忆 → 配置摘要。
 */
@Composable
private fun DrawerContent(
    vm: AiViewModel,
    nav: NavController,
    modifier: Modifier = Modifier,
    compact: Boolean,
    /** 2.2.6：头像开关的当前值；由 [ChatColumn] 提供，两处（手机抽屉 / 平板左栏）同一份。 */
    avatarOn: Boolean = true,
    onAvatarChange: (Boolean) -> Unit = {},
    onNavigate: () -> Unit = {},
) {
    val cs = MaterialTheme.colorScheme
    val ctx = LocalContext.current
    var renaming by remember { mutableStateOf<AiSession?>(null) }
    var renameText by remember { mutableStateOf("") }
    var deleting by remember { mutableStateOf<AiSession?>(null) }
    // 2.2.15 起平板左栏（compact）与手机抽屉都从顶栏下方开始 —— 让位已经由
    // `AiScreen` 那一层统一给了，这里不再自己加，否则会叠两次。
    Column(modifier) {
        // 新建
        Row(
            Modifier
                .fillMaxWidth()
                .clickable {
                    vm.newSession()
                    onNavigate()
                }
                .padding(horizontal = ScnuSpace.m, vertical = ScnuSpace.s),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Icon(Icons.Filled.Add, contentDescription = null, tint = cs.primary, modifier = Modifier.size(20.dp))
            Spacer(Modifier.width(ScnuSpace.xs))
            Text("新建对话", style = ScnuType.RowTitle, color = cs.primary)
        }
        ScnuDivider()

        LazyColumn(Modifier.weight(1f).fillMaxWidth()) {
            item("sess-title") {
                ScnuSectionTitle("对话记录", modifier = Modifier.padding(ScnuSpace.m))
            }
            items(vm.sessions, key = { it.id }) { session ->
                SessionRow(
                    session = session,
                    active = session.id == vm.activeId,
                    onSelect = {
                        vm.selectSession(session.id)
                        onNavigate()
                    },
                    onRename = { renaming = session; renameText = session.title },
                    onDelete = { deleting = session },
                )
            }
            if (vm.sessions.isEmpty()) {
                item("sess-empty") {
                    Text(
                        "还没有对话",
                        style = ScnuType.Caption,
                        color = cs.onSurfaceVariant,
                        modifier = Modifier.padding(horizontal = ScnuSpace.m, vertical = ScnuSpace.xs),
                    )
                }
            }

            item("mem-entry") {
                Spacer(Modifier.height(ScnuSpace.s))
                ScnuSectionTitle(
                    "记忆与用量",
                    count = if (vm.memories.isEmpty()) null else "${vm.memories.size} 条",
                    modifier = Modifier.padding(horizontal = ScnuSpace.m, vertical = ScnuSpace.xs),
                )
                // 2.2.14：记忆不再在抽屉里明文铺开 —— 60 条会把整个抽屉铺满，
                // 而且它是要「管理」的东西，不是要「扫一眼」的东西。改成一行入口。
                Row(
                    Modifier
                        .fillMaxWidth()
                        .clickable {
                            onNavigate()
                            nav.navigate("ai_insight")
                        }
                        .padding(horizontal = ScnuSpace.m, vertical = ScnuSpace.s),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Column(Modifier.weight(1f)) {
                        Text(
                            "记忆与用量统计",
                            style = ScnuType.RowSummary,
                            color = cs.onSurface,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                        Text(
                            if (vm.memories.isEmpty()) {
                                "聊过几轮后会记住你的专业、目标与固定安排"
                            } else {
                                "已记住 ${vm.memories.size} 条 · 查看或清理"
                            },
                            style = ScnuType.Caption,
                            color = cs.onSurfaceVariant,
                            maxLines = 2,
                            overflow = TextOverflow.Ellipsis,
                        )
                    }
                    Text("查看", style = ScnuType.Caption, color = cs.primary)
                }
            }
            item("mem-gap") { Spacer(Modifier.height(ScnuSpace.m)) }
        }

        ScnuDivider()
        // 2.2.6：头像开关。平板与手机共用这一份偏好，不做「手机关了平板还开着」。
        Row(
            Modifier
                .fillMaxWidth()
                .padding(horizontal = ScnuSpace.m, vertical = ScnuSpace.xs),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Text(
                "显示助手头像",
                style = ScnuType.RowSummary,
                color = cs.onSurface,
                modifier = Modifier.weight(1f),
            )
            cn.edu.sicnu.scnujw.ui.common.ScnuCouiSwitch(
                checked = avatarOn,
                onCheckedChange = { on ->
                    AiAvatarPrefs.setOn(ctx, on)
                    onAvatarChange(on)
                },
            )
        }

        // 配置摘要（只读）：点进配置页改
        ScnuDivider()
        val cfg = vm.config
        Row(
            Modifier
                .fillMaxWidth()
                .clickable {
                    onNavigate()
                    nav.navigate("ai_service")
                }
                .padding(horizontal = ScnuSpace.m, vertical = ScnuSpace.s),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Column(Modifier.weight(1f)) {
                // 2.2.14：两边都不显示模型名。官方模式下那个模型是服务器按级挑的，
                // 属于运营信息；自配模式下显示模型名则会让人以为「换模型」是个可操作项，
                // 其实要点进「AI 服务」才能改。
                Text(
                    when {
                        cfg?.official == true && cfg.usable -> "官方服务"
                        cfg?.usable == true -> cn.edu.sicnu.scnujw.core.ai.AiProviders.labelOf(cfg.providerId)
                            .ifBlank { cfg.name }
                        else -> "未配置 AI 服务"
                    },
                    style = ScnuType.RowSummary,
                    color = cs.onSurface,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
                Text(
                    when {
                        cfg?.official == true && cfg.usable -> "Dreamcamellia 官方中转 · 无需填写 Key"
                        cfg?.usable == true -> "已配置 · Key ${cfg.maskedKey}"
                        else -> "登录后就默认能用，不需要配置"
                    },
                    style = ScnuType.Caption,
                    color = cs.onSurfaceVariant,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }
            Text("AI 服务", style = ScnuType.Caption, color = cs.primary)
        }
        Spacer(Modifier.height(LocalScnuNavBarInset.current))
    }

    if (renaming != null) {
        ScnuInputDialog(
            visible = true,
            onDismissRequest = { renaming = null },
            title = "重命名对话",
            value = renameText,
            onValueChange = { renameText = it },
            confirmText = "保存",
            onConfirm = {
                renaming?.let { vm.renameSession(it.id, renameText) }
                renaming = null
            },
            placeholder = "对话标题",
        )
    }
    if (deleting != null) {
        val target = deleting!!
        ScnuDialog(
            visible = true,
            onDismissRequest = { deleting = null },
            title = "删除这个对话？",
            message = "「${target.title}」的聊天记录会被删除，长期记忆不受影响。",
            confirmText = "删除",
            onConfirm = {
                vm.deleteSession(target.id)
                deleting = null
            },
            dismissText = "取消",
            destructive = true,
        )
    }
    // 清空记忆的入口只在有记忆时出现，放在列表底部的一个小动作里更合适；
    // 这里保持抽屉简洁，不做额外按钮（用户确认删除单条已足够）。
    @Suppress("UNUSED_VARIABLE")
    val unused = ctx
}

@Composable
private fun SessionRow(
    session: AiSession,
    active: Boolean,
    onSelect: () -> Unit,
    onRename: () -> Unit,
    onDelete: () -> Unit,
) {
    val cs = MaterialTheme.colorScheme
    var menu by remember { mutableStateOf(false) }
    Box {
        Row(
            Modifier
                .fillMaxWidth()
                .background(if (active) cs.secondaryContainer else Color.Transparent)
                .clickable(onClick = onSelect)
                .padding(horizontal = ScnuSpace.m, vertical = ScnuSpace.s),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Text(
                session.title,
                style = ScnuType.RowSummary,
                color = if (active) cs.onSecondaryContainer else cs.onSurface,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.weight(1f),
            )
            Icon(
                Icons.Filled.MoreVert,
                contentDescription = "更多",
                tint = cs.onSurfaceVariant,
                modifier = Modifier
                    .size(18.dp)
                    .clip(RoundedCornerShape(50))
                    .clickable { menu = true }
                    .padding(2.dp),
            )
        }
        androidx.compose.material3.DropdownMenu(expanded = menu, onDismissRequest = { menu = false }) {
            androidx.compose.material3.DropdownMenuItem(
                text = { Text("重命名") },
                onClick = { menu = false; onRename() },
            )
            androidx.compose.material3.DropdownMenuItem(
                text = { Text("删除") },
                onClick = { menu = false; onDelete() },
            )
        }
    }
}
