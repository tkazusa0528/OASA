# OAS-Android 二开工程说明

本仓库为 **OAS Android 一体化客户端（`com.oas.oas`）** 的完整可维护二开源码工程，与同级目录的 `OnmyojiAutoScript`（Python 核心，`self` 分支）和 `OASX-self`（Flutter Web 控制台）配套组成完整技术栈。

## 1. 工作区目录结构 (`g:\OAS-OYM`)

| 目录 | 作用 |
| --- | --- |
| `g:\OAS-OYM\OAS-Android` | **Android 宿主工程 + 容器构建脚本 + GitHub Actions 工作流**（Kotlin / Compose / C++ JNI / 内嵌无线 ADB / PRoot 守护） |
| `g:\OAS-OYM\OnmyojiAutoScript` | **OAS Python 脚本核心**（当前在 `self` 分支，含 `module/device/method/oasaos.py`、`module/server/android_router.py`、`hot_update.py`） |
| `g:\OAS-OYM\OASX-self` | **网页控制台前端源码**（打包产物 `oasx-web.zip` 对应容器内 `/opt/oas/module/server/web/gui`） |

## 2. 常用二开定位速查

- **无线调试配对与内嵌 ADB**：`app/adb-runtime/src/main/kotlin/com/oas/adb/`（`AdbMdns.kt`、`AdbPairingClient.kt`）及 `app/app/src/main/kotlin/com/oas/ghio/privileged/`（`AdbActivationPage.kt`、`EmbeddedAdbManager.kt`）
- **特权桥与虚拟屏截图/触控**：`app/app/src/main/kotlin/com/oas/ghio/remote/` 与 `app/app/src/main/native/`（监听 `127.0.0.1:22301` 及抽象套接字 `com.oas.ghio.frames.v1`）
- **PRoot 容器生命周期与环境变量**：`app/app/src/main/kotlin/com/oas/ghio/proot/ProotHost.kt` 与 `rootfs/overlays/android_host.py`
- **原生 OAS 调度控制台与任务参数编辑**：`app/app/src/main/kotlin/com/oas/ghio/oas/`（`OasApiClient.kt`、`OasConsoleRepository.kt`、`WebConsoleUpdater.kt`）与 `app/app/src/main/kotlin/com/oas/ghio/ui/oas/`
- **默认更新/热更仓库地址**：
  - APK / Runtime 更新源：`app/app/src/main/kotlin/com/oas/ghio/update/ReleaseUrls.kt`
  - 容器内 Git 热更默认源：`rootfs/seeds/deploy-oas.yaml`（亦可在 App 内「设置 -> Runtime」直接修改并保存）

## 3. 本地一键编译打包 (`build-local.ps1`)

在 PowerShell 中进入 `g:\OAS-OYM\OAS-Android`：

```powershell
# ① 快速编译宿主轻量包（仅编译 Android 壳 + JNI，跳过 400MB rootfs，约 1~2 分钟，适合改无线配对/UI/桥接）
.\build-local.ps1 -Mode Slim -Variant debug

# ② 编译包含完整 rootfs 的独立安装包（自动提取/复用 .tmp\oas-artifact\arm64-v8a 缓存）
.\build-local.ps1 -Mode Full -Variant debug

# ③ 修改了 g:\OAS-OYM\OnmyojiAutoScript 里的 Python 代码后，一键同步进 rootfs 并打出完整新 APK
.\build-local.ps1 -Mode Full -Variant release -SyncLocalOas

# ④ 编译完成后直接通过 adb 覆盖安装到指定设备/模拟器
.\build-local.ps1 -Mode Full -Variant debug -InstallTo 127.0.0.1:16512
```

编译产物输出至 `g:\OAS-OYM\OAS-Android\dist\`。

## 4. GitHub Actions 云端完整构建工作流

仓库内置 `.github/workflows/oas-android.yml`：
- 推送到你自己的 GitHub 仓库后，在 **Actions -> OAS for Android Build & Release -> Run workflow** 即可全自动从零构建 Ubuntu ARM64 `rootfs.tar.xz`、编译签名 `oas-android-arm64-v8a.apk` 并发布到该仓库的 `oas-android-latest` Release。
- 若未配置自定义签名 Secret（`OAS_ANDROID_KEYSTORE_BASE64` 等），工作流会自动回退使用仓库内固定签名 `app/app/debug.keystore`，无需任何额外配置即可直接跑通发布。
