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


## 第三方应用操作（v5.0）

HyperModes 5.0 新增第三方应用操作 SDK。第三方 App 在 APK 内声明操作目录并通过服务执行操作；HyperModes 读取目录、按参数类型生成表单，在用户授权后把操作保存到模式或自动化中执行并记录回执。

### 用户入口

- **模式 → 更多设置 → 应用操作**：添加、编辑、排序、移除该模式使用的第三方操作；列表摘要显示 `应用 · 操作`。
- **自动化 → 添加操作 → 第三方应用**：按 App 分组展示，可搜索应用名或操作名；配置参数后添加为步骤，支持放在条件分支和循环内。
- **模式 / 自动化列表右上角设置图标 → 第三方接入**：查看已发现 App、真实包名、签名、已授权操作、引用位置和最近结果，可撤销单个操作或整个 App 的授权。

首次使用会展示真实应用名称、图标、操作和签名身份，授权绑定 Android 用户、包名、签名证书和动作 ID，并涵盖同一动作的其他有效参数。「试运行」使用与正式执行相同的校验、授权和回执路径。

### 第三方 App 接入步骤

1. 引入 SDK AAR（本仓库 `:sdk` 模块，构建产物位于 `sdk/build/outputs/aar/sdk-release.aar`）：

   ```kotlin
   dependencies {
       implementation(files("libs/hypermodes-sdk.aar"))
   }
   ```

2. 在 Manifest 声明执行服务，使用 HyperModes 的签名级权限并提供目录元数据：

   ```xml
   <service
       android:name=".MyActionService"
       android:exported="true"
       android:permission="io.github.ericfl1998.hypermodes.permission.EXECUTE_SDK_ACTION">
       <intent-filter>
           <action android:name="io.github.ericfl1998.hypermodes.sdk.ACTION_PROVIDER" />
       </intent-filter>
       <meta-data
           android:name="io.github.ericfl1998.hypermodes.sdk.ACTION_CATALOG"
           android:resource="@xml/hypermodes_actions" />
   </service>
   ```

3. 在 `res/xml/hypermodes_actions.xml` 声明目录。文案必须引用本 App 的字符串资源，便于随系统语言切换：

   ```xml
   <catalog schemaVersion="1" protocolVersion="1" appLabel="@string/sdk_app_label">
       <action id="set_always_on_display" label="@string/sdk_action_aod"
           description="@string/sdk_action_desc"
           kind="setting" contractVersion="1">
           <param id="enabled" type="boolean" label="@string/sdk_param_enabled"
               trueLabel="@string/sdk_on" falseLabel="@string/sdk_off" />
       </action>
   </catalog>
   ```

   - `schemaVersion` 和 `protocolVersion` 当前均为 `1`。
   - 动作 `id` 使用小写字母开头的 `[a-z][a-z0-9_]{0,63}`，在同一 APK 内唯一。
   - `kind="setting"` 表示写入确定目标值、重复应用等效；`kind="command"` 表示触发一次行为。
   - `contractVersion` 从 `1` 开始；修改参数含义、类型或新增必填参数时递增，旧配置会提示重新确认。
   - `contexts` 可选，默认 `mode,automation`；也可限定为 `mode` 或 `automation`。
   - 参数类型支持 `boolean`、`enum`（必须声明至少一个 `option`）、`integer`（必填 `min`、`max`，`step` 默认 `1`，可带 `unit`）。可选的 `default` 必须通过同一套类型/范围校验。
   - 一个动作可以声明零个或多个参数，表单按 XML 顺序生成。

4. 继承 `HyperModesActionService`，为每个动作 ID 注册与目录 `contractVersion` 一致的处理器：

   ```kotlin
   class MyActionService : HyperModesActionService() {
       override fun registerActions(registry: ActionRegistry) {
           registry.register("set_always_on_display", 1) { params, deadlineMs ->
               val enabled = params.getBoolean("enabled")
                   ?: return@ActionHandler ActionResult(
                       ReceiptStatus.INVALID_ARGUMENT,
                       fieldId = "enabled",
                       message = "enabled is required"
                   )
               // 在提交副作用前检查 deadlineMs，完成实际写入后再返回 SUCCESS。
               MySettings.setAod(enabled)
               ActionResult(ReceiptStatus.SUCCESS)
           }
       }
   }
   ```

   `ActionParams` 提供 `getBoolean` / `getInt` / `getString`。SDK 会校验协议版本、目录、契约版本、参数和调用方身份，并保证一次请求只返回一个回执。

### 执行协议与回执

HyperModes 在应用进程内完成目录读取、授权、参数校验和签名核验，然后显式绑定服务，通过 AIDL（`IActionService`）先查询 `protocolVersion`，再提交 `ActionRequest`：

- `protocolVersion`：执行协议版本，当前为 `1`。
- `requestId`：每次逻辑执行生成的 UUID，循环内每次真实执行各自独立。
- `actionId`、`contractVersion`、`params`：动作与参数；可选参数未填写时不传该键，布尔 `false` 会明确传递。
- `deadlineElapsedRealtimeMs`：开机后的单调时钟截止时间，默认等待上限 10 秒（含连接时间）。App 应在提交副作用前检查截止时间。

服务通过 `IActionCallback` 返回 `ActionReceipt`，包含同一 `requestId`、`status`，以及可选的 `fieldId` 和 `message`：

| 状态 | 含义 |
| --- | --- |
| `SUCCESS` | 操作完成（写设置需等待实际写入完成） |
| `INVALID_ARGUMENT` | 参数缺失、类型错误、选项无效、超出范围或步长不符 |
| `UNSUPPORTED_ACTION` | 动作已移除或契约/协议版本不兼容 |
| `USER_ACTION_REQUIRED` | 需要用户在 App 内登录、授权或连接配件 |
| `FAILED` | 已进入处理器但执行失败 |

未授权、应用未安装、声明冲突、连接失败、到期前尚未发出等会记录为「未执行」；请求发出后超时、断连或进程退出会记录为「结果未知」，不会自动重试。

### 示例：Watch Sync

本机 Watch Sync 已按上述方式接入，通过目录暴露手表能力，并调用手表原生 Routines 动作处理器（`/routine/actionHandler/runAction`）执行：

- `set_always_on_display`（息屏显示）
- `set_raise_to_wake`（抬腕亮屏）
- `set_touch_wake`（触碰亮屏）
- `set_bezel_wake`（旋转表圈亮屏）
- `set_watch_dnd`（手表勿扰模式）
- `set_power_saving`（省电模式）

安装 Watch Sync 后打开「模式 → 更多设置 → 应用操作」或「自动化 → 添加操作 → 第三方应用」，即会发现「手表同步」及其操作。
