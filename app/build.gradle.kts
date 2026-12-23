import java.util.Properties

plugins {
    alias(libs.plugins.android.application)
    alias(libs.plugins.kotlin.compose)
}

android {
    namespace = "cn.edu.sicnu.scnujw"
    compileSdk = 37

    // local.properties 的值（不入版本控制）。提到 android{} 顶层是因为
    // defaultConfig 与 buildTypes 两处都要读它，放在 defaultConfig 里另一处读不到。
    val localProps = Properties().apply {
        rootProject.file("local.properties")
            .takeIf { it.exists() }
            ?.inputStream()
            ?.use { load(it) }
    }

    defaultConfig {
        // Dreamcamellia 系列：玩转川狮（内部代号 CoVision）
        // namespace 保持上游的 cn.edu.sicnu.scnujw（381 个文件的包声明不动），
        // 只改安装身份，避免和原版共存/被误认。
        //
        // 2.2.6：应用名从内部代号 AFP 改为「玩转川狮」（AFP 自此只作项目组名），
        // applicationId 一并从 com.camelliadream.afp 改为 covision —— 对系统而言是**另一个应用**：
        // 可与旧版共存，但旧包的登录态与本地缓存都不继承（见 CHANGELOG 2.2.6）。
        applicationId = "com.camelliadream.covision"
        // COUI-Kit 0.0.1-alpha9 的 manifest 下限是 31；本分支为其专属 UI 分支，
        // 主分支仍保持 26。升级时同步核对 AAR metadata（minCompileSdk 37 / AGP 9.1+）。
        minSdk = 31
        targetSdk = 36
        // 版本约定见 主线.md：承接上游 v2.2 框架与内容，本产品从 2.0.0 起算
        // versionCode = major*10000 + minor*100 + patch
        versionCode = 20222
        versionName = "2.2.22"

        // 应用内更新的清单地址：写在 local.properties（不入版本控制）或 -PupdateManifestUrl=…
        // 留空时整个功能关闭（不发任何更新请求）。命令行 -P 优先，方便本地联调。
        // 2.2.13：默认指向**我们自己的服务器**（原来默认空串 = 功能整体关闭）。
        // 清单与 APK 都由自建服务端托管；debug 可用 local.properties 覆盖成本地地址。
        // 留空仍可显式关闭（写 updateManifestUrl= 空值）。
        val updateUrl = (providers.gradleProperty("updateManifestUrl").orNull
            ?: localProps.getProperty("updateManifestUrl")
            ?: "https://xyt.camelliadream.online/updates/app-latest.json").trim()
        buildConfigField("String", "UPDATE_MANIFEST_URL", "\"$updateUrl\"")

        // 统计服务地址，支持逗号分隔（CloudBase 中转第一、Azure 直连第二）：
        // statsEndpoint=https://<cloudbase-relay>/v1/stats,https://<azure>/v1/stats
        // 公开构建留空 = 不启用统计（APK 内不含任何自建服务地址）。
        val statsUrl = (providers.gradleProperty("statsEndpoint").orNull
            ?: localProps.getProperty("statsEndpoint")
            ?: "").trim()
        buildConfigField("String", "STATS_ENDPOINT", "\"$statsUrl\"")

        // ── 管理员测试构建（2.2.4）───────────────────────────────────────────
        // 控制「调试」组里只给管理员看的两项：项目仓库、诊断日志（含交互日志）。
        //
        // 为什么用构建期常量而不是运行期的 LocalAdminMode：需求写的是「只有管理员测试**版本**」，
        // 这是包的属性，不是会话状态。而且 LocalAdminMode 在退出登录时会被 disable
        // （AuthSessionManager），若是它单独控制可见性，管理员点一次退出登录，调试组的两行就消失了。
        //
        // 2.2.x 是管理员本地测试线，默认开；公开发行前必须置 false —— release-audit.sh 会拦。
        val adminTools = (providers.gradleProperty("adminTools").orNull
            ?: localProps.getProperty("adminTools")
            ?: "true").trim().toBooleanStrictOrNull() ?: true
        buildConfigField("boolean", "ADMIN_TOOLS", adminTools.toString())

    }

    // ── 管理员设备白名单（2.2.13）─────────────────────────────────────────────
    // 管理员身份改由「云端账号 role == admin」驱动（服务端 guards.ts 会再校验一次）。
    // 但本地开发时连不上服务器也要能进调试页，所以留一个设备白名单后门：
    // `DeviceIdentity.deviceId(ctx)` 出现在这个逗号分隔列表里就算管理员。
    //
    // 这里只算原始值；真正决定注入什么在 buildTypes 里做 —— release 必须注入空串。
    val adminDeviceIdsRaw = (providers.gradleProperty("adminDeviceIds").orNull
        ?: localProps.getProperty("adminDeviceIds")
        ?: "").trim()

    // ── 登录页的「管理员登录（本地测试）」入口（2.2.13 打磨）───────────────────
    // 2.2.13 之前这个按钮的条件是 `BuildConfig.DEBUG` —— 而日常打包与自测恰恰都是
    // debug 包，于是它永远在首屏上，用户看到的就是「怎么还有管理员入口」。
    //
    // 现在改成独立开关，**默认关**。要离线预览界面时在 local.properties 写：
    //   showLocalAdminEntry=true
    // 它仍只在 debug 构建里可能生效（release 恒 false），所以正式包永远看不到。
    val showLocalAdminEntryRaw = (providers.gradleProperty("showLocalAdminEntry").orNull
        ?: localProps.getProperty("showLocalAdminEntry")
        ?: "false").trim().toBooleanStrictOrNull() ?: false

    // ── 官方服务器地址（2.2.13 打磨）─────────────────────────────────────────
    // 地址写死在代码里，UI 上不再出现输入框：
    //  1. 不落盘 → 反编译或 root 拿不到「你连的是哪台」；
    //  2. 不可改 → 不可能被改成钓鱼地址骗走密码；
    //  3. 不展示 → 不给攻击者省事。
    // debug 构建可用 local.properties 的 cloudBaseUrl 覆盖（本地联调），release 恒官方地址。
    val cloudBaseUrlRaw = (providers.gradleProperty("cloudBaseUrl").orNull
        ?: localProps.getProperty("cloudBaseUrl")
        ?: "").trim()
    val officialCloudBaseUrl = "https://xyt.camelliadream.online"

    // ── 签名：debug 与 release 统一用同一把钥匙 ───────────────────────────────
    // 凭据在仓库根 keystore.properties（不入版本控制）。缺失时回退默认 debug 证书，
    // 保证新克隆仍能 assembleDebug。UpdateManager 会校验「下载包签名与已安装应用一致」，
    // 所以这把钥匙一旦启用就不得更换，否则自动更新与覆盖安装都会失败。
    val keystorePropsFile = rootProject.file("keystore.properties")
    val keystoreProps = Properties().apply {
        if (keystorePropsFile.exists()) keystorePropsFile.inputStream().use { load(it) }
    }
    val hasAfpKey = keystorePropsFile.exists() &&
        !keystoreProps.getProperty("storeFile").isNullOrBlank()

    signingConfigs {
        if (hasAfpKey) {
            create("afp") {
                storeFile = rootProject.file(keystoreProps.getProperty("storeFile"))
                storePassword = keystoreProps.getProperty("storePassword")
                keyAlias = keystoreProps.getProperty("keyAlias")
                keyPassword = keystoreProps.getProperty("keyPassword")
                // minSdk 31：v1(JAR) 无机型需要；v2/v3 足够且兼容全部目标
                enableV1Signing = false
                enableV2Signing = true
                enableV3Signing = true
            }
        }
    }

    buildTypes {
        debug {
            if (hasAfpKey) signingConfig = signingConfigs.getByName("afp")
            // 白名单只在 debug 包里有值。release 恒为空串：白名单是编译期常量，
            // 就算判定逻辑写了 `BuildConfig.DEBUG &&`，字符串本身仍会打进包里，
            // 唯一干净的做法是让它干脆不存在。
            buildConfigField("String", "ADMIN_DEVICE_IDS", "\"$adminDeviceIdsRaw\"")
            // 管理员本地登录入口：debug 下按开关，默认关
            buildConfigField("boolean", "SHOW_LOCAL_ADMIN_ENTRY", showLocalAdminEntryRaw.toString())
            // 服务器地址：debug 可被 local.properties 覆盖，缺省官方
            buildConfigField(
                "String",
                "CLOUD_BASE_URL",
                "\"${cloudBaseUrlRaw.ifEmpty { officialCloudBaseUrl }}\"",
            )
        }
        release {
            isMinifyEnabled = false
            proguardFiles(getDefaultProguardFile("proguard-android-optimize.txt"), "proguard-rules.pro")
            if (hasAfpKey) signingConfig = signingConfigs.getByName("afp")
            buildConfigField("String", "ADMIN_DEVICE_IDS", "\"\"")
            // 正式包：这两个都不允许出现
            buildConfigField("boolean", "SHOW_LOCAL_ADMIN_ENTRY", "false")
            buildConfigField("String", "CLOUD_BASE_URL", "\"$officialCloudBaseUrl\"")
        }
    }
    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }
    buildFeatures {
        compose = true
        buildConfig = true
    }
    // 2.2.11：把 -Dcloud.e2e.* 转发进测试 JVM。
    // CloudLiveRoundTripTest 要连一个真实的后端跑完整往返，缺参数就自动跳过；
    // 不转发的话它永远是 skipped，等于没有这条测试。
    testOptions {
        unitTests.all { t ->
            listOf("cloud.e2e.base", "cloud.e2e.user", "cloud.e2e.pass").forEach { key ->
                System.getProperty(key)?.let { t.systemProperty(key, it) }
            }
        }
    }
}

dependencies {
    implementation(libs.androidx.core.ktx)
    implementation(libs.androidx.lifecycle.runtime.ktx)
    implementation(libs.androidx.lifecycle.viewmodel.compose)
    implementation(libs.androidx.activity.compose)
    implementation(platform(libs.androidx.compose.bom))
    implementation(libs.androidx.compose.ui)
    implementation(libs.androidx.compose.ui.graphics)
    implementation(libs.androidx.compose.ui.tooling.preview)
    implementation(libs.androidx.compose.material3)
    implementation(libs.androidx.compose.material.icons)
    // COUI：主题与组件默认值走 coui-material3 适配器；配色仍由 ScnuJwTheme 的 M3 色板提供
    implementation(libs.coui)
    implementation(libs.coui.material3)
    implementation(libs.androidx.navigation.compose)
    // 桌面小部件：Glance 卡片 + 课间自动翻页的 WorkManager
    implementation(libs.androidx.glance.appwidget)
    implementation(libs.androidx.work.runtime.ktx)
    implementation(libs.okhttp)
    implementation(libs.jsoup)
    implementation(project(":feature-shower"))
    implementation(libs.androidx.camera.core)
    implementation(libs.androidx.camera.camera2)
    implementation(libs.androidx.camera.lifecycle)
    implementation(libs.androidx.camera.view)
    implementation(libs.mlkit.barcode.scanning)
    // 微生活绑定页：把微信授权链接生成本地二维码（只编码，不涉及扫描）
    implementation(libs.zxing.core)
    // 住理图形验证码：裸 SVG → Bitmap（不走 WebView）
    implementation(libs.androidsvg)
    debugImplementation(libs.androidx.compose.ui.tooling)
    // 脱敏/黑名单等纯逻辑用 JVM 单测兜住（不影响 APK）
    testImplementation("junit:junit:4.13.2")

    // 本地 JVM 单测里的 android.jar org.json 是空壳（方法调用即抛 not mocked）。
    // 用真实的 org.json 实现让清单解析可测；仅测试类路径，不进 APK。
    testImplementation("org.json:json:20240303")
}
