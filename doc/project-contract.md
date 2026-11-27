# 项目约定 / Project contract

## 中文

| 层 | 本机维护目录 | 远端与分支 | 职责 |
|---|---|---|---|
| Android 宿主 | `G:\OAS-OYM\v2\OASA` | `tkazusa0528/OASA` (`main`) | 原生界面、特权桥、proot 生命周期、构建和发布 |
| OAS 脚本仓 | `G:\OAS-OYM\v2\OnmyojiAutoScript` | `tkazusa0528/OnmyojiAutoScript` (`self` / `master` / `dev`) | Python 服务、调度、识别和任务；`master`/`dev` 跟进上游，`self` 热更 |
| OASX 前端仓 | `G:\OAS-OYM\v2\OASX-self` | `tkazusa0528/OASX-self` (`self`) | 发布 `oasx-web-latest`（`/gui/` 网页控制台）及客户端 |

宿主远端为 `https://github.com/tkazusa0528/OASA.git`。本机路径描述维护环境，构建脚本不应依赖固定盘符。每次任务重新核对分支、HEAD 和工作区。

OAS Android 提供原生控制台，以 Ubuntu rootfs/proot 执行 OAS Python。手机和模拟器共用源码和通用更新 APK；执行器、Python 和容器必须与原生设备架构一致。PRoot 不翻译 CPU 指令。见 [架构](architecture.md)、[多架构](multi-arch.md) 和 [发布通道](release-channel.md)。

宿主继承 AzurPilot for Android 基础设施。`AzurPilot*`、Gradle `azurpilot.*`、namespace `com.oas.ghio`、JNI/AIDL 与许可证保留兼容用途。应用 ID 是独立构建字段，当前为 `com.oas.oas`；不按旧名称批量重命名。

### 事实来源

| 内容 | 核对来源 |
|---|---|
| 源码和用户改动 | Git HEAD、暂存区、工作区 |
| SDK/JVM、版本规则 | `app/build-logic/`，版本算法见 `GitVersion.kt` |
| Python 默认版本 | `rootfs/build/build-oas.sh`；部署结果以 BUILD_MANIFEST 为准 |
| 本地构建入口 | `Get-Help .\build-local.ps1 -Detailed` 和 `-CheckOnly` |
| CI 计划 | `.github/workflows/oas-android.yml`，实际结果另看 CI 证据 |
| 产物内容 | APK 元数据、证书、ELF、容器清单和 SHA-256 |
| 实际运行版本 | 用户原入口加载的包、进程和任务日志 |
| 正式发布 | 实际远端清单及附件；不能从本地文件推断 |

### 变更和验收

先只读检查，再审批范围、验证与恢复；替换前留原样备份及哈希，独立改动验证后本地提交。安装、重启、推送和发布分别需要明确授权。保留配置、账户数据、历史引用和许可证。

[2026-11-27 实测记录](native-runtime-validation-20261127.md) 证明本地通用 1.3.294 在 MuMu 的有限流程，不代表手机或远端发布通过。已知登录返回值、选服等待、部分庭院皮肤识别仍需单独处理。其他继承技术资料在文档索引中标明待复核，不替代本约定。

## English

The main host checkout (`OASA`) owns native UI, privileged bridging, proot lifecycle and packaging. The separate `OnmyojiAutoScript` repository owns Python services, scheduling, recognition and tasks (`master`/`dev` track upstream; `self` serves Android hot updates). The separate `OASX-self` repository publishes the `oasx-web-latest` web bundle mounted at `/gui/`. The table above lists this machine's maintenance paths; tooling must not require fixed drive letters. Recheck Git state for every task.

The host remote is `https://github.com/tkazusa0528/OASA.git`. OAS Android provides a native console and runs OAS Python in Ubuntu through proot. Phones and emulators share source and a universal update APK; executors, Python and rootfs must match the native device ABI. PRoot does not translate instructions. Inherited names, JNI/AIDL and licenses remain compatibility contracts; application ID and source namespace are separate settings.

Use Git for source state; build-logic for SDK/JVM/version rules; build-oas.sh and deployed BUILD_MANIFEST for Python; local build help/preflight for parameters; the workflow for planned CI; APK metadata, certificates, ELF and hashes for artifacts; and the original entry and logs for installed behavior. Local files do not prove publication.

Inspect first, approve scope/validation/recovery, retain exact backups and hashes, validate independent changes and commit locally. Installation, restart, push and publication require explicit authorization. Preserve user data, references and licenses. The linked 2026-11-27 record covers local MuMu testing, not physical ARM64 devices or remote releases. Known Python login, server-selection waits and courtyard skins remain separate work. Inherited documents marked pending review do not supersede this contract.
