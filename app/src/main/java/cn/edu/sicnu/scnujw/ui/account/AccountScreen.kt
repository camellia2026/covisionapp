package cn.edu.sicnu.scnujw.ui.account

import cn.edu.sicnu.scnujw.ui.common.ScnuInputDialog
import cn.edu.sicnu.scnujw.ui.common.ScnuDialog
import cn.edu.sicnu.scnujw.ui.common.quiet
import cn.edu.sicnu.scnujw.BuildConfig
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.imePadding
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
import cn.edu.sicnu.scnujw.ui.common.ScnuOption
import cn.edu.sicnu.scnujw.ui.common.ScnuOptionDialog
import cn.edu.sicnu.scnujw.ui.common.ScnuPage
import cn.edu.sicnu.scnujw.ui.common.ScnuPrimaryButton
import cn.edu.sicnu.scnujw.ui.common.ScnuRow
import cn.edu.sicnu.scnujw.ui.common.ScnuSectionTitle
import cn.edu.sicnu.scnujw.ui.common.ScnuSegmented
import cn.edu.sicnu.scnujw.ui.common.ScnuTextField
import cn.edu.sicnu.scnujw.ui.common.scnuTopInset
import cn.edu.sicnu.scnujw.ui.theme.ScnuSpace
import cn.edu.sicnu.scnujw.ui.theme.ScnuType
import com.itos.coui.scroll.couiVerticalScroll

/**
 * debug 构建下的只读服务器回显。
 *
 * 只是给我们自己确认「这台机器连的是哪个服务端」用的：地址已经写死在
 * `BuildConfig.CLOUD_BASE_URL`，界面上没有可编辑入口。release 包里这段不渲染。
 */
@Composable
private fun accountsDebugHint(cs: androidx.compose.material3.ColorScheme) {
    if (!BuildConfig.DEBUG) return
    Text(
        text = "服务器：${BuildConfig.CLOUD_BASE_URL}（仅调试构建显示）",
        style = ScnuType.Caption,
        color = cs.onSurfaceVariant.copy(alpha = 0.6f),
        modifier = Modifier.fillMaxWidth(),
    )
}

/**
 * Dreamcamellia 账号（2.2.13，route `account`）。
 *
 * ## 它取代了什么
 *
 * 2.2.4 起教务登录页底部常驻一个「管理员登录（本地测试）」按钮 —— 那是**包的属性**，
 * 任何人拿到 `ADMIN_TOOLS=true` 的包就能点。2.2.13 起管理员是**账号的属性**，
 * 所以那个位置换成「已有 Dreamcamellia 账号？登录 / 注册」，管理员本地模式
 * 只在 debug 包里还留着。
 *
 * ## 它不改变进门条件
 *
 * 「登录 Dreamcamellia 账号」**不是**进 App 的第二条路。`AppScaffold` 的 `loggedIn`
 * 仍然只看教务会话，所以点这里登录完还是要去登录教务系统。
 * 这一点必须在页面上说清楚，否则用户会以为自己绕过去了。
 *
 * ## 和「云同步」页的分工
 *
 * `account` 管身份（我是谁、怎么找回、怎么关联教务）；
 * `cloud` 管同步（把数据推上去/拉下来）。登录成功后两者共用同一个会话存储。
 */
@Composable
fun AccountScreen(
    nav: NavController,
    vm: AccountViewModel = viewModel(),
) {
    val ctx = LocalContext.current
    LaunchedEffect(Unit) { vm.load() }

    ScnuPage(
        title = "账号",
        wideMaxWidth = 720.dp,
        onBack = { nav.popBackStack() },
        largeTitle = false,
    ) { padding ->
        if (vm.loggedIn) {
            SignedInBody(vm = vm, padding = padding, onOpenSync = { nav.navigate("cloud") })
        } else {
            SignedOutBody(vm = vm, padding = padding)
        }
    }

    // 改邮箱弹层（2.2.13）
    if (vm.editingEmail) {
        EmailEditorDialog(vm)
    }

    // 注册后没填邮箱：提示一次，可跳过（写过 prefs 就不再出现）
    if (vm.suggestEmail) {
        ScnuDialog(
            visible = true,
            title = "补个邮箱吧",
            message = "填了并验证过的邮箱，忘记密码时才能自己找回。" +
                "现在不填也行，之后在「当前账号」里随时能补。",
            confirmText = "去填",
            onConfirm = {
                vm.dismissEmailSuggestion()
                vm.openEmailEditor()
            },
            dismissText = "以后再说",
            onDismiss = { vm.dismissEmailSuggestion() },
            onDismissRequest = { vm.dismissEmailSuggestion() },
        )
    }

    // 首次同步：登录/注册刚完成、且本机有数据时会弹一次。
    // 三种选择的语义在 FirstSyncPolicy 里，界面只负责把话说清楚。
    if (vm.askFirstSync) {
        ScnuOptionDialog(
            visible = true,
            title = "发现两边的数据不一样",
            options = listOf(
                ScnuOption("merge", "合并（推荐）", "两边取并集；冲突时留更新时间较新的那份"),
                ScnuOption("remote", "只用云端", "以云端为准，本机这段时间新增的内容会被覆盖"),
                ScnuOption("local", "只用本地", "以本机为准全量上传，云端已有的会被本机覆盖"),
            ),
            selected = null,
            onSelect = { key ->
                vm.clearFirstSyncPrompt()
                vm.rememberSyncChoice(key)
                nav.navigate("cloud")
            },
            onDismissRequest = { vm.clearFirstSyncPrompt() },
        )
    }
}

/* ─────────────────────── 未登录：三种形态 ─────────────────────── */

@Composable
private fun SignedOutBody(vm: AccountViewModel, padding: PaddingValues) {
    val cs = MaterialTheme.colorScheme
    // 2.2.13：Tab 只暴露「登录 / 注册」两项。
    //
    // 「找回密码」是低频操作，摆在同一个分段控件里会让人以为它是第三种「进门方式」——
    // 它其实是登录失败之后的补救。商业软件通行做法是放到表单下方的小字里。
    val tabs = listOf(
        AccountViewModel.Mode.LOGIN to "登录",
        AccountViewModel.Mode.REGISTER to "注册",
    )
    // 进入找回形态时 Tab 仍停在「登录」上（它确实是登录的分支），
    // 用上方一行「← 返回登录」给出退路。
    val activeTab = if (vm.mode == AccountViewModel.Mode.RECOVER) {
        AccountViewModel.Mode.LOGIN
    } else {
        vm.mode
    }
    val scroll = rememberScrollState()

    // 2.2.15：错误/成功提示从列尾挪到表单**上方**。
    //
    // 之前它排在整张表单、「忘记密码？」之后 —— 用户点「创建账号」失败时，
    // 可见区域里一个像素都没变，反馈在屏幕外。用户反馈的「点了没反应」，
    // 很大一部分就是这句话看不见。
    //
    // 同时给表单补上 imePadding()：根 Scaffold 只让开系统栏，键盘弹起时
    // 不会缩窗口（edge-to-edge），不挂 imePadding 的话按钮和提示一起被盖住。
    LaunchedEffect(vm.error) {
        if (vm.error != null) scroll.animateScrollTo(0)
    }

    Column(
        Modifier
            .fillMaxSize()
            .padding(padding)
            .imePadding()
            .couiVerticalScroll(scroll)
            .padding(
                PaddingValues(
                    start = ScnuSpace.m,
                    end = ScnuSpace.m,
                    top = scnuTopInset() + ScnuSpace.s,
                    bottom = ScnuSpace.xl + ScnuSpace.m + LocalScnuNavBarInset.current,
                ),
            ),
        verticalArrangement = Arrangement.spacedBy(ScnuSpace.m),
    ) {
        ScnuNotice(
            text = "Dreamcamellia 账号用来标识你这个人：官方 AI 服务靠它准入，" +
                "多设备同步也靠它对齐数据。它和学校教务的登录是两回事。",
            tone = ScnuNoticeTone.Info,
        )

        ScnuSegmented(
            options = tabs,
            selected = tabs.first { it.first == activeTab },
            onSelect = { vm.switchTo(it.first) },
            label = { it.second },
        )

        if (vm.mode == AccountViewModel.Mode.RECOVER) {
            Text(
                "← 返回登录",
                style = ScnuType.Caption,
                color = cs.primary,
                modifier = Modifier.quiet(onClick = { vm.switchTo(AccountViewModel.Mode.LOGIN) }),
            )
        }

        vm.error?.let { ScnuNotice(text = it, tone = ScnuNoticeTone.Error) }
        vm.notice?.let { ScnuNotice(text = it, tone = ScnuNoticeTone.Info) }

        when (vm.mode) {
            AccountViewModel.Mode.LOGIN -> LoginForm(vm)
            AccountViewModel.Mode.REGISTER -> RegisterForm(vm)
            AccountViewModel.Mode.RECOVER -> RecoverForm(vm)
        }

        // 只有「登录」形态才给「忘记密码？」。注册形态下用户本来就在建新号，
        // 再给一个找回入口是噪音。
        if (vm.mode == AccountViewModel.Mode.LOGIN) {
            Text(
                "忘记密码？",
                style = ScnuType.Caption,
                color = cs.primary,
                modifier = Modifier.quiet(onClick = { vm.switchTo(AccountViewModel.Mode.RECOVER) }),
            )
        }

        accountsDebugHint(cs)
    }
}

@Composable
private fun LoginForm(vm: AccountViewModel) {
    ScnuSectionTitle("账号")
    ScnuTextField(value = vm.username, onValueChange = vm::onUsernameChange, label = "用户名")
    ScnuTextField(
        value = vm.password,
        onValueChange = vm::onPasswordChange,
        label = "密码",
        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Password),
        visualTransformation = PasswordVisualTransformation(),
    )
    Spacer(Modifier.height(ScnuSpace.xs))
    ScnuPrimaryButton(
        text = if (vm.busy) "登录中…" else "登录",
        onClick = { vm.login() },
        enabled = !vm.busy,
        modifier = Modifier.fillMaxWidth(),
    )
}

@Composable
private fun RegisterForm(vm: AccountViewModel) {
    val cs = MaterialTheme.colorScheme
    ScnuSectionTitle("新账号")
    // 2.2.15：字段级错误。以前三条输入只在点按钮之后才由服务端/ViewModel 回一句，
    // 且提示在整张表单下方；现在错在哪个框就写在哪个框下面，改一个字符就消失。
    // 口径与服务端 account.ts 的 USERNAME_RE 一致（3–32 位、字母数字下划线点横线）。
    val nameError = when {
        vm.username.isEmpty() -> null
        vm.username.length < 3 -> "用户名至少 3 位"
        !AccountViewModel.isValidUsername(vm.username) -> "只能用字母、数字、下划线、点和短横线"
        else -> null
    }
    ScnuTextField(
        value = vm.username,
        onValueChange = vm::onUsernameChange,
        label = "用户名",
        placeholder = "3–32 位，字母或数字",
        error = nameError,
    )
    ScnuTextField(
        value = vm.password,
        onValueChange = vm::onPasswordChange,
        label = "密码（至少 6 位）",
        error = if (vm.password.isNotEmpty() && vm.password.length < 6) "至少 6 位" else null,
        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Password),
        visualTransformation = PasswordVisualTransformation(),
    )
    ScnuTextField(
        value = vm.password2,
        onValueChange = vm::onPassword2Change,
        label = "再输一次密码",
        error = if (vm.password2.isNotEmpty() && vm.password != vm.password2) "两次输入不一致" else null,
        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Password),
        visualTransformation = PasswordVisualTransformation(),
    )
    ScnuTextField(
        value = vm.registerEmail,
        onValueChange = vm::onRegisterEmailChange,
        label = "邮箱（选填）",
        placeholder = "name@example.com",
        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Email),
    )
    Text(
        "只有验证过的邮箱才能用来找回密码。不填也能用，但忘了密码就找不回来了。",
        style = ScnuType.Caption,
        color = cs.onSurfaceVariant,
    )
    Spacer(Modifier.height(ScnuSpace.xs))
    ScnuPrimaryButton(
        text = if (vm.busy) "创建中…" else "创建账号",
        onClick = { vm.register() },
        enabled = !vm.busy,
        modifier = Modifier.fillMaxWidth(),
    )
}

@Composable
private fun RecoverForm(vm: AccountViewModel) {
    val cs = MaterialTheme.colorScheme
    ScnuSectionTitle("找回密码")
    ScnuTextField(
        value = vm.registerEmail,
        onValueChange = vm::onRegisterEmailChange,
        label = "注册时验证过的邮箱",
        placeholder = "name@example.com",
        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Email),
    )
    ScnuPrimaryButton(
        text = if (vm.busy) "发送中…" else "发送验证码",
        onClick = { vm.forgotPassword() },
        enabled = !vm.busy,
        variant = ScnuButtonVariant.Secondary,
        modifier = Modifier.fillMaxWidth(),
    )

    if (vm.codeSentTo.isNotBlank()) {
        ScnuDivider()
        ScnuTextField(
            value = vm.emailCode,
            onValueChange = vm::onEmailCodeChange,
            label = "验证码",
            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
        )
        ScnuTextField(
            value = vm.password,
            onValueChange = vm::onPasswordChange,
            label = "新密码（至少 6 位）",
            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Password),
            visualTransformation = PasswordVisualTransformation(),
        )
        ScnuTextField(
            value = vm.password2,
            onValueChange = vm::onPassword2Change,
            label = "再输一次新密码",
            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Password),
            visualTransformation = PasswordVisualTransformation(),
        )
        Spacer(Modifier.height(ScnuSpace.xs))
        ScnuPrimaryButton(
            text = if (vm.busy) "重置中…" else "重置密码",
            onClick = { vm.resetPassword() },
            enabled = !vm.busy,
            modifier = Modifier.fillMaxWidth(),
        )
        Text(
            "重置成功后，该账号在其它设备上的登录会全部失效。",
            style = ScnuType.Caption,
            color = cs.onSurfaceVariant,
        )
    }
}

/* ─────────────────────── 已登录 ─────────────────────── */

@Composable
private fun SignedInBody(
    vm: AccountViewModel,
    padding: PaddingValues,
    onOpenSync: () -> Unit,
) {
    val cs = MaterialTheme.colorScheme
    // `vm.loggedIn` 只保证有会话，不保证会话里带用户资料（解析失败时 user 可能为 null）。
    // 这里直接兜底成「回到未登录形态」的文案，而不是让整页在 `user.xxx` 上崩掉。
    val user = vm.user
    if (user == null) {
        ScnuNotice(
            text = "登录信息读取失败，请重新登录。",
            tone = ScnuNoticeTone.Error,
        )
        return
    }
    Column(
        Modifier
            .fillMaxSize()
            .padding(padding)
            .imePadding()
            .couiVerticalScroll(rememberScrollState())
            .padding(
                PaddingValues(
                    start = ScnuSpace.m,
                    end = ScnuSpace.m,
                    top = scnuTopInset() + ScnuSpace.s,
                    bottom = ScnuSpace.xl + ScnuSpace.m + LocalScnuNavBarInset.current,
                ),
            ),
        verticalArrangement = Arrangement.spacedBy(ScnuSpace.m),
    ) {
        ScnuSectionTitle("当前账号")
        ScnuGroup {
            ScnuRow(title = user.label, summary = "@${user.username}")
            val studentNo = user.studentNo?.takeIf { it.isNotBlank() }
            if (studentNo != null) {
                ScnuRow(title = "已关联教务", summary = "学号 $studentNo")
            } else {
                ScnuRow(
                    title = "未关联教务",
                    summary = "登录一次教务系统后会自动关联（不会上传你的教务密码）",
                )
            }
            // 2.2.13：邮箱行可点 —— 之前它是只读的，注册时没填就再也补不上，
            // 忘了密码也找不回。服务端 `PATCH /api/auth/profile` 一直支持改邮箱，
            // App 侧从来没接（这是漏接，不是设计取舍）。
            ScnuRow(
                title = "邮箱",
                summary = when {
                    user.email.isNullOrBlank() -> "未填写 · 点这里补上，忘记密码时才能找回"
                    user.emailVerified -> "${user.email} · 已验证"
                    else -> "${user.email} · 未验证（不能用于找回密码）"
                },
                trailing = {
                    Text(
                        if (user.email.isNullOrBlank()) "填写" else "修改",
                        style = ScnuType.Caption,
                        color = MaterialTheme.colorScheme.primary,
                    )
                },
                onClick = { vm.openEmailEditor() },
            )
        }

        // 邮箱验证：只在「填了但没验证」时才出现，避免给已经验证过的人多一个入口
        if (!user.email.isNullOrBlank() && !user.emailVerified) {
            ScnuSectionTitle("验证邮箱")
            ScnuTextField(
                value = vm.emailCode,
                onValueChange = vm::onEmailCodeChange,
                label = "验证码",
                keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
            )
            ScnuPrimaryButton(
                text = if (vm.busy) "处理中…" else "发送验证码",
                onClick = { vm.sendEmailCode() },
                enabled = !vm.busy,
                variant = ScnuButtonVariant.Secondary,
                modifier = Modifier.fillMaxWidth(),
            )
            if (vm.codeSentTo.isNotBlank()) {
                ScnuPrimaryButton(
                    text = if (vm.busy) "验证中…" else "确认验证",
                    onClick = { vm.verifyEmail() },
                    enabled = !vm.busy,
                    modifier = Modifier.fillMaxWidth(),
                )
            }
        }

        ScnuSectionTitle("同步")
        ScnuGroup {
            ScnuRow(
                title = "多设备同步",
                summary = "课表、待办、培养计划进度",
                onClick = onOpenSync,
            )
        }

        ScnuDivider()
        ScnuPrimaryButton(
            text = "退出登录",
            onClick = { vm.logout() },
            variant = ScnuButtonVariant.Destructive,
            modifier = Modifier.fillMaxWidth(),
        )
        Text(
            "退出登录只清本机的账号凭据，云端数据不动；教务系统的登录状态也不受影响。",
            style = ScnuType.Caption,
            color = cs.onSurfaceVariant,
        )

        vm.error?.let { ScnuNotice(text = it, tone = ScnuNoticeTone.Error) }
        vm.notice?.let { ScnuNotice(text = it, tone = ScnuNoticeTone.Info) }
    }
}

/**
 * 改邮箱弹层（2.2.13）。
 *
 * 用 `ScnuInputDialog` 而不是往 `ScnuDialog` 的 content 里塞输入框：
 * 前者已经处理好「窗口获焦后自动聚焦、键盘避让、清除按钮」，
 * 后者这些全要调用方自己来。
 *
 * 允许清空（用户不想留联系方式）。清空之后不能用邮箱找回密码 ——
 * 这一点必须写在 message 里，否则用户以为「删掉邮箱没影响」，
 * 等忘了密码才发现救不回来。
 */
@Composable
private fun EmailEditorDialog(vm: AccountViewModel) {
    val current = vm.session?.user?.email.orEmpty()
    ScnuInputDialog(
        visible = true,
        title = if (current.isBlank()) "填写邮箱" else "修改邮箱",
        value = vm.emailDraft,
        onValueChange = vm::onEmailDraftChange,
        confirmText = if (vm.busy) "保存中…" else "保存",
        onConfirm = { vm.saveEmail() },
        message = if (current.isBlank()) {
            "保存后需要验证一次，验证通过才能用于找回密码。"
        } else {
            "改完之后旧邮箱立即失效，新邮箱需要重新验证。" +
                "留空并保存 = 清除邮箱，之后不能再用邮箱找回密码。"
        },
        placeholder = "name@example.com",
        dismissText = "取消",
        onDismiss = { vm.closeEmailEditor() },
        onDismissRequest = { vm.closeEmailEditor() },
        confirmEnabled = !vm.busy,
    )
    // 校验失败的提示走页面级 notice（输入弹层本身没有错误槽）
    vm.error?.let { err ->
        LaunchedEffect(err) { }
        Text(
            err,
            style = ScnuType.Caption,
            color = MaterialTheme.colorScheme.error,
        )
    }
}
