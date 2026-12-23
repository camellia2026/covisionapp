# 玩转川狮（CoVision）

四川师范大学校园生活 Android 客户端。把教务系统与校内各类生活服务收进一个原生界面里，
不用在十几个小程序和网页之间来回跳。

本仓库是**源码仓库**：只放客户端源码、构建脚本与许可证。安装包走 Releases。

## 下载

最新版在 [Releases](../../releases) 页。装好的应用也会在启动时自动检查更新，更新包会核对
签名与已安装应用一致后才交给系统安装器。

- 系统要求：Android 12 及以上（`minSdk 31`）
- 非官方客户端，与四川师范大学无关联

## 功能

**教务**（正方 WebForms + 树维 EAMS）—— 成绩与绩点、平时成绩、考试安排、学习进度、
选课结果、空闲教室、培养方案、班级课表与教室占用、校历、打印证明。一次登录，
三个业务系统静默换票。

**校园生活** —— 川师微生活（含电费、饮水、淋浴、一卡通余额与付款码）、快递取件码
（读通知栏自动取码，支持京东 / 淘宝 / 菜鸟 / 顺丰 / 拼多多 / 抖音 / 得物）、图书馆空间预约、
报修与服务监督。

**AI 助手** —— 内置学业助手，支持 DeepSeek、OpenAI、通义、智谱、Moonshot、硅基流动、
火山方舟、OpenRouter 等 14 家模型服务的自填 Key 接入，也可以接本地 Ollama / LM Studio。
支持流式输出、Markdown 与数学公式排版（纯原生绘制，不走 WebView）、工具调用、学习模式出题。

**其他** —— 桌面小部件（今日课程）、课程与考试提醒、QQ 频道、应用内更新。

## 源码结构

```
app/                  主应用：Compose 页面、教务网络层与解析、缓存、更新、AI 助手
feature-shower/       淋浴模块（独立 library，BLE 直连 + 云端订单）
gradle/               版本目录与 wrapper
```

技术栈：Kotlin + Jetpack Compose（Material 3）。`compileSdk 37` / `targetSdk 36` / `minSdk 31`，
Java 17。UI 组件与配色基于 [COUI](https://github.com/itoseo/coui)。

包名是 `cn.edu.sicnu.scnujw` —— 沿用项目早期的命名，只是安装身份的内部标识，
不影响功能，也不代表与本项目的归属关系。

## 构建

需要 JDK 17 与 Android SDK Platform 37。

```bash
# 1. 指向本机 SDK（或改为设置 ANDROID_HOME 环境变量）
echo "sdk.dir=/path/to/Android/Sdk" > local.properties

# 2. 编一个调试包
./gradlew :app:assembleDebug
```

`local.properties` 与 `keystore.properties` 都不在版本控制里，缺失也不影响 `assembleDebug` ——
没有签名配置时会回退到 AGP 自动生成的调试证书。要出正式包才需要自备 keystore：

```properties
# keystore.properties
storeFile=release.jks
storePassword=…
keyAlias=…
keyPassword=…
```

`app/build.gradle.kts` 里几个可选构建开关（都可由 `-P` 或 `local.properties` 传入）：
`updateManifestUrl`（更新清单地址，留空即关闭应用内更新）、`statsEndpoint`（统计上报，留空即不启用）、
`adminTools`（管理员测试入口，默认关）。

运行测试：

```bash
./gradlew :app:testDebugUnitTest
```

## 隐私

- **无内置账号**：所有教务与生活服务数据都按你登录的账号从各系统动态加载。
- **凭据只在本机**：Cookie、票据、密码都加密存储在本机（Android Keystore），不上传。
  Keystore 不可用时宁可不落盘。
- **离线优先**：网络失败时显示上次缓存并标注时间；从未取到数据就显示错误态，不伪造内容。
- **可关的上报**：诊断日志默认关闭，开启后只存本机，导出与写入各做一次脱敏。
- 应用内不含任何内置账号、示例数据或离线页面样本；桌面小部件选择器里的示意课程是虚构的。

## 许可证与来源

本项目是 [SicnuJw](https://gitee.com/zjy2968466837/SicnuJw) 的**派生作品**，遵循 MIT 许可证。
上游版权声明保留在 [LICENSE](LICENSE) 中，按 MIT 要求不得删除。

### 关于 iSicnu

本项目的部分接口细节参考了 **iSicnu**（`com.gakiji.isicnu`，四川师范大学的另一个非官方客户端，
与本项目无隶属关系，亦未参与本项目）。具体是：

- QQ 频道的发帖 / 评论 / 回复 / 点赞参数结构；
- 小米超级岛与实时通知的 extras 键名；
- 成绩单打印的页面版式规则；
- 部分教务接口的路由形式。

这些信息来自对 iSicnu 1.5.0 安装包的**静态分析**（键名、字段层级、常量），
**本仓库不包含 iSicnu 的任何反编译产物或源代码**，也没有复制其实现代码。
落在这里的是从观察中提炼的协议事实，代码本身是重写的，且有多处**刻意与 iSicnu 不同**
（例如小米超级岛的版本门槛），原因写在对应文件的注释里。

iSicnu 的著作权归其作者所有。此处仅作来源说明与致谢。

## 免责声明

非官方客户端，与四川师范大学无任何关联，未获得学校授权或认可。教务数据仅供参考，
不作为成绩、学籍等任何正式依据。使用本软件产生的风险由使用者自行承担。
