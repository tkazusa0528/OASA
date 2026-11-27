# OAS Android

A native Android host for OnmyojiAutoScript on phones and emulators. It provides task configuration, scheduling, logs, statistics and virtual-screen preview; Python tasks run in an on-device Ubuntu/proot environment.

[简体中文](README.md) · [日本語](README_ja.md) · [繁體中文](README_zh-TW.md)

## Start here

- [Project contract](doc/project-contract.md): ownership, sources of truth and validation limits.
- [Architecture and installation](doc/multi-arch.md): one universal update APK, matching native executors and rootfs.
- [Build and release](doc/release-channel.md): commands, signing, manifests and recovery records.
- [Technical documentation](doc/README.md) · [Current handoff](handoff/latest.md).

## Install and update

Artifacts are distributed through [this repository's Releases](https://github.com/tkazusa0528/OASA/releases/tag/oas-android-latest). Inspect actual remote attachments for availability; local builds/tests do not prove publication.

- ARM64 phones use the matching full APK for first installation.
- Existing deployments use the universal lightweight update and retain config/rootfs.
- MuMu may prefer ARM translation. Back up data and compare certificates, then explicitly select its native ABI as documented. Do not uninstall user data.
- Local test certificates may differ from official CI signing; do not cross-install without verification.

## Local development

```powershell
.\build-local.ps1 -CheckOnly
.\build-local.ps1 -Mode Slim -Abi universal -Variant release -Signing Debug
```

Default invocation builds only: no installation, restart or publication. Use `Get-Help .\build-local.ps1 -Detailed` for prerequisites and parameters. Python task source belongs to the separate `OnmyojiAutoScript` repository (`self` branch).

The [local 1.3.294 verification record](doc/native-runtime-validation-20261127.md) covers only its listed MuMu flows; phones, CI and other tasks require separate validation.

## Attribution and licenses

The host inherits AzurPilot for Android infrastructure and runs OnmyojiAutoScript. Preserve upstream attribution, compatibility identifiers and licenses: [LICENSE](LICENSE), [AzurPilot](LICENSE-AzurPilot), [ALAS/AOS](LICENSE-ALAS-AOS), [MaaFwApp](LICENSE-MaaFwApp). See [historical records](doc/history/README.md).
