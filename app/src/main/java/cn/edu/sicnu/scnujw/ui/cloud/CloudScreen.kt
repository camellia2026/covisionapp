package cn.edu.sicnu.scnujw.ui.cloud

import cn.edu.sicnu.scnujw.core.cloud.CloudSessionStore
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.unit.dp
import androidx.lifecycle.viewmodel.compose.viewModel
import androidx.navigation.NavController
import cn.edu.sicnu.scnujw.core.cloud.CloudEndpoint
import cn.edu.sicnu.scnujw.ui.common.LocalScnuNavBarInset
import cn.edu.sicnu.scnujw.ui.common.ScnuButtonVariant
import cn.edu.sicnu.scnujw.ui.common.ScnuDivider
import cn.edu.sicnu.scnujw.ui.common.ScnuGroup
import cn.edu.sicnu.scnujw.ui.common.ScnuNotice
import cn.edu.sicnu.scnujw.ui.common.ScnuNoticeTone
import cn.edu.sicnu.scnujw.ui.common.ScnuPage
import cn.edu.sicnu.scnujw.ui.common.ScnuPrimaryButton
import cn.edu.sicnu.scnujw.ui.common.ScnuRow
import cn.edu.sicnu.scnujw.ui.common.ScnuSectionTitle
import cn.edu.sicnu.scnujw.ui.common.ScnuTextField
import cn.edu.sicnu.scnujw.ui.common.scnuTopInset
import cn.edu.sicnu.scnujw.ui.theme.ScnuSpace
import cn.edu.sicnu.scnujw.ui.theme.ScnuType
import com.itos.coui.scroll.couiVerticalScroll

/**
 * 云同步（route `cloud`，从「我的 → 个性化」进入）。
 *
 * 两种形态，与 AI 配置页同一个骨架：
 *  - **未登录**：服务器地址 / 用户名 / 密码 + 登录；
 *  - **已登录**：账号卡 + 立即同步 + 退出登录。
 *
 * 与「登录状态」卡（学校 CAS）是两件事，页面上必须说清楚 ——
 * 用户很容易以为「这里连上了就等于教务也登录了」。
 */
@Composable
fun CloudScreen(
    nav: NavController,
    vm: CloudViewModel = viewModel(),
) {
    val ctx = LocalContext.current
    // 2.2.13：本页只做同步，登录动作在「账号管理」页。从那边登录后回到这里，
    // 必须重新读一次登录态，否则页面会一直停在「先去登录」。
    val sessionKey = CloudSessionStore.load(ctx).token.orEmpty()
    LaunchedEffect(sessionKey) { vm.load() }

    ScnuPage(
        title = "云同步",
        wideMaxWidth = 720.dp,
        onBack = { nav.popBackStack() },
        largeTitle = false,
    ) { padding ->
        if (vm.loggedIn) {
            ConnectedBody(vm = vm, padding = padding, onBack = { nav.popBackStack() })
        } else {
            SignedOutRedirect(padding = padding, onOpenAccount = { nav.navigate("account") })
        }
    }
}

/**
 * 未登录时不在本页给登录表单（2.2.13 打磨）。
 *
 * 原来这里也有一套「用户名 + 密码」，与「账号管理」页的登录/注册/找回三合一重复 ——
 * 两处都能登录，改一处忘另一处是必然的。现在只留一个去向。
 */
@Composable
private fun SignedOutRedirect(padding: PaddingValues, onOpenAccount: () -> Unit) {
    val cs = MaterialTheme.colorScheme
    Column(
        Modifier
            .fillMaxSize()
            .padding(padding)
            .padding(
                PaddingValues(
                    start = ScnuSpace.m,
                    end = ScnuSpace.m,
                    top = scnuTopInset() + ScnuSpace.s,
                    bottom = ScnuSpace.xl + LocalScnuNavBarInset.current,
                ),
            ),
        verticalArrangement = Arrangement.spacedBy(ScnuSpace.m),
    ) {
        ScnuNotice(
            text = "云同步是登录之后的能力：先登录 Dreamcamellia 账号，才能在多台设备之间同步课表与待办。",
            tone = ScnuNoticeTone.Info,
        )
        ScnuPrimaryButton(
            text = "去登录 / 注册",
            onClick = onOpenAccount,
            modifier = Modifier.fillMaxWidth(),
        )
        Text(
            "它和学校教务的登录是两回事 —— 登录这里不会让教务也登录。",
            style = ScnuType.Caption,
            color = cs.onSurfaceVariant,
        )
    }
}

@Composable
private fun ConnectedBody(vm: CloudViewModel, padding: PaddingValues, onBack: () -> Unit) {
    val cs = MaterialTheme.colorScheme
    val user = vm.user
    Column(
        Modifier
            .fillMaxSize()
            .padding(padding)
            .couiVerticalScroll(rememberScrollState())
            .padding(
                PaddingValues(
                    start = ScnuSpace.m,
                    end = ScnuSpace.m,
                    top = scnuTopInset() + ScnuSpace.s,
                    bottom = ScnuSpace.xl + LocalScnuNavBarInset.current,
                ),
            ),
        verticalArrangement = Arrangement.spacedBy(ScnuSpace.m),
    ) {
        ScnuSectionTitle("账号")
        ScnuGroup {
            ScnuRow(
                title = user?.label ?: "已登录",
                summary = buildString {
                    append("@${user?.username.orEmpty()}")
                    user?.studentNo?.takeIf { it.isNotBlank() }?.let {
                        append(" · 学号 ")
                        append(it)
                    }
                    if (user?.identityVerified == true) append(" · 已核验学籍")
                },
            )
            ScnuDivider()
        }

        ScnuSectionTitle("同步")
        ScnuGroup {
            ScnuRow(
                title = "同步的内容",
                summary = "本地课程 · 待办（条目/长期任务/项目/完成记录）· 培养计划进度",
            )
            ScnuDivider()
            ScnuRow(
                title = "不同步的内容",
                summary = "学校登录凭据、AI Key、取件与淋浴账号、AI 对话记录",
            )
        }

        if (vm.lastSyncText.isNotBlank()) {
            ScnuNotice(text = vm.lastSyncText, tone = ScnuNoticeTone.Info)
        }

        ScnuPrimaryButton(
            text = if (vm.syncing) "同步中…" else "立即同步",
            onClick = { vm.syncNow() },
            enabled = !vm.syncing && !vm.busy,
            modifier = Modifier.fillMaxWidth(),
        )
        vm.error?.let { ScnuNotice(text = it, tone = ScnuNoticeTone.Error) }
        vm.notice?.let { ScnuNotice(text = it, tone = ScnuNoticeTone.Info) }

        // 2.2.13：本页不提供「退出登录」—— 身份操作归「账号管理」页，
        // 两处都能登出只会让人担心「这里退了那里是不是还在」。
        Text(
            "要退出登录请到「账号管理」。退出只清本机凭据，云端数据不动。",
            style = ScnuType.Caption,
            color = cs.onSurfaceVariant,
        )
    }
}
