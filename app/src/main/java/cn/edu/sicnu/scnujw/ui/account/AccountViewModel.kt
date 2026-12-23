package cn.edu.sicnu.scnujw.ui.account

import kotlinx.coroutines.withContext
import kotlinx.coroutines.Dispatchers
import android.app.Application
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import cn.edu.sicnu.scnujw.core.cloud.CloudClient
import cn.edu.sicnu.scnujw.core.cloud.CloudEndpoint
import cn.edu.sicnu.scnujw.core.cloud.CloudException
import cn.edu.sicnu.scnujw.core.cloud.CloudSession
import cn.edu.sicnu.scnujw.core.cloud.CloudSessionStore
import cn.edu.sicnu.scnujw.core.cloud.CloudRecords
import cn.edu.sicnu.scnujw.core.cloud.CloudUser
import cn.edu.sicnu.scnujw.core.cloud.FirstSyncPolicy
import cn.edu.sicnu.scnujw.core.cloud.SyncState
import kotlinx.coroutines.launch

/**
 * Dreamcamellia 账号页的状态机（2.2.13，route `account`）。
 *
 * ## 与 `CloudViewModel` 的分工
 *
 * 2.2.11 把「登录」和「同步」做在同一个页面（`cloud`）里，因为那时账号只有一个用途。
 * 2.2.13 起账号要承担三件事（身份、官方 AI 的准入、多设备同步），
 * 所以拆开：
 *
 *  - **`account`（这里）**：我是谁。登录 / 注册 / 找回密码 / 邮箱验证 / 关联教务。
 *  - **`cloud`**：把数据同步出去。只在已登录时才有意义。
 *
 * 登录成功后两者共用同一个 [CloudSessionStore]，所以在这里登完，同步页直接就是已连接态。
 *
 * ## 三种形态共用一个 ViewModel
 *
 * [Mode] 由界面上的分段控件切换。不拆三个 ViewModel 是因为它们共享同一批输入
 * （服务器地址、邮箱），拆开就要在页面之间搬状态，反而更容易出错。
 */
class AccountViewModel(app: Application) : AndroidViewModel(app) {

    enum class Mode { LOGIN, REGISTER, RECOVER }

    private val client = CloudClient()

    var mode by mutableStateOf(Mode.LOGIN)
        private set

    // ── 共享输入 ─────────────────────────────────────────
    var baseUrl by mutableStateOf("")
        private set
    var username by mutableStateOf("")
        private set
    var password by mutableStateOf("")
        private set
    var password2 by mutableStateOf("")
        private set

    // ── 注册 ────────────────────────────────────────────
    var registerEmail by mutableStateOf("")
        private set

    // ── 邮箱验证（已登录时给当前账号绑邮箱）─────────────────
    var emailCode by mutableStateOf("")
        private set
    /** 验证码已发出的那个邮箱；空表示还没发 */
    var codeSentTo by mutableStateOf("")
        private set

    // ── 邮箱编辑（2.2.13）────────────────────────────────
    /** 编辑弹层是否打开 */
    var editingEmail by mutableStateOf(false)
        private set
    /** 编辑弹层里的输入值 */
    var emailDraft by mutableStateOf("")
        private set

    /** 注册成功后是否提示过「补个邮箱」 */
    var suggestEmail by mutableStateOf(false)
        private set

    // ── 状态 ────────────────────────────────────────────
    var busy by mutableStateOf(false)
        private set
    var error by mutableStateOf<String?>(null)
        private set
    var notice by mutableStateOf<String?>(null)
        private set

    var session by mutableStateOf<CloudSession?>(null)
        private set

    val loggedIn: Boolean get() = session != null
    val user: CloudUser? get() = session?.user

    /** 登录成功后要做一次「首次同步选择」，界面读取这个标记弹一次窗。 */
    var askFirstSync by mutableStateOf(false)
        private set

    fun load() {
        val snap = CloudSessionStore.load(getApplication())
        session = snap.session
        if (baseUrl.isBlank()) baseUrl = snap.baseUrl
    }

    /**
     * 切换形态。
     *
     * 名字不叫 `setMode` —— 那会与 `var mode` 的私有 setter 生成同一个 JVM 签名
     * （`setMode(L...Mode;)V`），Kotlin 会直接报平台声明冲突。
     */
    fun switchTo(next: Mode) {
        mode = next
        error = null
        notice = null
    }

    fun onBaseUrlChange(v: String) {
        baseUrl = v
        error = null
    }

    fun onUsernameChange(v: String) {
        username = v
        error = null
    }

    fun onPasswordChange(v: String) {
        password = v
        error = null
    }

    fun onPassword2Change(v: String) {
        password2 = v
        error = null
    }

    fun onRegisterEmailChange(v: String) {
        registerEmail = v
        error = null
    }

    fun onEmailCodeChange(v: String) {
        emailCode = v
        error = null
    }

    fun clearFirstSyncPrompt() {
        askFirstSync = false
    }

    /** 打开「改邮箱」弹层，预填当前值。 */
    fun openEmailEditor() {
        emailDraft = session?.user?.email.orEmpty()
        editingEmail = true
        error = null
        notice = null
    }

    fun closeEmailEditor() {
        editingEmail = false
        emailDraft = ""
        error = null
    }

    fun onEmailDraftChange(v: String) {
        emailDraft = v
        error = null
    }

    fun dismissEmailSuggestion() {
        suggestEmail = false
        getApplication<Application>()
            .getSharedPreferences(PREFS, android.content.Context.MODE_PRIVATE)
            .edit().putBoolean(KEY_EMAIL_SUGGESTED, true).apply()
    }

    /**
     * 保存邮箱（2.2.13）。
     *
     * 空字符串 = 清掉邮箱（用户不想留联系方式）。清掉之后就不能用邮箱找回密码了，
     * 界面上要如实说明。
     *
     * 改邮箱后服务端会把 `email_verified` 重置为 0 —— 这是对的：不重置的话，
     * 任何人改完邮箱都自带「已验证」身份。返回的 user 里就能看到这个变化。
     */
    fun saveEmail() {
        val s = session ?: return
        val next = emailDraft.trim()
        if (next.isNotEmpty() && !next.contains('@')) {
            error = "邮箱格式不正确"
            return
        }
        coroutine {
            val fresh = client.updateProfile(s.baseUrl, s.token, email = next)
            persist(s.copy(user = fresh))
            editingEmail = false
            emailDraft = ""
            notice = if (next.isEmpty()) {
                "已清除邮箱。之后不能用邮箱找回密码。"
            } else if (!fresh.emailVerified) {
                "邮箱已保存，还需要验证一次才能用于找回密码。"
            } else {
                "邮箱已保存"
            }
        }
    }

    /**
     * 记住用户在「首次同步怎么合并」里选了什么，供云同步页读取一次。
     *
     * 只存一个待处理的选择，**不直接驱动同步** —— 真正的合并由 `CloudViewModel`
     * 在发起同步时读走并清掉。这样「问」和「执行」不在同一个地方，
     * 用户中途退出去也不会留下一个做了一半的状态。
     */
    fun rememberSyncChoice(key: String) {
        // 用短键映射，不要 `valueOf(key.uppercase())` —— 枚举名是 REMOTE_ONLY /
        // LOCAL_ONLY，而界面传的是 remote / local，那样后两个选项会静默失效。
        val choice = FirstSyncPolicy.fromKey(key) ?: return
        getApplication<Application>()
            .getSharedPreferences(PREFS, android.content.Context.MODE_PRIVATE)
            .edit().putString(KEY_PENDING_CHOICE, choice.name).apply()
    }

    companion object {
        private const val PREFS = "scnu_cloud"
        private const val KEY_PENDING_CHOICE = "pending_first_sync_choice"
        private const val KEY_EMAIL_SUGGESTED = "email_suggestion_shown"

        /**
         * 用户名规则，与服务端 `routes/account.ts` 的 `USERNAME_RE` 同一口径。
         * 本地先拦一次，是为了让错误落在输入框下面而不是页面顶部。
         */
        private val USERNAME_RE = Regex("^[a-zA-Z0-9_.-]{3,32}$")

        /** 供界面做字段级提示用；与服务端同一口径。 */
        fun isValidUsername(raw: String): Boolean = USERNAME_RE.matches(raw)
    }

    // ── 动作 ────────────────────────────────────────────

    fun login(onDone: (CloudSession) -> Unit = {}) {
        // 2.2.15：双击守卫。以前只靠 `enabled = !busy`，而 busy 要等下一次重组
        // 才生效 —— 两次快速点击会发两个请求，第二个必然 409，用户看到的却像是
        // 「第一次失败了」。
        if (busy) return
        val url = checkedBaseUrl() ?: return
        if (username.isBlank()) {
            error = "请填写用户名"
            return
        }
        if (password.isEmpty()) {
            error = "请填写密码"
            return
        }
        coroutine {
            val s = client.login(url, username.trim(), password)
            persist(s)
            password = ""
            notice = "已登录 ${s.user.label}"
            // 从未同步过、且本地已有数据时，先问用户怎么合并 —— 直接按「云端优先」
            // 跑一轮会把 Guest 期间攒的东西覆盖掉。
            askFirstSync = lookLikeFirstSync(url)
            // 2.2.13：登录后联服务器检查一次版本。这才是「登录我们账号后自动检测」的
            // 字面实现 —— 之前只有教务登录落地时会补查（AuthWebViewScreen），
            // 而那个是教务登录，和 Dreamcamellia 账号无关。
            runCatching {
                cn.edu.sicnu.scnujw.ui.update.UpdateCenter.checkNow(getApplication())
            }
            onDone(s)
        }
    }

    fun register(onDone: (CloudSession) -> Unit = {}) {
        if (busy) return
        val url = checkedBaseUrl() ?: return
        if (username.isBlank()) {
            error = "请填写用户名"
            return
        }
        if (username.length < 3) {
            error = "用户名至少 3 位"
            return
        }
        if (!isValidUsername(username)) {
            error = "用户名只能用字母、数字、下划线、点和短横线"
            return
        }
        if (password.length < 6) {
            error = "密码至少 6 位"
            return
        }
        if (password != password2) {
            error = "两次输入的密码不一致"
            return
        }
        coroutine {
            val s = client.register(url, username.trim(), password, registerEmail.takeIf { it.isNotBlank() })
            persist(s)
            password = ""
            password2 = ""
            notice = "账号已创建，已登录 ${s.user.label}"
            if (registerEmail.isNotBlank()) {
                notice = "账号已创建。邮箱需要验证后才能用于找回密码。"
            }
            askFirstSync = lookLikeFirstSync(url)
            // 注册时没填邮箱 → 提示一次「补个邮箱」（用户确认可跳过）。
            // 只提示一次：写过 prefs 之后不再打扰，但「当前账号」里随时能补。
            if (registerEmail.isBlank() && !emailSuggestionShown()) {
                suggestEmail = true
            }
            onDone(s)
        }
    }

    private fun emailSuggestionShown(): Boolean = getApplication<Application>()
        .getSharedPreferences(PREFS, android.content.Context.MODE_PRIVATE)
        .getBoolean(KEY_EMAIL_SUGGESTED, false)

    fun forgotPassword() {
        val url = checkedBaseUrl() ?: return
        val email = registerEmail.trim()
        if (email.isBlank()) {
            error = "请填写注册时用的邮箱"
            return
        }
        coroutine {
            val message = client.forgotPassword(url, email)
            codeSentTo = email
            notice = message
        }
    }

    fun resetPassword(onDone: (CloudSession) -> Unit = {}) {
        val url = checkedBaseUrl() ?: return
        val email = codeSentTo.ifBlank { registerEmail.trim() }
        if (email.isBlank()) {
            error = "请填写邮箱"
            return
        }
        if (emailCode.isBlank()) {
            error = "请填写验证码"
            return
        }
        if (password.length < 6) {
            error = "新密码至少 6 位"
            return
        }
        if (password != password2) {
            error = "两次输入的密码不一致"
            return
        }
        coroutine {
            val s = client.resetPassword(url, email, emailCode, password)
            persist(s)
            password = ""
            password2 = ""
            emailCode = ""
            notice = "密码已重置，已登录 ${s.user.label}"
            switchTo(Mode.LOGIN)
            askFirstSync = lookLikeFirstSync(url)
            onDone(s)
        }
    }

    /** 给当前账号绑邮箱：先发码。 */
    fun sendEmailCode() {
        val s = session ?: return
        val email = registerEmail.trim()
        if (email.isBlank()) {
            error = "请填写邮箱"
            return
        }
        coroutine {
            val message = client.sendEmailCode(s.baseUrl, s.token, email)
            codeSentTo = email
            notice = message
        }
    }

    /** 用验证码把邮箱标记为已验证。 */
    fun verifyEmail() {
        val s = session ?: return
        val email = codeSentTo.ifBlank { registerEmail.trim() }
        if (email.isBlank() || emailCode.isBlank()) {
            error = "请填写邮箱与验证码"
            return
        }
        coroutine {
            val fresh = client.verifyEmail(s.baseUrl, s.token, email, emailCode)
            val next = s.copy(user = fresh)
            persist(next)
            emailCode = ""
            notice = "邮箱已验证，现在可以用它找回密码了"
        }
    }

    fun logout() {
        val s = session
        viewModelScope.launch {
            // 服务端登出失败不该挡住本机清态
            runCatching { s?.let { client.logout(it.baseUrl, it.token) } }
            CloudSessionStore.clear(getApplication(), keepBaseUrl = true)
            session = null
            password = ""
            notice = "已退出登录"
        }
    }

    // ── 内部 ────────────────────────────────────────────

    /**
     * 执行一次会打网络的账号动作。
     *
     * 统一在这里收起 `busy` / `error` / `notice` 三个状态，避免每个动作各写一遍
     * try/catch —— 之前少写一个就会让按钮永远卡在「请稍候」。
     * [block] 抛出的异常按 [CloudException] 的分类翻成人话。
     */
    private fun coroutine(block: suspend () -> Unit) {
        busy = true
        error = null
        notice = null
        viewModelScope.launch {
            try {
                block()
            } catch (e: Exception) {
                error = messageOf(e)
            } finally {
                busy = false
            }
        }
    }

    private fun messageOf(e: Exception): String = when (e) {
        is CloudException.Input -> e.message ?: "请检查输入"
        is CloudException.Unauthorized -> e.message ?: "登录状态已失效，请重新登录"
        is CloudException.Offline -> e.message ?: "连不上服务器，检查网络后重试"
        is CloudException.Server -> e.message ?: "服务器返回 HTTP ${e.code}"
        is CloudException.Format -> e.message ?: "服务器返回的数据看不懂"
        else -> e.message ?: e.javaClass.simpleName
    }

    /**
     * 取服务器地址。
     *
     * 2.2.15：不再拿 `CloudEndpoint.problem()` 拦用户。2.2.13 起界面上**没有**
     * 服务器地址输入框了（地址是编译期常量，见 `CloudSessionStore` 类注释），
     * 所以「请填写服务器地址」是一句用户无法执行的提示 —— 他找不到那个框。
     *
     * 地址为空只可能是构建配置的问题（`cloudBaseUrl` 被置空、或 `local.properties`
     * 写错）。这种情况给一句能让人去重装的话，而不是留在原地反复拦截。
     */
    private fun checkedBaseUrl(): String? {
        val raw = baseUrl.ifBlank {
            runCatching { CloudSessionStore.load(getApplication()).baseUrl }.getOrDefault("")
        }.trim()
        if (raw.isEmpty()) {
            error = "这个安装包没有配置服务器地址，请用官方安装包重装。"
            return null
        }
        val problem = CloudEndpoint.problem(raw)
        if (problem != null) {
            error = problem
            return null
        }
        return CloudEndpoint.normalize(raw)
    }

    /**
     * 这次登录要不要弹「首次同步怎么合并」。
     *
     * 判定逻辑在 [FirstSyncPolicy]（纯函数，有单测）。这里只负责取两个输入：
     * 该地址下有没有同步基线、本机有多少条待推的记录。
     *
     * 基线按服务器地址分开存，所以必须按目标地址去查 —— 换服务器的基线是另一份。
     */
    private suspend fun lookLikeFirstSync(url: String): Boolean {
        val app = getApplication<Application>()
        val hasBaseline = SyncState.load(app, url) != SyncState.EMPTY
        // export 会读课表、待办、培养计划三份 Store 并逐条序列化 —— 是实打实的磁盘 IO，
        // 不能在主线程上做。登录完成本来就在协程里，这里显式切到 IO。
        val localCount = withContext(Dispatchers.IO) {
            runCatching {
                CloudRecords.export(app, ownerOf(), java.time.Instant.now().toString()).size
            }.getOrDefault(0)
        }
        return FirstSyncPolicy.shouldAsk(hasBaseline, localCount)
    }

    /** 同步数据归属键：有学号用学号，没有用 `local`，与 [CloudViewModel] 同一口径。 */
    private fun ownerOf(): String? =
        cn.edu.sicnu.scnujw.core.jw.ScoreCache.profileCode(getApplication())

    private fun persist(s: CloudSession) {
        CloudSessionStore.save(getApplication(), s)
        CloudSessionStore.saveBaseUrl(getApplication(), s.baseUrl)
        session = s
        baseUrl = s.baseUrl
    }
}
