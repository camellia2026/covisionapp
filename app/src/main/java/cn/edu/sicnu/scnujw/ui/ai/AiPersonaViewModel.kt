package cn.edu.sicnu.scnujw.ui.ai

import android.app.Application
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import cn.edu.sicnu.scnujw.core.ai.AiOwner
import cn.edu.sicnu.scnujw.core.ai.PersonaStore
import cn.edu.sicnu.scnujw.core.ai.Personality
import cn.edu.sicnu.scnujw.core.cloud.CloudClient
import cn.edu.sicnu.scnujw.core.cloud.CloudSessionStore
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/** 选择页上的一行。 */
data class PersonaOption(
    val id: String,
    val name: String,
    val englishName: String,
    val tagline: String,
)

/**
 * 「人设」页（2.2.14）。
 *
 * ## 本版只对管理员可见
 *
 * 界面入口在「AI 服务 → 维护 → 人设」由 [cn.edu.sicnu.scnujw.core.cloud.CloudSessionStore.isAdmin]
 * 把关。**接口本身对所有登录用户开放** —— 换自己的人设不是越权操作，
 * 只是这一版不把入口给普通人。以后放开只改客户端，不用重新部署。
 *
 * ## 切换只影响新会话
 *
 * 已开展的会话在首次发送时就把 personaId 钉住了。这一点必须**明确告诉用户**：
 * 他点完「山茶」，回到刚才那个对话发现助手还是小梦的语气，没有一句解释
 * 会让他以为功能坏了。
 */
class AiPersonaViewModel(app: Application) : AndroidViewModel(app) {

    private val ctx = app.applicationContext

    var options by mutableStateOf<List<PersonaOption>>(emptyList())
        private set

    /** 当前生效的人设（服务端的 `preferred ?? assigned`）。 */
    var current by mutableStateOf<Personality?>(null)
        private set

    /** 后台分配的那个 —— 用来标「默认分配给你的是 X」。 */
    var assignedId by mutableStateOf("")
        private set

    var loading by mutableStateOf(false)
        private set
    var error by mutableStateOf<String?>(null)
        private set
    var notice by mutableStateOf<String?>(null)
        private set

    private val owner: String get() = AiOwner.of(ctx)

    fun load() {
        val session = runCatching { CloudSessionStore.load(ctx).session }.getOrNull()
        current = PersonaStore.load(ctx, owner)
        if (session == null) {
            error = "先登录 Dreamcamellia 账号才能更换人设。"
            return
        }
        loading = true
        viewModelScope.launch {
            try {
                val (list, me) = withContext(Dispatchers.IO) {
                    val client = CloudClient()
                    val root = client.personas(session.baseUrl, session.token)
                    val arr = root.optJSONArray("personas")
                    val parsed = (0 until (arr?.length() ?: 0)).mapNotNull { i ->
                        val o = arr?.optJSONObject(i) ?: return@mapNotNull null
                        val id = o.optString("id").takeIf { it.isNotBlank() } ?: return@mapNotNull null
                        PersonaOption(
                            id = id,
                            name = o.optString("name"),
                            englishName = o.optString("englishName"),
                            tagline = o.optString("tagline"),
                        )
                    }
                    val mine = client.persona(session.baseUrl, session.token)
                    parsed to mine
                }
                options = list
                assignedId = me.optString("assignedId")
                val persona = Personality(
                    id = me.optString("id"),
                    name = me.optString("name"),
                    englishName = me.optString("englishName"),
                    brief = me.optString("brief"),
                ).takeIf { it.id.isNotBlank() && it.name.isNotBlank() }
                if (persona != null) {
                    current = persona
                    withContext(Dispatchers.IO) { PersonaStore.save(ctx, owner, persona) }
                }
                error = null
            } catch (e: Exception) {
                error = e.message ?: "拿不到人设列表"
            } finally {
                loading = false
            }
        }
    }

    /**
     * 选一个人设。[id] 为 null 表示恢复成后台分配的那个。
     *
     * 成功后给一句 [notice]，说清「只对新对话生效」。
     */
    fun select(id: String?) {
        val session = runCatching { CloudSessionStore.load(ctx).session }.getOrNull()
        if (session == null) {
            error = "先登录 Dreamcamellia 账号才能更换人设。"
            return
        }
        viewModelScope.launch {
            try {
                val root = withContext(Dispatchers.IO) {
                    CloudClient().setPersona(session.baseUrl, session.token, id)
                }
                val persona = Personality(
                    id = root.optString("id"),
                    name = root.optString("name"),
                    englishName = root.optString("englishName"),
                    brief = root.optString("brief"),
                )
                if (persona.id.isBlank()) {
                    error = "服务器返回的人设不完整"
                    return@launch
                }
                current = persona
                withContext(Dispatchers.IO) { PersonaStore.save(ctx, owner, persona) }
                error = null
                notice = "已切换。新开的对话会用「${persona.name}」，正在进行的对话保持原来的性格。"
            } catch (e: Exception) {
                error = e.message ?: "切换失败"
            }
        }
    }

    fun clearNotice() {
        notice = null
    }
}
