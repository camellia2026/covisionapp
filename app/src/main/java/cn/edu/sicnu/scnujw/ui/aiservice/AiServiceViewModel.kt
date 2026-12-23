package cn.edu.sicnu.scnujw.ui.aiservice

import android.app.Application
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import cn.edu.sicnu.scnujw.core.ai.AiBaseUrl
import cn.edu.sicnu.scnujw.core.ai.AiClient
import cn.edu.sicnu.scnujw.core.ai.AiConfig
import cn.edu.sicnu.scnujw.core.ai.AiConfigStore
import cn.edu.sicnu.scnujw.core.ai.AiMemoryStore
import cn.edu.sicnu.scnujw.core.ai.AiModelCache
import cn.edu.sicnu.scnujw.core.ai.AiProviders
import cn.edu.sicnu.scnujw.core.ai.AiUsageStore
import cn.edu.sicnu.scnujw.core.cloud.CloudEndpoint
import cn.edu.sicnu.scnujw.core.cloud.CloudSession
import cn.edu.sicnu.scnujw.core.cloud.CloudSessionStore
import cn.edu.sicnu.scnujw.core.pickup.PickupNotifySettings
import cn.edu.sicnu.scnujw.ui.ai.AiAvatarPrefs
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import okhttp3.OkHttpClient
import okhttp3.Request
import org.json.JSONObject
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.util.concurrent.TimeUnit

/**
 * 「AI 服务」页的状态（2.2.12）。
 *
 * 这一页把散在四处的 AI 设置收在一起：
 *  - 用哪个服务（官方 / 自己配置）；
 *  - 自己配置的那几份（真正编辑仍在 `AiConfigScreen`）；
 *  - 通知解析取件码、助手头像两个开关；
 *  - 用量统计（本机账本 + 官方服务的服务端额度）。
 *
 * 状态用 `mutableStateOf` + `private set`，与 `CloudViewModel` 同一骨架。
 */
class AiServiceViewModel(app: Application) : AndroidViewModel(app) {

    private val ctx = app.applicationContext

    private val http by lazy {
        OkHttpClient.Builder()
            .connectTimeout(10, TimeUnit.SECONDS)
            .readTimeout(30, TimeUnit.SECONDS)
            .build()
    }

    // ── 服务来源 ────────────────────────────────────────────
    /** 当前生效的配置（官方或某一份自建）。null = 一份都没有。 */
    var active by mutableStateOf<AiConfig?>(null)
        private set

    /** 已保存的自建配置（不含官方那一条）。 */
    var selfConfigs by mutableStateOf<List<AiConfig>>(emptyList())
        private set

    /** 云同步是否登录 —— 官方服务的前提。 */
    var cloudLoggedIn by mutableStateOf(false)
        private set
    var cloudAccount by mutableStateOf("")
        private set

    // ── 用量 ────────────────────────────────────────────────
    //
    // 2.2.18：**只显示用户自己配置的接口的消耗**。官方服务那一半（`todayOfficial` /
    // `officialWeek` / `officialMonth` / `officialTrend`）全部删掉 —— 官方用量是运营侧
    // 在服务器上算的账，不该摆在用户的页面上。`AiUsageStore.OFFICIAL` 桶仍然继续记账
    // （`AiViewModel.recordUsage` 在写），只是没有任何界面再读它。
    var todaySelf by mutableStateOf(AiUsageStore.Day.ZERO)
        private set
    var weekTotal by mutableStateOf(AiUsageStore.Day.ZERO)
        private set
    var monthTotal by mutableStateOf(AiUsageStore.Day.ZERO)
        private set

    /** 近 14 天每天的用量（只剩自配一份，柱图单色）。 */
    var selfTrend by mutableStateOf<List<Pair<String, Long>>>(emptyList())
        private set

    /** 14 天趋势，界面直接用（与 [selfTrend] 同一个值，保留旧名字免得调用点全改）。 */
    val trend: List<Pair<String, Long>>
        get() = selfTrend

    /** 官方服务在服务器侧的额度；null = 没登录或没拿到。 */
    var cloudQuota by mutableStateOf<cn.edu.sicnu.scnujw.core.ai.CloudQuota?>(null)
        private set
    var quotaError by mutableStateOf<String?>(null)
        private set
    var loadingQuota by mutableStateOf(false)
        private set

    // ── 其它设置 ────────────────────────────────────────────
    var avatarOn by mutableStateOf(true)
        private set
    var pickupAiOn by mutableStateOf(true)
        private set
    var pickupNotifyOn by mutableStateOf(true)
        private set

    var notice by mutableStateOf<String?>(null)
        private set

    // ── 内联的自配接口表单（2.2.14）────────────────────────────

    var selfBaseUrl by mutableStateOf("")
        private set
    var selfModel by mutableStateOf("")
        private set
    var selfKey by mutableStateOf("")
        private set
    var selfTestResult by mutableStateOf<String?>(null)
        private set
    var selfTestOk by mutableStateOf(false)
        private set
    var testingSelf by mutableStateOf(false)
        private set

    // ── 模型候选与供应商（2.2.18 从 `AiConfigViewModel` 搬进来）──────────────
    //
    // 用户的原话是「那个容器太简略了，常用供应商、拉取模型列表、检测连接都放到主容器」。
    // 这些能力本来就在 `AiClient` / `AiProviders` / `AiModelCache` 里（`core` 层的纯函数），
    // 只是 2.2.14 把它们留在了 `ai_config`。搬状态而不搬实现，避免两套逻辑。

    /** 当前表单实际生效的供应商（由 Base URL 推断，用户选了预设就按预设）。 */
    var selfProviderId by mutableStateOf("")
        private set
    var models by mutableStateOf<List<String>>(emptyList())
        private set
    var modelSource by mutableStateOf(cn.edu.sicnu.scnujw.ui.ai.AiConfigViewModel.ModelSource.PRESET)
        private set
    var fetchingModels by mutableStateOf(false)
        private set
    var modelsError by mutableStateOf<String?>(null)
        private set
    private var fetchJob: kotlinx.coroutines.Job? = null

    /** 记忆条数（维护分组里显示，不加载全部内容）。 */
    var memoryCount by mutableStateOf(0)
        private set

    /** 接口地址与模型名都填了才让保存（Key 可以空 —— 本地 Ollama 之类不需要）。 */
    val canSaveSelf: Boolean
        get() = selfBaseUrl.isNotBlank() && selfModel.isNotBlank()

    fun usingSelf(id: String): Boolean = active?.id == id && !usingOfficial

    fun editSelfBaseUrl(text: String) {
        selfBaseUrl = text
        selfTestResult = null
        modelsError = null
        selfProviderId = AiProviders.detect(AiBaseUrl.normalize(text)).id
        refreshModelOptions()
    }

    /**
     * 选一个常用供应商：预填地址，模型候选跟着换。
     *
     * 与 `AiConfigScreen` 的 `newDraftFrom` 同一个语义，只是这里只填地址不填名称 ——
     * 主容器里的自配接口固定叫「自己配置的接口」。
     */
    fun applySelfProvider(providerId: String) {
        val provider = AiProviders.byId(providerId)
        if (provider.baseUrl.isBlank()) return
        selfBaseUrl = provider.baseUrl
        selfProviderId = provider.id
        selfTestResult = null
        modelsError = null
        refreshModelOptions()
    }

    fun selectModel(model: String) {
        selfModel = model
        selfTestResult = null
    }

    /** 模型候选：24h 缓存 → 供应商预置 → 空。与 `AiConfigViewModel.refreshModelOptions` 同一顺序。 */
    private fun refreshModelOptions() {
        val base = AiBaseUrl.normalize(selfBaseUrl)
        if (base.isBlank()) {
            models = emptyList()
            return
        }
        val cached = AiModelCache.load(ctx, base)
        if (cached != null && AiModelCache.isFresh(cached)) {
            models = cached.models
            modelSource = cn.edu.sicnu.scnujw.ui.ai.AiConfigViewModel.ModelSource.CACHE
            return
        }
        val preset = AiProviders.modelsOf(selfProviderId.ifBlank { AiProviders.detect(base).id })
        models = preset
        modelSource = cn.edu.sicnu.scnujw.ui.ai.AiConfigViewModel.ModelSource.PRESET
        if (preset.isEmpty() && cached != null) {
            models = cached.models
            modelSource = cn.edu.sicnu.scnujw.ui.ai.AiConfigViewModel.ModelSource.CACHE
        }
    }

    /** 现场拉一次模型列表（用表单里未保存的 Key）。 */
    fun fetchSelfModels() {
        val base = AiBaseUrl.normalize(selfBaseUrl)
        if (base.isBlank()) {
            modelsError = "先填接口地址"
            return
        }
        val draft = AiConfig(
            id = SELF_INLINE_ID,
            name = "拉取候选",
            baseUrl = base,
            model = selfModel.trim(),
            providerId = selfProviderId.ifBlank { AiProviders.detect(base).id },
            apiKey = selfKey.trim(),
        )
        fetchingModels = true
        modelsError = null
        fetchJob?.cancel()
        fetchJob = viewModelScope.launch {
            when (val r = withContext(Dispatchers.IO) { AiClient.fetchModels(draft) }) {
                is cn.edu.sicnu.scnujw.core.ai.ModelsResult.Ok -> {
                    models = r.models
                    modelSource = cn.edu.sicnu.scnujw.ui.ai.AiConfigViewModel.ModelSource.NETWORK
                    AiModelCache.save(ctx, base, r.models)
                }
                is cn.edu.sicnu.scnujw.core.ai.ModelsResult.Fail -> modelsError = r.message
            }
            fetchingModels = false
        }
    }

    fun editSelfModel(text: String) {
        selfModel = text
        selfTestResult = null
    }

    fun editSelfKey(text: String) {
        selfKey = text
        selfTestResult = null
    }

    /**
     * 保存内联表单。
     *
     * 固定 id `self_inline` —— 一个人只需要一个「我自己的 Key」。
     * 需要多份（本机 Ollama + 云端各一份）走「更多配置项」那页。
     */
    fun saveSelf() {
        val base = AiBaseUrl.normalize(selfBaseUrl)
        if (base.isBlank() || selfModel.isBlank()) {
            notice = "接口地址与模型名都要填。"
            return
        }
        viewModelScope.launch {
            val ok = withContext(Dispatchers.IO) {
                runCatching {
                    val snapshot = AiConfigStore.load(ctx)
                    val provider = AiProviders.detect(base)
                    val config = AiConfig(
                        id = SELF_INLINE_ID,
                        name = provider.label.ifBlank { "自定义接口" },
                        baseUrl = base,
                        model = selfModel.trim(),
                        providerId = provider.id,
                        apiKey = selfKey.trim(),
                    )
                    AiConfigStore.saveKey(ctx, SELF_INLINE_ID, selfKey.trim())
                    AiConfigStore.save(
                        ctx,
                        listOf(config) + snapshot.configs.filterNot { it.id == SELF_INLINE_ID },
                        SELF_INLINE_ID,
                    )
                    true
                }.getOrDefault(false)
            }
            if (ok) {
                notice = "已保存并启用。"
                selfKey = ""
                selfTestResult = null
                withContext(Dispatchers.IO) { reloadLocal() }
                refreshModelOptions()
            } else {
                notice = "保存失败，请重试。"
            }
        }
    }

    /** 「测试连接」：用表单里的值，只在内存里发请求，不写盘。 */
    fun testSelf() {
        val base = AiBaseUrl.normalize(selfBaseUrl)
        if (base.isBlank() || selfModel.isBlank()) return
        val draft = AiConfig(
            id = SELF_INLINE_ID,
            name = "测试",
            baseUrl = base,
            model = selfModel.trim(),
            providerId = AiProviders.detect(base).id,
            apiKey = selfKey.trim(),
        )
        testingSelf = true
        selfTestResult = null
        viewModelScope.launch {
            val r = withContext(Dispatchers.IO) { AiClient.ping(draft) }
            testingSelf = false
            when (r) {
                is AiClient.Result.Ok -> {
                    selfTestOk = true
                    selfTestResult = "连接成功"
                }
                is AiClient.Result.Fail -> {
                    selfTestOk = false
                    selfTestResult = r.message
                }
            }
        }
    }

    /** 停用自配接口：切回官方，但**不删配置** —— 用户的 Key 还在。 */
    fun disableSelf(id: String) {
        useOfficial()
    }

    /** 当前生效的是不是官方服务。 */
    val usingOfficial: Boolean get() = active?.official == true

    fun load() {
        viewModelScope.launch {
            withContext(Dispatchers.IO) {
                // 2.2.14：登录后默认用官方。只在一份可用的自配都没有时才动 ——
                // 用户自己填过 Key 并选中了它，悄悄改回官方等于把他的配置停用。
                if (cn.edu.sicnu.scnujw.core.ai.AiOwner.loggedIn(ctx)) {
                    AiConfigStore.ensureDefault(ctx)
                }
                reloadLocal()
            }
            refreshQuota()
        }
    }

    /** 从配置页返回后刷新（那边可能新建/切换了配置）。 */
    fun refresh() {
        viewModelScope.launch {
            withContext(Dispatchers.IO) { reloadLocal() }
            refreshQuota()
        }
    }

    private fun reloadLocal() {
        val snapshot = runCatching { AiConfigStore.load(ctx) }.getOrNull()
        selfConfigs = snapshot?.configs?.filterNot { it.official }.orEmpty()
        active = runCatching { AiConfigStore.activeFor(ctx) }.getOrNull()

        val session = runCatching { CloudSessionStore.load(ctx).session }.getOrNull()
        cloudLoggedIn = session != null
        cloudAccount = session?.user?.label.orEmpty()

        val today = LocalDate.now()
        // 2.2.18：只读 SELF 桶（官方用量不再上界面，见上面字段表头的说明）。
        todaySelf = AiUsageStore.day(ctx, AiUsageStore.Source.SELF, today)
        weekTotal = AiUsageStore.total(ctx, AiUsageStore.Source.SELF, 7, today)
        monthTotal = AiUsageStore.total(ctx, AiUsageStore.Source.SELF, 30, today)
        selfTrend = AiUsageStore.series(ctx, AiUsageStore.Source.SELF, 14, today)
            .map { (day, d) -> day to d.total }

        memoryCount = runCatching {
            AiMemoryStore.load(ctx, cn.edu.sicnu.scnujw.core.ai.AiOwner.of(ctx)).size
        }.getOrDefault(0)
        avatarOn = runCatching { AiAvatarPrefs.isOn(ctx) }.getOrDefault(true)
        val pickup = runCatching { PickupNotifySettings.load(ctx) }.getOrNull()
        pickupAiOn = pickup?.aiParse ?: true
        pickupNotifyOn = pickup?.enabled ?: true
    }

    /**
     * 向服务器要官方服务的额度。
     *
     * 失败不抛给界面 —— 没网时这一页仍要能看本机账本。但要把失败原因留住，
     * 让界面说「拿不到剩余额度」，而不是显示一个看起来像真数字的 0。
     */
    fun refreshQuota() {
        val session = runCatching { CloudSessionStore.load(ctx).session }.getOrNull()
        if (session == null) {
            cloudQuota = null
            quotaError = null
            return
        }
        loadingQuota = true
        viewModelScope.launch {
            try {
                val quota = withContext(Dispatchers.IO) { fetchQuota(session) }
                cloudQuota = quota
                quotaError = null
                // 2.2.18：不再把服务端下发的官方每日 token 灌回本机账本。
                // 那个桶现在没有任何界面在读，灌进去只是让本机多存一份用户看不到的数字。
                // 额度本身仍然要拿 —— 它是「今天还能不能问」的唯一来源。
            } catch (e: Exception) {
                cloudQuota = null
                quotaError = e.message ?: "拿不到剩余额度"
            } finally {
                loadingQuota = false
            }
        }
    }

    /** 额度统一走 `core/ai/AiQuota.kt` —— 子页读的是同一个函数，数字必然一致。 */
    private fun fetchQuota(session: CloudSession): cn.edu.sicnu.scnujw.core.ai.CloudQuota =
        cn.edu.sicnu.scnujw.core.ai.AiQuotaClient.fetch(session)

    // ── 切换服务来源 ────────────────────────────────────────

    /**
     * 切到官方服务。
     *
     * 需要一份 official 配置；没有就建一份。**不覆盖**用户已有的自建配置，
     * 只是把 active 指过去 —— 随时能切回来，也不会丢掉已填的 Key。
     */
    fun useOfficial() {
        viewModelScope.launch {
            val ok = withContext(Dispatchers.IO) {
                runCatching {
                    val snapshot = AiConfigStore.load(ctx)
                    val self = snapshot.configs.filterNot { it.official }
                    val official = snapshot.configs.firstOrNull { it.official } ?: AiConfig(
                        id = OFFICIAL_CONFIG_ID,
                        name = "官方服务",
                        baseUrl = "",
                        model = "",
                        providerId = AiProviders.OFFICIAL_ID,
                    )
                    AiConfigStore.save(ctx, listOf(official) + self, official.id)
                    true
                }.getOrDefault(false)
            }
            if (ok) {
                notice = "已切换到官方服务。"
                withContext(Dispatchers.IO) { reloadLocal() }
                refreshQuota()
            } else {
                notice = "切换失败，请重试。"
            }
        }
    }

    /** 切回某一份自建配置。 */
    fun useSelf(configId: String) {
        viewModelScope.launch {
            val ok = withContext(Dispatchers.IO) {
                runCatching {
                    val snapshot = AiConfigStore.load(ctx)
                    if (snapshot.configs.none { it.id == configId }) return@runCatching false
                    AiConfigStore.save(ctx, snapshot.configs, configId)
                    true
                }.getOrDefault(false)
            }
            if (ok) {
                notice = "已切换。"
                withContext(Dispatchers.IO) { reloadLocal() }
                refreshQuota()
            }
        }
    }

    // ── 其它开关 ────────────────────────────────────────────

    fun setAvatar(on: Boolean) {
        runCatching { AiAvatarPrefs.setOn(ctx, on) }
        avatarOn = on
    }

    fun setPickupAi(on: Boolean) {
        runCatching { PickupNotifySettings.setAiParse(ctx, on) }
        pickupAiOn = on
    }

    fun clearUsage() {
        runCatching { AiUsageStore.clear(ctx) }
        runCatching { reloadLocal() }
        notice = "本机用量记录已清空。服务端记的那份不受影响。"
    }

    fun clearModelCache() {
        runCatching { AiModelCache.clear(ctx) }
        notice = "模型列表缓存已清空，下次进配置页会重新拉取。"
    }

    fun clearNotice() {
        notice = null
    }

    private companion object {
        // 2.2.14：配额的数据类与请求都搬到 `core/ai/AiQuota.kt` 了 ——
        // 「记忆与用量统计」子页要读同一份，两处各写一份迟早对不上。
        val OFFICIAL_CONFIG_ID = cn.edu.sicnu.scnujw.core.ai.AiConfigStore.OFFICIAL_CONFIG_ID

        /** 内联表单保存用的固定 id：一个人只需要一个「我自己的 Key」。 */
        const val SELF_INLINE_ID = "self_inline"
    }
}
