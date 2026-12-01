# 帮主影视 iOS

SwiftUI 原生 iPhone / iPad MVP，最低 iOS 16。支持小黑咪兼容站点的首页、搜索、分类筛选与翻页、详情、线路选集、AVPlayer 播放及站点设置。Android TV 工程、包名与 applicationId 保持不变。

**本次生成的是未签名 IPA，不能点开就安装到 iPhone。** 必须使用自己的 Apple 账号签名并配置设备描述文件，或从 Xcode 直接运行。当前 Mac 没有签名证书和连接的 iPhone，未完成真机播放与界面验收。

## 先在自己的 iPhone 运行

1. 打开 `ios/BangzhuTV.xcodeproj`，选择 `BangzhuTV` scheme。
2. 在 Xcode → Settings → Accounts 中添加 Apple ID。免费账号可以选择 Personal Team。
3. 选择项目 → TARGETS → BangzhuTV → Signing & Capabilities，勾选 Automatically manage signing，选择自己的 Team。
4. 将 Bundle Identifier 改成自己唯一的值。默认 `com.bangzhu.tv.ios` 是开发用标识，可在 `ios/Config.xcconfig` 修改；也可复制 `ios/Signing.example.xcconfig` 为 `ios/Signing.local.xcconfig` 后填写 Team ID 和 Bundle Identifier。本地签名配置已被 Git 忽略。
5. 用数据线连接 iPhone，解锁并信任这台 Mac；按设备提示开启「设置 → 隐私与安全性 → 开发者模式」。
6. 在 Xcode 顶部运行设备中选择这台 iPhone，点击 Run。需要时在「设置 → 通用 → VPN 与设备管理」中信任自己的开发者描述文件。
7. 在 App 中依次验证首页、搜索、分类筛选、详情、播放和设置。播放器支持系统播放控制，点击其他剧集可切换；播放失败可重试或返回切换线路。

如果设备的 iOS 版本超出当前 Xcode 支持范围，先升级到与该设备匹配的 Xcode。当前 Mac 是 Xcode 15.2 / SDK 17.2，不能假定它能调试最新系统的 iPhone。

### 免费 Apple ID 的限制

Personal Team 通常只能用于自己有限数量的开发设备，签名有效期约 7 天，到期后需重新签名安装。它不支持正常的 Ad Hoc / App Store / TestFlight 分发。把未签名 IPA 发给朋友不会使它自动可安装，朋友需要使用自己的开发签名或受支持的分发途径。

## 构建与测试

所有命令均在项目根目录运行。iOS 工程没有 Swift Package、CocoaPods 或 KMP 依赖，直接链接系统 `libxml2`，不需要先运行 Gradle。

```bash
# 在 Mac 上复用 Android HTML fixture 测试 Swift 解析器
bash ios/scripts/test.sh

# 可选：实际访问默认站点并检查 HLS 播放列表，不代替 AVPlayer 真机验证
bash ios/scripts/smoke.sh

# SDK 编译：支持没有安装 Simulator runtime 的 Mac
bash ios/scripts/build.sh simulator
bash ios/scripts/build.sh device-unsigned

# 从真机 arm64 .app 生成用于后续签名的 IPA
bash ios/scripts/build.sh package-unsigned

# 已配置 Team、证书和平台后生成签名 archive
bash ios/scripts/build.sh archive
```

| 产物 | 路径 | 用途 |
| --- | --- | --- |
| 模拟器 App | `ios/.build/Simulator/BangzhuTV.app` | 安装到兼容模拟器，不能装到 iPhone |
| 真机未签名 App | `ios/.build/Device/BangzhuTV.app` | arm64，需签名 |
| 未签名 IPA | `ios/.build/BangzhuTV-unsigned.ipa` | 标准 Payload ZIP，需另行签名和设备 provisioning |
| 成功签名后的 archive | `ios/.build/BangzhuTV.xcarchive` | 本次未生成，需先解决下文阻塞 |
| 成功导出的签名 IPA | `ios/.build/export/` | 本次未生成 |

正常的模拟器调试需要先在 Xcode → Settings → Platforms 下载 iOS Simulator runtime，再选择模拟器并 Run。本次 Mac 没有可用 runtime，使用直接构建 target 的方式完成了 SDK 编译和链接，尚未启动模拟器。当前磁盘约剩 10 GiB，未下载大型 runtime，也没有删除用户文件来腾空间。

## 用付费开发者账号给朋友体验

### Ad Hoc IPA

1. 加入 Apple Developer Program，准备 Apple Distribution 证书及其私钥。
2. 在 Developer 账号中注册 App ID 和朋友设备的 UDID。Ad Hoc 描述文件必须包含目标设备。
3. 在 Xcode 选择该付费 Team 与正式 Bundle Identifier，选择 Any iOS Device，Product → Archive。
4. 在 Organizer → Distribute App 选择 Ad Hoc 对应的导出方式，使用正确的分发证书和描述文件。Xcode 版本不同，菜单名称可能略有差异。
5. 或使用项目提供的 Xcode 15 导出配置：

```bash
bash ios/scripts/build.sh archive
bash ios/scripts/build.sh export "$PWD/ios/ExportOptions-AdHoc.plist"
```

导出的 IPA 仅能安装到描述文件允许的设备，可通过 Xcode 的 Devices and Simulators 或 Apple Configurator 安装。通过网页安装还需要合适的 OTA 托管配置；单独发送下载链接并不保证可安装。描述文件及证书会过期，Ad Hoc 也不是永久安装。

### TestFlight

1. 在 App Store Connect 为同一 Bundle Identifier 创建 App，准备图标、版本及测试信息。
2. 使用 Apple 当前接受的 Xcode / SDK 构建签名 archive。本机的 Xcode 15.2 是旧版，正式上传前需要检查并满足当时的 SDK 要求。
3. Organizer → Distribute App → App Store Connect → Upload，等待构建处理后在 TestFlight 添加测试员。
4. 外部测试通常需要 Beta App Review。朋友通过 TestFlight 安装；每个测试构建通常有效 90 天，需要持续上传更新。

需要先导出 App Store IPA 再上传时，可使用：

```bash
bash ios/scripts/build.sh export "$PWD/ios/ExportOptions-TestFlight.plist"
```

此命令只导出，不会自动上传、提交审核或邀请朋友。上述两份 ExportOptions 为 Xcode 15 使用的 `ad-hoc` / `app-store` 方法；若升级后 Xcode 提示方法名称变化，优先使用新版 Organizer 生成对应配置。

## 本次验证结果（2026-11-30）

| 检查 | 结果 | 可复核证据 |
| --- | --- | --- |
| Git 最新代码 | 从 `6b85e12` 快进到 `5bbe037`，10 个提交；原工作区无未提交修改 | `git log` |
| Android 单元测试 | 8 个 suite，28 项通过，0 失败 | `app/build/test-results/testDebugUnitTest/` |
| Android Debug 构建 | 成功 | `app/build/outputs/apk/debug/app-debug.apk` |
| Swift 解析与配置测试 | 43 项通过，使用原 Android fixture | `bash ios/scripts/test.sh` |
| Swift 实时网络检查 | 首页 5 组、搜索 1 条、电影分类 48 条、详情 1 条线路、HLS 播放列表可读取 | `ios/.build/logs/network.log` |
| 模拟器 SDK 构建 | 成功，x86_64 / arm64 | `ios/.build/logs/simulator.log` |
| 真机 SDK 构建 | 成功，arm64，未签名 | `ios/.build/logs/device.log` |
| 正常 scheme archive | 失败，平台目的地不可用 | `ios/.build/logs/archive.log` |
| 真机签名构建 | 失败，未选择开发 Team | `ios/.build/logs/signing.log` |
| 可直接安装的已签名 IPA | 未生成 | 缺 Team、签名证书和 provisioning |
| 模拟器 UI / 真机播放验收 | 未运行 | 没有 runtime / 已连接 iPhone |

首次 Android 离线基线因缓存不完整失败；通过 Mac 现有代理下载依赖后，最终执行 `:app:testDebugUnitTest :app:assembleDebug` 成功。日志在 `ios/.build/logs/android.log`。Gradle Wrapper 为 8.10.2、Kotlin 插件 2.1.0，使用本机 Amazon Corretto 17；系统默认 Java 11 不适合当前 Android 构建。

archive 的实际错误：

```text
Unable to find a destination matching the provided destination specifier
iOS 17.2 is not installed. To use with Xcode, first download and install the platform
```

直接使用已安装 SDK 编译成功，但开启签名时的实际错误：

```text
Signing for "BangzhuTV" requires a development team.
Select a development team in the Signing & Capabilities editor.
```

系统签名身份查询返回 `0 valid identities found`。因此没有可导出的签名 archive，未进行没有输入产物的 export；也没有声称任何设备已经安装成功。目前可行路径是在补齐对应平台后，使用免费 Personal Team 为自己的已注册 iPhone 签名运行，或使用付费 Team 继续 Ad Hoc / TestFlight 分发。

## 迁移决策与兼容范围

当前项目不适合直接整体迁移到 Kotlin Multiplatform。页面解析依赖 JVM Jsoup，网络依赖 OkHttp，历史记录依赖 Room，Gaze 会话依赖 Android WebView；红果模块还包含 Android 平台调用及加密播放数据源，接口更新加载的是 Android 模块。仅移动到 `shared/commonMain` 不能在 iOS 编译运行。

本次采用独立 SwiftUI MVP，不改 Android UI 或 Gradle 工程。URLSession 处理网络，系统 libxml2 的 HTML/XPath 处理页面，AVPlayer 播放。默认站点、`/index.php/vod/` URL 路由、分类 ID、`player_aaaa` 数据格式、`encrypt=0` 播放解析、HLS 回退和最新版语言筛选 query 修复与 Android 保持兼容；现有 Android fixture 为兼容验证依据。

| 功能 | iOS MVP |
| --- | --- |
| 小黑咪首页、搜索、分类排序、站点筛选、分类翻页 | 已实现 |
| 详情、播放线路、剧集切换、播放错误提示与重试 | 已实现 |
| HTTPS 根地址设置与保存 | 已实现，URLSession 保持系统 TLS 校验 |
| AVPlayer 可解码的 HLS / 直连媒体 | 已实现地址解析与播放器页面；真机效果待验证 |
| 搜索翻页、历史记录、收藏、续播、自动下一集 | 暂未实现 |
| 红果短剧、Gaze 登录与 WebView 会话 | 暂未实现 |
| 网页挑战、加密播放器、DRM、特殊 Referer/Cookie 媒体头 | 暂未实现 |
| Android 内置 Clash/VPN、接口热更新、Android 原生媒体解密 | 暂未实现 |

视频 URL 有效并不保证 AVPlayer 支持其编码、封装或鉴权。站点变化、限流和媒体服务异常也可能导致播放失败。媒体允许系统 AVFoundation 按配置读取 HTTP 资源，普通网页请求仍使用系统 ATS 限制；设置站点应优先使用 HTTPS。

后续优先完成真机 UI / 播放验证，再按实际需要增加其他站点和历史记录。若以后需要 KMP，建议先将不依赖 Android/JVM 的纯数据模型、路由和播放地址变换独立成可测试模块，再分别提供 iOS/Android 网络及 HTML 解析适配层；不为迁移改写 Android UI。

## 新增和修改文件

- `.gitignore`：增加 iOS 构建产物及本地签名材料忽略规则。
- `README-ios.md`：安装、构建、签名、测试证据和限制。
- `ios/BangzhuTV.xcodeproj/project.pbxproj`、`ios/BangzhuTV.xcodeproj/xcshareddata/xcschemes/BangzhuTV.xcscheme`：原生工程与共享 scheme。
- `ios/BangzhuTV/BangzhuTVApp.swift`、`Views.swift`：SwiftUI 页面和 AVPlayer 生命周期。
- `ios/BangzhuTV/Models.swift`、`HTMLParser.swift`、`SiteClient.swift`：模型、解析、网络与兼容路由。
- `ios/BangzhuTV/Bridge.h`、`Info.plist`：系统 HTML 库桥接和 App 配置。
- `ios/Config.xcconfig`、`Signing.example.xcconfig`：Bundle ID 和本地签名入口。
- `ios/ExportOptions-AdHoc.plist`、`ExportOptions-TestFlight.plist`：付费账号导出配置。
- `ios/Tests/ParserTests.swift`、`NetworkSmoke.swift`：离线兼容与可选实时检查。
- `ios/scripts/test.sh`、`smoke.sh`、`build.sh`、`package_unsigned.py`：可复现测试、构建、导出及未签名打包。

除 `.gitignore` 外没有修改原项目已跟踪文件。未删除数据库、图片、脚本或原有本地文件；没有提交账号、密钥、私钥或 provisioning profile。此次工作尚未 Git commit 或 push。
