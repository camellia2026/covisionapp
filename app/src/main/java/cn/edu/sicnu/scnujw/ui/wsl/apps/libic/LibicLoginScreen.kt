package cn.edu.sicnu.scnujw.ui.wsl.apps.libic

import android.graphics.Bitmap
import android.graphics.BitmapFactory
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.KeyboardOptions
import com.itos.coui.scroll.couiVerticalScroll
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.unit.dp
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import androidx.lifecycle.viewmodel.compose.viewModel
import cn.edu.sicnu.scnujw.core.wsl.libic.LibicClient
import cn.edu.sicnu.scnujw.core.wsl.libic.LibicLoginChallenge
import cn.edu.sicnu.scnujw.core.wsl.libic.LibicSession
import cn.edu.sicnu.scnujw.ui.common.LIBIC_DEFAULT_PWD
import cn.edu.sicnu.scnujw.ui.common.ScnuButtonVariant
import cn.edu.sicnu.scnujw.ui.common.ScnuGroup
import cn.edu.sicnu.scnujw.ui.common.ScnuNotice
import cn.edu.sicnu.scnujw.ui.common.ScnuNoticeTone
import cn.edu.sicnu.scnujw.ui.common.ScnuPage
import cn.edu.sicnu.scnujw.ui.common.scnuTopInset
import cn.edu.sicnu.scnujw.ui.common.ScnuPrimaryButton
import cn.edu.sicnu.scnujw.ui.common.ScnuTextField
import cn.edu.sicnu.scnujw.ui.common.ScnuTopTextAction
import cn.edu.sicnu.scnujw.ui.theme.ScnuGeometry
import cn.edu.sicnu.scnujw.ui.theme.ScnuSpace
import cn.edu.sicnu.scnujw.ui.theme.ScnuType
import kotlinx.coroutines.launch

/**
 * 图书馆座位登录页（libic 独立账号，不是统一身份认证）。
 *
 * 流程：`GET login/publicKey` + `GET captcha` → 展示验证码图片 → `POST login/user`。
 * 成功后 [onLoggedIn] 由调用方切回上一页（座位页 / 首页），登录态写入 [LibicSession]。
 *
 * 验证码是一次性的：每次登录失败旧图即作废，必须重新取一张；点击图片也可以换。
 */
@Composable
fun LibicLoginScreen(
    onBack: () -> Unit,
    onLoggedIn: () -> Unit,
    onCasMfa: (String) -> Unit,
) {
    val vm: LibicLoginViewModel = viewModel()
    LaunchedEffect(Unit) { vm.start() }
    LaunchedEffect(vm.casMfaUrl) {
        vm.casMfaUrl?.let { url ->
            vm.consumeCasMfa()
            onCasMfa(url)
        }
    }
    LaunchedEffect(vm.loggedIn) {
        // 双保险：只有真实登录态存在时才回上一页，避免 ViewModel 复用留下的旧 loggedIn
        if (vm.loggedIn && LibicSession.isLoggedIn) onLoggedIn()
    }

    ScnuPage(
        title = "图书馆登录",
        wideMaxWidth = 480.dp,
        onBack = onBack,
        largeTitle = false,
        actions = {
            ScnuTopTextAction(
                text = "换一张",
                onClick = { vm.refreshChallenge() },
                enabled = !vm.loadingCaptcha && !vm.loggingIn,
            )
        },
        bottomAction = {
            // 主按钮固定在底部安全区上方，键盘弹出时随 imePadding 上移（§5.5）
            Box(Modifier.imePadding()) {
                ScnuPrimaryButton(
                    text = if (vm.loggingIn) "登录中…" else "登录",
                    onClick = { vm.login() },
                    modifier = Modifier.fillMaxWidth(),
                    enabled = !vm.loggingIn && !vm.loadingCaptcha && vm.challenge != null,
                )
            }
        },
    ) { padding ->
        Column(
            Modifier
                .fillMaxSize()
                .padding(padding)
                .couiVerticalScroll(rememberScrollState())
                .padding(horizontal = ScnuGeometry.PageMargin)
                // 底部留出固定主按钮的高度，最后一个字段不被盖住
                .padding(bottom = 88.dp),
        ) {
            Spacer(Modifier.height(scnuTopInset() + ScnuSpace.xs))
            ScnuGroup(title = "图书馆账号") {
                Column(Modifier.padding(ScnuGeometry.CardInset)) {
                    Text(
                        "默认密码为$LIBIC_DEFAULT_PWD",
                        style = ScnuType.Description,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                    Spacer(Modifier.height(ScnuSpace.s))
                    ScnuTextField(
                        value = vm.loginName,
                        onValueChange = { vm.loginName = it.trim().take(32) },
                        label = "学号",
                        modifier = Modifier.fillMaxWidth(),
                        enabled = !vm.loggingIn,
                    )
                    Spacer(Modifier.height(ScnuSpace.s))
                    ScnuTextField(
                        value = vm.password,
                        onValueChange = { vm.password = it },
                        label = "密码",
                        modifier = Modifier.fillMaxWidth(),
                        enabled = !vm.loggingIn,
                        visualTransformation = PasswordVisualTransformation(),
                        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Password),
                    )
                    Spacer(Modifier.height(ScnuSpace.s))
                    Row(verticalAlignment = Alignment.Bottom) {
                        ScnuTextField(
                            value = vm.captchaText,
                            onValueChange = { text ->
                                vm.captchaText = text.filter { it.isLetterOrDigit() }.take(4)
                            },
                            label = "验证码",
                            modifier = Modifier.weight(1f),
                            enabled = !vm.loggingIn,
                        )
                        Spacer(Modifier.width(ScnuSpace.s))
                        CaptchaImage(
                            bitmap = vm.captchaImage,
                            loading = vm.loadingCaptcha,
                            enabled = !vm.loggingIn,
                            onClick = { vm.refreshChallenge() },
                        )
                    }
                    if (!vm.error.isNullOrBlank()) {
                        Spacer(Modifier.height(ScnuSpace.s))
                        ScnuNotice(text = vm.error, tone = ScnuNoticeTone.Error)
                    }
                }
            }

            Spacer(Modifier.height(ScnuSpace.l))
            ScnuPrimaryButton(
                text = if (vm.casBusy) "统一认证中…" else "统一身份认证登录",
                onClick = { vm.casLogin() },
                modifier = Modifier.fillMaxWidth(),
                enabled = !vm.loggingIn && !vm.casBusy,
                variant = ScnuButtonVariant.Secondary,
            )
            Spacer(Modifier.height(ScnuSpace.xs))
            Text(
                "自动登录，首次可能需要验证。",
                style = ScnuType.Description,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            Spacer(Modifier.height(ScnuSpace.l))
            Text(
                "看不清？点图片换一张。",
                style = ScnuType.Description,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
    }
}

/** 验证码图片：点击换一张；加载失败时显示「重试」。 */
@Composable
private fun CaptchaImage(
    bitmap: Bitmap?,
    loading: Boolean,
    enabled: Boolean,
    onClick: () -> Unit,
) {
    val cs = MaterialTheme.colorScheme
    Box(
        Modifier
            .size(width = 104.dp, height = 38.dp)
            .clip(ScnuGeometry.FieldShape)
            .background(cs.surfaceVariant)
            .clickable(role = Role.Button, enabled = enabled && !loading, onClick = onClick),
        contentAlignment = Alignment.Center,
    ) {
        when {
            loading -> CircularProgressIndicator(Modifier.size(16.dp), strokeWidth = 2.dp)
            bitmap != null -> Image(
                bitmap = bitmap.asImageBitmap(),
                contentDescription = "图形验证码，点击换一张",
                contentScale = ContentScale.Fit,
            )
            else -> Text(
                "重试",
                style = ScnuType.Description,
                color = cs.onSurfaceVariant,
            )
        }
    }
}

class LibicLoginViewModel : ViewModel() {
    var loginName by mutableStateOf("")
    var password by mutableStateOf("")
    var captchaText by mutableStateOf("")

    var challenge by mutableStateOf<LibicLoginChallenge?>(null)
        private set
    var captchaImage by mutableStateOf<Bitmap?>(null)
        private set
    var loadingCaptcha by mutableStateOf(false)
        private set
    var loggingIn by mutableStateOf(false)
        private set
    var loggedIn by mutableStateOf(false)
        private set
    var error by mutableStateOf<String?>(null)
        private set

    /** 统一认证要求多因子时的跳转地址；消费后置空。 */
    var casMfaUrl by mutableStateOf<String?>(null)
        private set
    var casBusy by mutableStateOf(false)
        private set

    private var started = false

    /**
     * 统一身份认证登录：App 已有 CAS 会话时静默换票；服务端要求 MFA 时把地址抛给 UI。
     */
    fun casLogin() {
        if (casBusy) return
        casBusy = true
        error = null
        viewModelScope.launch {
            when (val result = LibicClient.casLogin()) {
                is cn.edu.sicnu.scnujw.core.wsl.libic.CasLoginResult.LoggedIn -> loggedIn = true
                is cn.edu.sicnu.scnujw.core.wsl.libic.CasLoginResult.NeedMfa -> casMfaUrl = result.url
                is cn.edu.sicnu.scnujw.core.wsl.libic.CasLoginResult.Failed ->
                    error = "统一认证登录失败：${result.message}"
            }
            casBusy = false
        }
    }

    fun consumeCasMfa() {
        casMfaUrl = null
    }

    /**
     * 每次进入登录页都调用：已有登录态直接回上一页；否则确保有一张可用的验证码。
     *
     * ViewModel 挂在路由上会跨「退出登录 → 再登录」复用，所以这里每次都把 [loggedIn]
     * 重新按 [LibicSession] 判断，不能沿用上一次登录成功留下的 true。
     */
    fun start() {
        if (LibicSession.isLoggedIn) {
            loggedIn = true
            return
        }
        loggedIn = false
        if (!started) {
            started = true
            refreshChallenge()
        } else if (challenge == null && !loadingCaptcha) {
            refreshChallenge()
        }
    }

    fun refreshChallenge(clearError: Boolean = true) {
        if (loadingCaptcha) return
        loadingCaptcha = true
        if (clearError) error = null
        viewModelScope.launch {
            runCatching { LibicClient.loginChallenge() }
                .onSuccess {
                    challenge = it
                    captchaImage = decodeJpeg(it.captchaJpeg)
                    captchaText = ""
                    if (captchaImage == null) error = "验证码图片解析失败，点击验证码重试。"
                }
                .onFailure {
                    challenge = null
                    captchaImage = null
                    error = libicErrorText(it)
                }
            loadingCaptcha = false
        }
    }

    fun login() {
        if (loggingIn) return
        val name = loginName.trim()
        val code = captchaText.trim()
        when {
            name.isBlank() -> {
                error = "请输入学号"
                return
            }
            password.isEmpty() -> {
                error = "请输入密码（默认$LIBIC_DEFAULT_PWD）"
                return
            }
            code.isBlank() -> {
                error = "请输入验证码"
                return
            }
            challenge == null -> {
                error = "验证码还没有加载出来，点验证码图片重试。"
                return
            }
        }
        loggingIn = true
        error = null
        viewModelScope.launch {
            runCatching { LibicClient.login(name, password, code, challenge) }
                .onSuccess {
                    password = ""
                    captchaText = ""
                    captchaImage = null
                    challenge = null
                    loggedIn = true
                }
                .onFailure {
                    error = libicErrorText(it)
                    // 验证码一次性：失败后旧图已作废，必须换一张（不覆盖上面的错误文案）
                    refreshChallenge(clearError = false)
                }
            loggingIn = false
        }
    }

    private fun decodeJpeg(bytes: ByteArray): Bitmap? =
        runCatching { BitmapFactory.decodeByteArray(bytes, 0, bytes.size) }.getOrNull()
}
