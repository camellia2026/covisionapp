package cn.edu.sicnu.scnujw.ui.ai

import android.content.Context
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import cn.edu.sicnu.scnujw.core.ai.AiBaseUrl
import cn.edu.sicnu.scnujw.core.ai.AiClient
import cn.edu.sicnu.scnujw.core.ai.AiConfig
import cn.edu.sicnu.scnujw.core.ai.AiConfigStore
import cn.edu.sicnu.scnujw.core.ai.AiModelCache
import cn.edu.sicnu.scnujw.core.ai.AiProviders
import cn.edu.sicnu.scnujw.core.ai.ModelsResult
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.util.UUID

/**
 * AI 配置页状态（route `ai_config`）。
 *
 * 一页两态：列表 → 编辑。编辑中的对象就是内存里的 [draft]，
 * 保存时把 Key 单独写进 SecureStore、其余字段写 prefs（见 [AiConfigStore]）。
 */
class AiConfigViewModel : ViewModel() {

    var configs by mutableStateOf<List<AiConfig>>(emptyList())
        private set
    var activeId by mutableStateOf<String?>(null)
        private set

    /** 非空 = 正在编辑这一份；null = 在列表页。 */
    var draft by mutableStateOf<AiConfig?>(null)
        private set

    /** 编辑中的 Key 明文（不落盘，保存时才加密写）。 */
    var draftKey by mutableStateOf("")

    /** 是否正在改已有配置（决定标题与按钮文案）。 */
    var editingExisting by mutableStateOf(false)
        private set

    /** 当前配置可选的模型（预设 + 缓存 + 拉取结果）。 */
    var models by mutableStateOf<List<String>>(emptyList())
        private set

    /** 模型列表的来源，界面上要如实写明（预置 / 缓存 / 实时）。 */
    var modelSource by mutableStateOf(ModelSource.PRESET)
        private set

    var fetchingModels by mutableStateOf(false)
        private set
    var modelsError by mutableStateOf<String?>(null)
        private set

    enum class ModelSource(val label: String) {
        PRESET("供应商预置"),
        CACHE("本地缓存"),
        NETWORK("刚刚拉取"),
    }

    var testing by mutableStateOf(false)
        private set
    var testResult by mutableStateOf<String?>(null)
        private set
    var testOk by mutableStateOf(false)
        private set

    private var appContext: Context? = null
    private var testJob: Job? = null
    private var fetchJob: Job? = null

    fun load(ctx: Context) {
        if (appContext == null) appContext = ctx.applicationContext
        val snapshot = AiConfigStore.load(ctx)
        configs = snapshot.configs
        activeId = snapshot.activeId ?: snapshot.configs.firstOrNull()?.id
    }

    fun newDraft() {
        draft = AiConfig(
            id = UUID.randomUUID().toString(),
            name = "新配置",
            baseUrl = "",
            model = "",
        )
        draftKey = ""
        editingExisting = false
        testResult = null
        testOk = false
        refreshModelOptions(draft)
    }

    /** 从预设起一份草稿：地址与名称一次填好，用户只需要贴 Key。 */
    fun newDraftFrom(providerId: String) {
        newDraft()
        applyProvider(providerId)
    }

    fun edit(config: AiConfig) {
        draft = config
        draftKey = config.apiKey
        editingExisting = true
        testResult = null
        testOk = false
        refreshModelOptions(config)
    }

    /**
     * 切换供应商：**只在用户没自己改过的地方**覆盖。
     *
     * 这一条是刻意的：很多人会选「自定义」再手填地址，之后再想换个候选模型，
     * 如果切供应商就把地址重写成预设值，等于把用户填的东西弄丢了。
     * 判断标准是「当前值等于旧供应商的值 / 为空 / 还是新建时的默认名」。
     */
    fun applyProvider(providerId: String) {
        val current = draft ?: return
        val prev = AiProviders.byId(current.providerId)
        val next = AiProviders.byId(providerId)
        val baseUntouched = current.baseUrl.isBlank() || current.baseUrl == prev.baseUrl
        val nameUntouched = current.name.isBlank() ||
            current.name == "新配置" ||
            current.name == prev.label
        draft = current.copy(
            providerId = next.id,
            baseUrl = if (baseUntouched) next.baseUrl else current.baseUrl,
            name = if (nameUntouched) next.label else current.name,
        )
        // 换供应商时把「这个模型是谁给的」重新算一遍，但不动用户已经填的模型名
        refreshModelOptions(draft)
    }

    /** 模型候选：缓存优先（24h 内），否则用供应商预置；都没有就空。 */
    private fun refreshModelOptions(config: AiConfig?) {
        val ctx = appContext ?: return
        if (config == null) {
            models = emptyList()
            return
        }
        val cached = AiModelCache.load(ctx, config.baseUrl)
        if (cached != null && AiModelCache.isFresh(cached)) {
            models = cached.models
            modelSource = ModelSource.CACHE
            return
        }
        val preset = AiProviders.modelsOf(config.providerId)
        models = preset
        modelSource = ModelSource.PRESET
        if (preset.isEmpty() && cached != null) {
            models = cached.models
            modelSource = ModelSource.CACHE
        }
    }

    fun setModel(model: String) {
        draft = draft?.copy(model = model)
    }

    /** 拉取模型列表：拿编辑中的草稿（含未保存的 Key），只在内存里发请求。 */
    fun fetchModels() {
        val base = draft ?: return
        val cfg = base.copy(
            baseUrl = AiBaseUrl.normalize(base.baseUrl),
            apiKey = draftKey.trim(),
        )
        if (cfg.baseUrl.isBlank()) {
            modelsError = "先填 Base URL"
            return
        }
        fetchingModels = true
        modelsError = null
        fetchJob?.cancel()
        fetchJob = viewModelScope.launch {
            when (val r = withContext(Dispatchers.IO) { AiClient.fetchModels(cfg) }) {
                is ModelsResult.Ok -> {
                    models = r.models
                    modelSource = ModelSource.NETWORK
                    appContext?.let { AiModelCache.save(it, cfg.baseUrl, r.models) }
                }
                is ModelsResult.Fail -> modelsError = r.message
            }
            fetchingModels = false
        }
    }

    fun updateDraft(transform: (AiConfig) -> AiConfig) {
        draft = draft?.let(transform)
    }

    fun cancelDraft() {
        draft = null
        draftKey = ""
        testResult = null
        testOk = false
    }

    /** 保存：规范化 Base URL，写配置与 Key；新配置自动设为当前生效。 */
    fun save(onDone: () -> Unit) {
        val ctx = appContext ?: return
        val current = draft ?: return
        val normalized = current.copy(
            name = current.name.trim().ifBlank { "未命名" },
            baseUrl = AiBaseUrl.normalize(current.baseUrl),
            model = current.model.trim(),
            apiKey = draftKey.trim(),
            temperature = current.temperature.coerceIn(0.0, 2.0),
            // 2.2.6：不再有可调上限；这里只把「0 或负数」当作未设置。
            maxTokens = current.maxTokens?.takeIf { it > 0 },
        )
        val next = configs.filterNot { it.id == normalized.id } + normalized
        AiConfigStore.saveKey(ctx, normalized.id, normalized.apiKey)
        AiConfigStore.save(ctx, next, activeId ?: normalized.id)
        if (activeId == null) activeId = normalized.id
        configs = next
        draft = null
        draftKey = ""
        models = emptyList()
        modelsError = null
        onDone()
    }

    fun delete(config: AiConfig) {
        val ctx = appContext ?: return
        AiConfigStore.deleteKey(ctx, config.id)
        val next = configs.filterNot { it.id == config.id }
        val nextActive = if (activeId == config.id) next.firstOrNull()?.id else activeId
        AiConfigStore.save(ctx, next, nextActive)
        configs = next
        activeId = nextActive
    }

    fun setActive(config: AiConfig) {
        val ctx = appContext ?: return
        activeId = config.id
        AiConfigStore.save(ctx, configs, config.id)
    }

    /** 「测试连接」：用编辑中的草稿（含未保存的 Key），只在内存里发请求。 */
    fun test() {
        val cfg = draft?.copy(apiKey = draftKey.trim()) ?: return
        val normalized = cfg.copy(baseUrl = AiBaseUrl.normalize(cfg.baseUrl))
        testing = true
        testResult = null
        testOk = false
        testJob?.cancel()
        testJob = viewModelScope.launch {
            val r = withContext(Dispatchers.IO) { AiClient.ping(normalized) }
            when (r) {
                is AiClient.Result.Ok -> {
                    testOk = true
                    testResult = "连接成功（${normalized.model}）"
                }
                is AiClient.Result.Fail -> {
                    testOk = false
                    testResult = r.message
                }
            }
            testing = false
        }
    }

    override fun onCleared() {
        fetchJob?.cancel()
        testJob?.cancel()
        super.onCleared()
    }
}
