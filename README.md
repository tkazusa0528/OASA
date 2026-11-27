# OAS Android

在 Android 手机与模拟器上运行 OnmyojiAutoScript 的原生宿主。提供任务配置、调度、日志、统计和虚拟屏预览；Python 任务在设备内的 Ubuntu/proot 环境运行。

[English](README_en.md) · [日本語](README_ja.md) · [繁體中文](README_zh-TW.md)

## 从这里开始

- [项目约定](doc/project-contract.md)：仓库职责、当前事实来源和验证边界。
- [安装与架构](doc/multi-arch.md)：手机和模拟器共用通用更新包，原生执行器与容器必须匹配。
- [构建与发布](doc/release-channel.md)：本地命令、签名、清单和恢复记录。
- [技术文档](doc/README.md) · [当前交接](handoff/latest.md)。

## 安装和更新

发布产物由 [本仓库 Releases](https://github.com/tkazusa0528/OASA/releases/tag/oas-android-latest) 分发，实际可用版本以远端附件为准。本地构建或实测不代表已发布。

- ARM64 手机首次安装使用同架构完整包。
- 已有环境使用通用轻量更新 APK，保留配置和容器。
- MuMu 可能错误选择 ARM 转译；先备份并核对签名，再按架构文档明确选择模拟器原生 ABI，不卸载清数据。
- 本地测试签名与正式 CI 签名可能不同，不直接交叉覆盖。

## 本地开发

```powershell
.\build-local.ps1 -CheckOnly
.\build-local.ps1 -Mode Slim -Abi universal -Variant release -Signing Debug
```

默认只构建，不安装、不重启、不发布。参数和依赖以 `Get-Help .\build-local.ps1 -Detailed` 为准。任务源码在独立 `OnmyojiAutoScript` 仓库（`self` 分支）维护；本仓库不替代它。

[本地 1.3.294 实测记录](doc/native-runtime-validation-20261127.md) 仅覆盖所列 MuMu 流程。真机、CI、未覆盖任务仍需分别验证。

## 来源与许可证

宿主继承 AzurPilot for Android 基础设施，运行 OnmyojiAutoScript；保留上游署名、兼容标识与授权文件。参见 [LICENSE](LICENSE)、[AzurPilot 授权](LICENSE-AzurPilot)、[ALAS/AOS 授权](LICENSE-ALAS-AOS)、[MaaFwApp 授权](LICENSE-MaaFwApp)。历史材料见 [历史索引](doc/history/README.md)。
