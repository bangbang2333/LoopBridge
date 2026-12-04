# 闭环助手（LoopBridge）

一款**纯本地、零联网**的 Android 动态血糖仪（CGM）辅助工具。  
它可以读取你手机上动态血糖仪官方 App 的常驻通知，把实时血糖展示在桌面小组件、悬浮窗和系统日历中，提供自定义高低血糖/断联提醒，并可将实时血糖转发给本机安装的 [AndroidAPS（AAPS）](https://github.com/nightscout/AndroidAPS)。

> 全程离线运行，不需要注册账号，不需要任何服务器，安装包不含网络权限，所有数据只留在你的手机里。

---

## 主要功能

- **多品牌动态血糖仪接入**  
  只需在应用内选择你正在使用的官方 CGM 软件并授予通知使用权，即可持续读取实时血糖与趋势箭头，无需额外硬件或中转服务器。
- **本机转发给 AndroidAPS**  
  开启广播开关后，实时血糖会直接发送给同一台手机上的 AndroidAPS，用于本机闭环参考。
- **实时查看与提醒**  
  - 首页血糖曲线、历史记录与多日统计报告（TIR / AGP 等）
  - 桌面小组件（2×2 / 4×2）与全局悬浮窗
  - 高低血糖报警、断联提醒、严重低血糖全屏强提醒，支持录制自定义提醒语音
- **写入系统日历**  
  可将最新血糖自动写入 Android 系统日历，方便在手表、锁屏或日历小组件中随时查看。
- **本地工具箱**  
  - **检查单相册**：导入本地化验单/检查单图片，支持离线中文文字识别（OCR）与分类查看
  - **耗材管家**：记录探头、管路、胰岛素等耗材库存与到期提醒

---

## 支持的动态血糖仪应用

| 品牌系列 | 支持的应用 |
| :--- | :--- |
| 硅基 | 硅基动感、硅基轻享、硅基动感健康 |
| 欧态 | 欧态健康、可孚欧态 |
| 微泰 | 微泰动态、微泰动泰、倍稳动态 |
| 鱼跃 | 鱼跃安耐糖 |
| 三诺 | 爱看健康 |
| 欧姆龙 | 欧姆龙动态 |
| 万孚 | 万孚动态 |

---

## 如何在 GitHub 上直接打包下载 APK（无需安装开发工具）

即使电脑上没有 Android Studio，也可以直接利用 GitHub Actions 在云端编译属于自己的安装包：

1. 点击本页面右上角的 **Fork**，把仓库复刻到你自己的 GitHub 账号下。
2. 打开你自己 Fork 后的仓库，点击顶部菜单的 **Actions**（如果提示启用 Workflows，点击绿色按钮启用）。
3. 在左侧选择 **Build APK**，点击右侧的 **Run workflow** 按钮开始云端打包（一般需要 2～3 分钟）。
4. 打包完成后，点进这条运行记录，在页面底部的 **Artifacts** 区域下载 `LoopBridge-release-APK`，解压后即可得到 `.apk` 安装到手机。

> **关于覆盖升级的小提示**：未配置签名时，每次云端打包会自动生成一个临时签名，因此以后重新打包时可能需要先卸载旧版再安装。如果你希望以后每次更新都能直接覆盖安装（保留历史血糖与设置），可以在你 Fork 仓库的 **Settings → Secrets and variables → Actions** 中添加以下 4 个 Secrets（使用你自己的 keystore）：
> - `RELEASE_STORE_BASE64`（将 `.jks` 文件做 Base64 编码后的文本）
> - `RELEASE_STORE_PASSWORD`
> - `RELEASE_KEY_ALIAS`
> - `RELEASE_KEY_PASSWORD`

---

## 本地编译（开发者）

环境要求：JDK 17+（推荐 JDK 21）与 Android SDK（`compileSdk 36`，`minSdk 24`，`targetSdk 35`）。

```bash
# 编译 Debug 包（开箱即编）
./gradlew :app:assembleDebug

# 编译 Release 包
./gradlew :app:assembleRelease

# 运行单元测试
./gradlew :app:testDebugUnitTest
```

如需在本地用自己的证书签名 Release 包，可在项目根目录新建 `signing.properties`（已被 `.gitignore` 忽略）：

```properties
storeFile=/path/to/your.keystore
storePassword=your_store_password
keyAlias=your_key_alias
keyPassword=your_key_password
```

---

## 隐私说明

- 应用不包含联网权限，无任何数据上传、统计埋点、广告或账号系统。
- 通知监听仅读取你主动选定的那一款动态血糖仪应用的通知，其他应用通知一律直接忽略。
- 所有血糖记录、报警设置、检查单图片与耗材数据均仅保存在设备本地。

## 免责声明

- **非医疗器械声明**：本软件仅供个人学习与辅助记录参考，**不属于医疗器械，不能替代专业医疗建议、诊断或治疗**。如将其用于本机闭环系统（如 AndroidAPS）的数据桥接，请务必核对读数准确性与系统权限状态，使用风险由使用者自行承担。
- **第三方品牌与图标声明**：仓库及应用内涉及的各动态血糖仪（CGM）及其他第三方软件的名称、商标、应用图标和通知示意图，其所有权均归各自原权利方所有。上述素材仅用于兼容性展示与使用指引，本项目与任何动态血糖仪厂商或第三方应用均无官方合作、关联或授权关系。

## 开源协议

本项目基于 **GNU General Public License v3.0 (GPL-3.0-or-later)** 开源，完整协议正文见 [LICENSE](LICENSE)。  
针对离线检查单识别所引入的 Google ML Kit 中文文字识别组件，已依据 GPL-3.0 第 7 条附加链接例外条款，详见 [LICENSE-EXCEPTIONS.md](LICENSE-EXCEPTIONS.md)。
