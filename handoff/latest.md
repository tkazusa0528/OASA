# OAS Android 当前交接 / Current handoff

## 中文

先读 [项目约定](../doc/project-contract.md)，重新核对分支、HEAD 和用户改动。

- 采用三仓解耦架构：宿主 `tkazusa0528/OASA@main`、脚本 `tkazusa0528/OnmyojiAutoScript@self`（`master`/`dev` 同步上游）、前端 `tkazusa0528/OASX-self@self`（滚动发布 `oasx-web-latest`）。
- [本地 1.3.294 实测](../doc/native-runtime-validation-20261127.md) 覆盖 MuMu 的服务、寮突、日常与导出，不证明手机或远端发布。
- 当前轮次整理文档和构建入口；新构建不自动安装，不更改 Python、重启设备或推送。
- 待验证：ARM64 真机、远端 CI、完整双架构环境；已知问题：登录返回值、选服等待、部分庭院皮肤识别和非 Ready 首页文案。
- [旧交接原文](../doc/history/azurpilot-handoff-20261107.md) 已保留为历史，不继续执行旧待办。

## English

Read the [project contract](../doc/project-contract.md) and recheck Git/user state. Host (`tkazusa0528/OASA@main`), Python (`tkazusa0528/OnmyojiAutoScript@self`), and Web UI (`tkazusa0528/OASX-self@self`) live in three decoupled repositories. Local 1.3.294 MuMu evidence does not prove phone or remote release success.

This round updates documentation and build entry points without Python edits, automatic installation, device restart or push. Physical ARM64 devices, remote CI and full dual-native rootfs builds remain unverified. Login return handling, server-selection waits, courtyard skins and non-ready home wording remain known work. The previous handoff is preserved as history, not resumed.
