package cn.edu.sicnu.scnujw.ui.cloud

import cn.edu.sicnu.scnujw.core.cloud.FirstSyncPolicy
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
import cn.edu.sicnu.scnujw.core.cloud.CloudSync
import cn.edu.sicnu.scnujw.core.cloud.CloudUser
import cn.edu.sicnu.scnujw.core.cloud.SyncState
import kotlinx.coroutines.launch
import java.time.LocalDateTime
import java.time.format.DateTimeFormatter

/**
 * 「云同步」页的状态。
 *
 * 与 AI 配置页同一个骨架：列表/表单同页切换、测试连接、保存。
 * 但登录态**不能**取消（AI 配置可以取消草稿），因为它决定的是「有没有连上后端」。
 */
class CloudViewModel(app: Application) : AndroidViewModel(app) {

    private val client = CloudClient()
    private val sync = CloudSync(client)

    // 2.2.13：本页不再有登录表单 —— 登录/注册/找回都在「账号管理」页（route `account`）。
    // 这里只保留「已连接之后怎么同步」所需的状态。

    // ── 状态 ────────────────────────────────────────────────
    var session by mutableStateOf<CloudSession?>(null)
        private set
    /** 已保存但还没登录时的地址回显。 */
    var savedBaseUrl by mutableStateOf("")
        private set

    var busy by mutableStateOf(false)
        private set
    var error by mutableStateOf<String?>(null)
        private set
    var notice by mutableStateOf<String?>(null)
        private set

    var lastSyncText by mutableStateOf("")
        private set
    var syncing by mutableStateOf(false)
        private set

    private var state: SyncState = SyncState.EMPTY

    val loggedIn: Boolean get() = session != null
    val user: CloudUser? get() = session?.user

    fun load() {
        val snap = CloudSessionStore.load(getApplication())
        // `snap.baseUrl` 现在恒为 `BuildConfig.CLOUD_BASE_URL`（地址不再存盘）。
        savedBaseUrl = snap.baseUrl
        session = snap.session
        state = readState(snap.baseUrl)
    }

    /** 校验已保存的 token 还有效；失效就清态要求重新登录。 */
    fun refresh(onExpired: () -> Unit = {}) {
        val s = session ?: return
        busy = true
        viewModelScope.launch {
            try {
                val u = client.me(s.baseUrl, s.token)
                val next = s.copy(user = u)
                session = next
                CloudSessionStore.save(getApplication(), next)
            } catch (e: CloudException.Unauthorized) {
                doLogout(remote = false)
                error = e.message
                onExpired()
            } catch (e: Exception) {
                error = message(e)
            } finally {
                busy = false
            }
        }
    }

    fun logout() {
        val s = session ?: return
        busy = true
        viewModelScope.launch {
            client.logout(s.baseUrl, s.token)
            doLogout(remote = true)
            busy = false
            notice = "已退出登录"
        }
    }

    private fun doLogout(remote: Boolean) {
        val url = session?.baseUrl ?: savedBaseUrl
        CloudSessionStore.clear(getApplication(), keepBaseUrl = true)
        session = null
        savedBaseUrl = url
        writeState(url, SyncState.EMPTY)
        state = SyncState.EMPTY
        lastSyncText = ""
        if (!remote) notice = null
    }

    /** 立刻同步一次。会写本机数据（pull 的合并结果），但不碰学校会话。 */
    fun syncNow(onApplied: () -> Unit = {}) {
        val s = session ?: return
        if (syncing) return
        syncing = true
        error = null
        viewModelScope.launch {
            try {
                val owner = ownerCode()
                // 用户在账号页选的「首次同步怎么合并」只生效一次，读走即清。
                // 没有选择时按 MERGE（正常增量同步）。
                val choice = takePendingChoice()
                val r = sync.run(getApplication(), s, state, owner, choice)
                state = r.state
                writeState(s.baseUrl, r.state)
                lastSyncText = "${stamp()} · ${r.summary}"
                if (r.changedLocal) onApplied()
            } catch (e: CloudException.Unauthorized) {
                doLogout(remote = false)
                error = e.message
            } catch (e: Exception) {
                error = message(e)
            } finally {
                syncing = false
            }
        }
    }

    /**
     * 取走「首次同步怎么合并」的待处理选择（2.2.13）。
     *
     * 一次性的：读完立刻删掉。留着重读会在下次正常同步时又按「只用本地」
     * 把本机数据推一遍 —— 那不是用户的意图。
     */
    private fun takePendingChoice(): FirstSyncPolicy.Choice {
        val prefs = getApplication<Application>()
            .getSharedPreferences("scnu_cloud", android.content.Context.MODE_PRIVATE)
        val raw = prefs.getString("pending_first_sync_choice", null)
        if (raw == null) return FirstSyncPolicy.defaultChoice()
        prefs.edit().remove("pending_first_sync_choice").apply()
        // 存的是枚举名（MERGE / REMOTE_ONLY / LOCAL_ONLY），这里按名反解；
        // 认不出就按 MERGE —— 那是唯一不丢数据的选项。
        return runCatching { FirstSyncPolicy.Choice.valueOf(raw) }
            .getOrDefault(FirstSyncPolicy.defaultChoice())
    }

    /** 本地数据按学号隔离；没有学号就落 `local`，与其它 Store 一致。 */
    private fun ownerCode(): String? =
        cn.edu.sicnu.scnujw.core.jw.ScoreCache.profileCode(getApplication())

    private fun stamp(): String =
        LocalDateTime.now().format(DateTimeFormatter.ofPattern("HH:mm"))

    private fun message(e: Exception): String = when (e) {
        is CloudException -> e.message ?: "请求失败"
        else -> e.message ?: "请求失败"
    }

    // ── 同步状态：按服务器分开存 ────────────────────────────
    //
    // 换服务器后不能沿用旧状态 —— 那是另一份数据集的版本号与内容快照，
    // 拿它去算差分会把全部本机数据当成「新数据」推上去。

    private fun readState(baseUrl: String): SyncState =
        SyncState.load(getApplication(), baseUrl)

    private fun writeState(baseUrl: String, s: SyncState) =
        SyncState.save(getApplication(), baseUrl, s)
}
