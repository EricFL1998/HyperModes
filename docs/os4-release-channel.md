# OS4 发布渠道策略

HyperModes 4.0.1 起使用 LSPosed 模块仓库 `Xposed-Modules-Repo/io.github.ericfl1998.hypermodes`。模块仓库标签采用 `[versionCode]-[versionName]`，例如 `21-4.0.1`，并附带签名 APK。新版的内置更新检查从该仓库读取。

下文说明旧包 `com.banana.hypermodes` 在源码仓库的发布规则。

## 背景

旧版本（2.x）内置的升级检测在 App 启动时请求：

    https://api.github.com/repos/EricFL1998/HyperModes/releases/latest

并把返回 tag 的语义版本与本地版本比较，判定更新则弹窗。判定逻辑：

    remote.split(".").mapNotNull { it.toIntOrNull() }

即 tag 按 "." 分段后**只保留纯数字段**，非数字段直接丢弃。

## 规则：正式发布，但 tag 第一段必须非数字（os4- 前缀）

旧版本解析 tag 时丢弃非数字段：

- "os4-3.0-beta1" -> 分段 ["os4-3", "0-beta1"] -> 全部非数字 -> 空数组
  -> 比较时每一位按 0 处理 -> 0 < 2 -> 永远判定"不是新版本"
- "3.0-os4" -> 分段 ["3", "0-os4"] -> 保留 [3] -> 3 > 2 -> **会被判定为更新**

因此：

1. OS4 版本必须是**正式 release**（不用 pre-release）。
2. tag 必须以 os4- 开头（第一段非纯数字），例如 os4-3.0-beta1、
   os4-3.0.1。
3. 严禁使用纯数字 tag（3.0、3.0.1 等）发布 OS4 版本，否则旧版 2.x
   用户会收到升级提示并可能装坏 OS3 设备。

推送 `os4-*` 标签后，Build OS4 release APKs 工作流会构建和测试 APK，并上传构建产物。发布用于升级的 APK 时请使用与已安装版本兼容的签名。CI 生成的调试 APK 使用临时调试签名。

发布 OS4 版本时，把 GitHub Release 的 `make_latest` 设为 `false`，保留发布前 `/releases/latest` 的指向。旧版更新器仍读取该端点，OS4 更新器从发布列表中筛选 `os4-` 版本。

    gh release create "$os4_tag" "$signed_apk" --latest=false

发布后核对 APK 资产，并确认 `/releases/latest` 的指向与发布前一致。
