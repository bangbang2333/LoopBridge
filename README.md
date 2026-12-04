# 闭环助手（LoopBridge Android）

纯单机、零联网的 Android 动态血糖仪（CGM）通知读取与本机闭环桥接工具。

## 核心特性

- **彻底离线 / 零联网**：安装包从系统清单层面移除了 `INTERNET` 与 `ACCESS_NETWORK_STATE` 权限，所有数据仅保存在本机。
- **多品牌 CGM 通知读取**：仅监听用户主动选择的动态血糖仪应用通知，内置本地解析规则，不读取其他应用通知。
- **本机 AAPS 广播转发**：可将校验后的实时血糖定向广播至本机安装的 AndroidAPS（`info.nightscout.androidaps`）。
- **血糖提醒与可视化**：支持高低血糖报警、自定义录音提醒、断联提醒、悬浮窗、桌面小组件、历史趋势与统计报告。
- **写入系统日历**：支持将最新血糖写入系统日历（兼容纯本机日历与系统同步日历，自动避开生日/节假日等特殊日历）。
- **本机扩展工具**：支持本地检查单导入与离线中文 OCR 识别（ML Kit 离线模型）、本地耗材库存管理。

## 构建说明

环境要求：JDK 17+（推荐 JDK 21）与 Android SDK（`compileSdk 36`，`minSdk 24`，`targetSdk 35`）。

```bash
# 编译 Debug 包（使用默认调试签名，开箱即编）
./gradlew :app:assembleDebug

# 编译 Release 包
./gradlew :app:assembleRelease

# 运行单元测试
./gradlew :app:testDebugUnitTest
```

如需为 Release 包配置自定义签名，可在项目根目录创建 `signing.properties`（已被 `.gitignore` 忽略），或设置环境变量 `RELEASE_STORE_FILE`、`RELEASE_STORE_PASSWORD`、`RELEASE_KEY_ALIAS`、`RELEASE_KEY_PASSWORD`：

```properties
storeFile=/path/to/your.keystore
storePassword=your_store_password
keyAlias=your_key_alias
keyPassword=your_key_password
```

## 隐私与安全声明

- 本软件无任何服务器通信、统计上报、广告或第三方追踪代码。
- 所有血糖历史、提醒设置、检查单图片与耗材记录均仅存储在设备本地。

## 免责声明

- **非医疗器械声明**：本软件仅供个人学习与辅助记录参考，**不属于医疗器械，不能替代专业医疗建议、诊断或治疗**。如将其用于本机闭环系统（如 AndroidAPS）的数据桥接，请务必充分核对读数准确性与系统权限状态，使用风险由使用者自行承担。
- **第三方品牌与图标声明**：仓库及应用内涉及的各动态血糖仪（CGM）及其他第三方软件的名称、商标、应用图标和通知示意图，其所有权均归各自原权利方所有。上述素材仅用于兼容性展示与使用指引，本项目与任何动态血糖仪厂商或第三方应用均无官方合作、关联或授权关系。

## 开源协议

本项目基于 **GNU General Public License v3.0 (GPL-3.0-or-later)** 开源，完整协议正文见 [LICENSE](LICENSE)。

关于本项目中用于离线检查单识别的 Google ML Kit 中文文字识别组件，已依据 GPL-3.0 第 7 条附加链接例外条款，详见 [LICENSE-EXCEPTIONS.md](LICENSE-EXCEPTIONS.md)。
