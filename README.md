一个为HyperOS 打造的原生风格模式与自动化工具。

> [!IMPORTANT]
> **系统要求**：Android 17（API 37）及以上，且为 **Xiaomi HyperOS 4**。
> 本版本仅支持 OS4；OS3（Android 16 及以下）设备无法安装，模块也不会在旧系统上加载。

## 核心特性

### 1. 系统级集成，极致稳定
HyperModes 的核心逻辑运行在 `system_server` 进程中。App 本身仅作为一个配置编辑器，这意味着：
- **原生体验**：模式切换响应迅速，无任何第三方后台服务常驻。
- **后台执行**：启用模块并重启后，系统中的模式和自动化引擎可以在应用进程被清理后继续运行。
- **超低功耗**：利用系统原生机制触发，不产生额外待机功耗。

### 2. 官方时钟深度接入
睡眠模式直接对接 HyperOS 官方“时钟”应用的就寝功能：
- **数据同步**：完美继承官方时钟的作息设置。
- **高稳定性**：利用系统内置的就寝触发机制，彻底解决第三方应用定时不准或被杀的问题。
- **无缝衔接**：支持官方闹钟响铃触发及手动关闭反馈。

### 3. 原生交互与高级功能
- **原生界面**：完全遵循 HyperOS / Miuix 设计语言，提供沉浸式的操作体验。
- **通知过滤**：支持自定义各个模式下的通知免打扰级别，精准控制重要信息的触达。
- **应用暂停**：进入特定模式后可自动暂停（置灰）选定应用，帮助您保持专注。
- **自定义状态栏图标**：
    - **语义映射**：为每个模式提供独特的单色矢量图标，完美适配系统状态栏。
    - **系统集成**：已在系统设置的“图标显示自定义”中集成“模式”开关，支持原生隐藏/显示控制。

## 安装与使用

HyperModes 4.0.1 起从 [LSPosed 模块仓库](https://github.com/Xposed-Modules-Repo/io.github.ericfl1998.hypermodes/releases) 发布。模块包名为 `io.github.ericfl1998.hypermodes`。从旧包迁移时，先备份需要保留的数据，在旧版关闭正在运行的模式并停用旧模块，再在 LSPosed 中启用新版和重新勾选作用域。

1. 安装 APK。
2. 在 LSPosed 中激活模块。
3. 重启系统以使 Hook 生效。
4. 打开设置，模式开始创建您的个性化模式。

<img width="610" height="1328" alt="Screenshot_2026-07-24-13-50-22-841_com banana hypermodes" src="https://github.com/user-attachments/assets/538349ad-b802-4bc5-8709-09b9a5d5265c" />
<img width="610" height="1328" alt="Screenshot_2026-07-24-13-50-27-822_com banana hypermodes" src="https://github.com/user-attachments/assets/22c4f854-420d-45dd-9d30-2d892f1c2b06" />
<img width="610" height="1328" alt="Screenshot_2026-07-24-13-50-41-595_com banana hypermodes" src="https://github.com/user-attachments/assets/2fdc4da0-afe2-4288-b4b2-ce01e3bbb5e3" />
<img width="610" height="1328" alt="Screenshot_2026-07-27-08-27-35-836_com miui home" src="https://github.com/user-attachments/assets/b53623f4-ca6a-467f-824e-8e5bbf8c2d8b" />
<img width="610" height="1328" alt="Screenshot_2026-07-27-08-27-38-526_com miui home" src="https://github.com/user-attachments/assets/d40d7f11-b113-418f-801a-0e662acdf666" />


## Intent Catcher

仓库中的 `intent-catcher` 模块独立打包为 Intent Catcher APK。它可在 Root 设备上查看目标应用的系统日志事件，并通过 Android 文件选择器导出或合并可导入 HyperModes 的 JSON。两个 APK 在同一个 GitHub Release 中发布。
