# Android 手机和电视版发布交接

从 GitHub 的 `codex/android-release-handoff` 分支构建下一版 Android APK。红果每日检查已经在 `main` 上运行。启用接口自动发布需要另一台电脑上原有的接口签名私钥及密码。APK 覆盖安装也需要原有的 APK 签名材料。

```bash
git fetch origin
git switch --track origin/codex/android-release-handoff
```

## 本轮改动

- 手机和 TV 共用 VPN 设置。默认每天 19:00 到次日 00:00，开关和节点选择保留。开启后只选择实际代理节点，订阅里的分组和分流规则统一为一个全局出口。进前台且处于时间段才连接，退后台或过了结束时间断开。
- 系统 VPN 通过 Android 应用白名单仅代理本包。部分电视没有可用的 VPN 授权界面时，应用改用自己的本地 HTTP 代理。设置页显示连接中和断开中，网络请求可等待切换完成。播放器切换线路时保留分集、进度及播放状态，再恢复播放。
- TV 订阅名称和地址改为只读显示，按「修改」才打开输入框。剧集播放器调整底部按钮布局，留出音量显示空间。遥控器返回键优先关闭选集、分辨率等弹窗或播放器控制条，关闭后才进入原退出流程。
- 红果补了完整分集目录。手机和 TV 共用的 Android 客户端启动时会检查并下载通过验签的接口包，下次启动加载。设置页仍可手动更新并立即应用。
- `main` 的红果工作流每天北京时间约 03:23 检查 `tsukiyo-zero/hongguoTV`。已有 Kotlin core 文件的兼容改动会合并后构建并跑云端 Android TV 播放验证。合并冲突或 core 文件增删会中止。公开仓库使用标准托管运行器免费。首次云端检查、构建、单测、第四集取流及播放已经通过。[运行记录](https://github.com/bang919/bangzhu_tv/actions/runs/47510305822)

## 构建与签名 APK

1. 使用 JDK 17 和 Android SDK 35。当前源码的 `versionCode` 为 5，`versionName` 为 1.0.3。发下一版时按实际已分发版本递增 `versionCode`，并更新 `versionName`。
2. 从仓库根目录运行以下命令。release 产物在 `app/build/outputs/apk/release/app-release-unsigned.apk`。项目使用一份 APK 兼容 Android 手机和电视。

   ```bash
   bash gradlew :app:testDebugUnitTest :app:assembleDebug :app:assembleRelease
   ```

3. 对 release APK 先用 Android SDK 的 `zipalign` 对齐，再用 `apksigner` 和既有 APK 签名密钥签名。用 `apksigner verify --print-certs` 核对生成的 APK 与上一份正式安装包的证书指纹，再验证覆盖安装。
4. 使用模拟器检查手机和 TV 设置、TV 遥控器按一次返回关闭浮层、19:00 接通和 00:00 断开时原集能从原进度恢复。首次云端红果验证使用 TV 模拟器。本轮交接保持实机断开。

## 启用红果接口自动发布

1. 在保存原密钥的电脑找 `interface-update.p12` 和对应的密码。旧流程的默认位置是 `.tools/interface-update.p12` 和 `.tools/interface-update-pass.txt`。预期的密钥条目别名是 `interface-update`，其公钥必须匹配 `app/src/main/assets/interface-updates/signing.cer`。
2. 在 GitHub 仓库的 **Settings → Secrets and variables → Actions** 添加 `INTERFACE_UPDATE_KEYSTORE_BASE64` 和 `INTERFACE_UPDATE_KEYSTORE_PASSWORD`。前者是 PKCS#12 文件的 Base64 内容，后者是密码。签名材料和订阅地址保存在各自的私密配置里。
3. 在 Actions 打开「红果接口自动更新」，手动选择 `main`，勾选 `publish_current`。成功时会提交新红果 DEX 模块、已签名清单和上游版本记录，保留清单中现有的小黑咪条目。若公钥校验失败，检查是否取到了接口签名用的密钥。 [工作流](https://github.com/bang919/bangzhu_tv/actions/workflows/hongguo-interface.yml)
4. 用已安装的 ABI 3 客户端验证下载、验签、重启及播放。若准备把交接分支合入 `main`，在正式发布其构建产出的热更新前，再用旧版 ABI 3 APK 验证兼容性。若宿主接口发生不兼容变化，先升级宿主 APK 及模块 ABI。 [接口发布说明](tools/interface-updates/README.md)

本轮交付为 Git 分支及本交接文档。正式签名 APK 与生产热更新的发布由持有签名材料的电脑接手。
