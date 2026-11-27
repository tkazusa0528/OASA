# OAS Android

在 Android 手機與模擬器上執行 OnmyojiAutoScript 的原生宿主。提供任務設定、排程、日誌、統計與虛擬螢幕預覽；Python 任務在裝置內的 Ubuntu/proot 環境執行。

[简体中文](README.md) · [English](README_en.md) · [日本語](README_ja.md)

## 從這裡開始

- [專案約定](doc/project-contract.md)：儲存庫職責、事實來源與驗證範圍。
- [安裝與架構](doc/multi-arch.md)：手機與模擬器共用更新 APK，原生執行器與容器必須相符。
- [建置與發布](doc/release-channel.md)：本機命令、簽章、清單與復原記錄。
- [技術文件](doc/README.md) · [目前交接](handoff/latest.md)。

## 安裝與更新

發布產物由 [本儲存庫 Releases](https://github.com/tkazusa0528/OASA/releases/tag/oas-android-latest) 分發，可用版本以實際遠端附件為準。本機建置或實測不表示已發布。

- ARM64 手機初次安裝使用相同架構的完整版 APK。
- 既有環境使用通用輕量更新 APK，保留設定與容器。
- MuMu 可能優先選用 ARM 轉譯；先備份並核對簽章，再依架構文件明確選擇原生 ABI，不解除安裝清除資料。
- 本機測試簽章可能與正式 CI 不同，未核對前不要交叉覆蓋。

## 本機開發

```powershell
.\build-local.ps1 -CheckOnly
.\build-local.ps1 -Mode Slim -Abi universal -Variant release -Signing Debug
```

預設僅建置，不安裝、不重新啟動、不發布。參數與相依項目以 `Get-Help .\build-local.ps1 -Detailed` 為準。Python 任務原始碼由獨立 `OnmyojiAutoScript` 儲存庫（`self` 分支）管理。

[本機 1.3.294 實測記錄](doc/native-runtime-validation-20261127.md) 僅涵蓋所列 MuMu 流程。實機、CI 與其他任務仍需分別驗證。

## 來源與授權

宿主繼承 AzurPilot for Android 基礎設施，執行 OnmyojiAutoScript；保留上游署名、相容識別子與授權文件。參見 [LICENSE](LICENSE)、[AzurPilot](LICENSE-AzurPilot)、[ALAS/AOS](LICENSE-ALAS-AOS)、[MaaFwApp](LICENSE-MaaFwApp) 與 [歷史索引](doc/history/README.md)。
