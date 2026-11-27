# OAS Android 当前交接 / Current handoff

## 中文

先读 [项目约定](../doc/project-contract.md)，重新核对分支、HEAD 和用户改动。

- 宿主 main，Python 独立 oas-runtime；OASX-self 仅作参考。
- [本地 1.3.294 实测](../doc/native-runtime-validation-20261127.md) 覆盖 MuMu 的服务、寮突、日常与导出，不证明手机或远端发布。
- 当前轮次整理文档和构建入口；新构建不自动安装，不更改 Python、重启设备或推送。
- 待验证：ARM64 真机、远端 CI、完整双架构环境；已知问题：登录返回值、选服等待、部分庭院皮肤识别和非 Ready 首页文案。
- [旧交接原文](../doc/history/azurpilot-handoff-20261107.md) 已保留为历史，不继续执行旧待办。

## English

Read the [project contract](../doc/project-contract.md) and recheck Git/user state. The host uses main; Python uses a separate oas-runtime checkout; OASX-self is a reference. Local 1.3.294 MuMu evidence does not prove phone or remote release success.

This round updates documentation and build entry points without Python edits, automatic installation, device restart or push. Physical ARM64 devices, remote CI and full dual-native rootfs builds remain unverified. Login return handling, server-selection waits, courtyard skins and non-ready home wording remain known work. The previous handoff is preserved as history, not resumed.
