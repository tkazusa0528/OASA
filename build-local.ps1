<#
.SYNOPSIS
    OAS-Android 本地二开一键编译与打包脚本 (Windows PowerShell)

.DESCRIPTION
    支持三种常用二开模式：
    1. .\build-local.ps1 -Mode Slim
       仅编译 Android 宿主壳（Kotlin + Jetpack Compose + C++ JNI/ADB 桥接），不打包 400MB rootfs，
       1~2 分钟即可出包，适合调试 UI、悬浮窗、无线调试配对、保活与桥接代码。
    2. .\build-local.ps1 -Mode Full
       编译并打包内置完整 rootfs.tar.xz 的独立安装包 dist\oas-android-arm64-v8a.apk。
       首次运行时会自动从 g:\OAS-OYM\oas-android-arm64-v8a.apk 提取基础 rootfs 缓存到 .tmp\oas-artifact\arm64-v8a。
    3. .\build-local.ps1 -Mode Full -SyncLocalOas
       将本地 g:\OAS-OYM\OnmyojiAutoScript 仓库中的 Python 改动同步更新进 rootfs.tar.xz 后打包完整 APK！
#>
param(
    [ValidateSet("Full", "Slim")]
    [string]$Mode = "Full",

    [ValidateSet("debug", "release")]
    [string]$Variant = "debug",

    [ValidateSet("arm64-v8a", "x86_64")]
    [string]$Abi = "arm64-v8a",

    [switch]$SyncLocalOas,

    [string]$LocalOasDir = "g:\OAS-OYM\OnmyojiAutoScript",

    [string]$SeedApk = "g:\OAS-OYM\oas-android-arm64-v8a.apk",

    [string]$InstallTo = ""
)

$ErrorActionPreference = "Stop"
$RepoRoot = Split-Path -Parent $MyInvocation.MyCommand.Path
$WorkspaceRoot = Split-Path -Parent $RepoRoot

# 1. 检查并配置 JAVA_HOME
if (-not $env:JAVA_HOME -or -not (Test-Path "$env:JAVA_HOME\bin\java.exe")) {
    $jdkCandidates = Get-ChildItem "C:\Program Files\Microsoft\jdk-*","C:\Program Files\Eclipse Adoptium\jdk-*","C:\Program Files\Java\jdk-*" -ErrorAction SilentlyContinue | Sort-Object Name -Descending
    if ($jdkCandidates) {
        $env:JAVA_HOME = $jdkCandidates[0].FullName
    } else {
        throw "未找到 JDK 17/21，请安装 JDK 或设置 JAVA_HOME。"
    }
}
Write-Host "[1/5] JAVA_HOME = $env:JAVA_HOME" -ForegroundColor Cyan

# 2. 准备独立 Android SDK 工具链（存放在 g:\OAS-OYM\.toolchains\android-sdk，绝不修改外部目录）
$SdkRoot = Join-Path $WorkspaceRoot ".toolchains\android-sdk"
if (-not (Test-Path "$SdkRoot\cmdline-tools\latest\bin\sdkmanager.bat")) {
    New-Item -ItemType Directory -Force -Path $SdkRoot | Out-Null
    $DonorSdk = "G:\OAS-Android\.toolchains\android-sdk"
    if (Test-Path "$DonorSdk\cmdline-tools\latest\bin\sdkmanager.bat") {
        Write-Host "[2/5] 正在初始化本地独立 Android SDK 缓存到 $SdkRoot ..." -ForegroundColor Cyan
        foreach ($sub in @("cmdline-tools", "platform-tools", "build-tools", "platforms", "licenses", "ndk")) {
            if ((Test-Path "$DonorSdk\$sub") -and -not (Test-Path "$SdkRoot\$sub")) {
                Copy-Item -Path "$DonorSdk\$sub" -Destination "$SdkRoot\$sub" -Recurse -Force
            }
        }
    } else {
        throw "未找到 Android SDK，请先将 Android cmdline-tools 解压至 $SdkRoot\cmdline-tools\latest"
    }
}

# 检查 CMake 3.22.1（JNI 编译所需）
if (-not (Test-Path "$SdkRoot\cmake\3.22.1\bin\cmake.exe")) {
    Write-Host "[2/5] 正在通过 sdkmanager 安装 cmake;3.22.1 ..." -ForegroundColor Cyan
    $env:ANDROID_HOME = $SdkRoot
    $env:ANDROID_SDK_ROOT = $SdkRoot
    "y`ny`ny`n" | & "$SdkRoot\cmdline-tools\latest\bin\sdkmanager.bat" --sdk_root="$SdkRoot" "cmake;3.22.1"
}

$env:ANDROID_HOME = $SdkRoot
$env:ANDROID_SDK_ROOT = $SdkRoot
$SdkEscaped = $SdkRoot.Replace('\', '/').Replace(':', '\:')
Set-Content -Path (Join-Path $RepoRoot "app\local.properties") -Value "sdk.dir=$SdkEscaped" -Encoding ASCII
Write-Host "[2/5] ANDROID_SDK_ROOT = $SdkRoot" -ForegroundColor Cyan

# 3. 准备离线机型目录资产
$CatalogOut = Join-Path $RepoRoot ".tmp\device-catalog\device-report\device-names.catalog"
if (-not (Test-Path $CatalogOut)) {
    New-Item -ItemType Directory -Force -Path (Split-Path -Parent $CatalogOut) | Out-Null
    if (Test-Path $SeedApk) {
        python -c "
import zipfile
from pathlib import Path
with zipfile.ZipFile(r'$SeedApk') as z:
    Path(r'$CatalogOut').write_bytes(z.read('assets/device-report/device-names.catalog'))
"
        Write-Host "[3/5] 已提取离线机型目录 device-names.catalog" -ForegroundColor Cyan
    } else {
        python (Join-Path $RepoRoot "app\scripts\build_device_catalog.py") --output $CatalogOut
    }
}

# 4. 准备 rootfs（Full 模式下）
$AssetRootfsDir = Join-Path $RepoRoot "app\app\src\main\assets\rootfs"
New-Item -ItemType Directory -Force -Path $AssetRootfsDir | Out-Null

if ($Mode -eq "Full") {
    $ArtifactDir = Join-Path $RepoRoot ".tmp\oas-artifact\$Abi"
    $CachedTar = Join-Path $ArtifactDir "rootfs.tar.xz"
    $CachedManifest = Join-Path $ArtifactDir "BUILD_MANIFEST"

    if (-not (Test-Path $CachedTar)) {
        if ($Abi -eq "arm64-v8a" -and (Test-Path $SeedApk)) {
            Write-Host "[4/5] 首次提取基础 rootfs.tar.xz 缓存到 $ArtifactDir ..." -ForegroundColor Cyan
            New-Item -ItemType Directory -Force -Path $ArtifactDir | Out-Null
            python -c "
import zipfile, shutil
from pathlib import Path
out = Path(r'$ArtifactDir')
with zipfile.ZipFile(r'$SeedApk') as z:
    with z.open('assets/rootfs/rootfs.tar.xz') as s, (out / 'rootfs.tar.xz').open('wb') as d:
        shutil.copyfileobj(s, d, 1024 * 1024)
    (out / 'BUILD_MANIFEST').write_bytes(z.read('assets/rootfs/BUILD_MANIFEST'))
"
        } else {
            throw "缺少 $CachedTar；请先运行 WSL/CI rootfs/build/build-oas.sh 生成该架构 rootfs。"
        }
    }

    if ($SyncLocalOas) {
        if (-not (Test-Path $LocalOasDir)) {
            throw "未找到本地 OAS 目录：$LocalOasDir"
        }
        Write-Host "[4/5] 正在将本地 $LocalOasDir 代码增量同步进 rootfs.tar.xz ..." -ForegroundColor Cyan
        python (Join-Path $RepoRoot "tools\sync_local_oas_to_rootfs.py") `
            --oas-dir $LocalOasDir `
            --repo-root $RepoRoot `
            --rootfs-xz $CachedTar `
            --manifest $CachedManifest
    }

    Copy-Item $CachedTar (Join-Path $AssetRootfsDir "rootfs.tar.xz") -Force
    Copy-Item $CachedManifest (Join-Path $AssetRootfsDir "BUILD_MANIFEST") -Force
} else {
    Remove-Item (Join-Path $AssetRootfsDir "rootfs.tar.xz") -ErrorAction SilentlyContinue
    Remove-Item (Join-Path $AssetRootfsDir "BUILD_MANIFEST") -ErrorAction SilentlyContinue
    Write-Host "[4/5] Slim 模式：跳过 400MB rootfs 打包，仅编译宿主 APK" -ForegroundColor Cyan
}

# 5. 执行 Gradle 编译
$CapVariant = $Variant.Substring(0,1).ToUpper() + $Variant.Substring(1)
$GradleTask = ":app:assemble$CapVariant"
$GradleArgs = @(
    $GradleTask,
    "-Pazurpilot.releaseAbi=$Abi",
    "--console=plain",
    "--stacktrace",
    "-Dorg.gradle.jvmargs=-Xmx4g -XX:MaxMetaspaceSize=1g"
)
if ($Mode -eq "Slim") {
    $GradleArgs += "-Pazurpilot.slimApk=true"
}
if ($Variant -eq "release" -and -not $env:KEYSTORE_PATH) {
    $env:KEYSTORE_PATH = Join-Path $RepoRoot "app\app\debug.keystore"
    $env:KEYSTORE_PASSWORD = "android"
    $env:KEY_ALIAS = "androiddebugkey"
    $env:KEY_PASSWORD = "android"
}

Write-Host "[5/5] 执行 Gradle 编译: $GradleTask ($Mode / $Abi) ..." -ForegroundColor Cyan
Push-Location (Join-Path $RepoRoot "app")
try {
    & .\gradlew.bat @GradleArgs
    if ($LASTEXITCODE -ne 0) { throw "Gradle 构建失败 (exit=$LASTEXITCODE)" }
} finally {
    Pop-Location
    Remove-Item (Join-Path $AssetRootfsDir "rootfs.tar.xz") -ErrorAction SilentlyContinue
    Remove-Item (Join-Path $AssetRootfsDir "BUILD_MANIFEST") -ErrorAction SilentlyContinue
}

$DistDir = Join-Path $RepoRoot "dist"
New-Item -ItemType Directory -Force -Path $DistDir | Out-Null
$BuiltApk = Get-ChildItem (Join-Path $RepoRoot "app\app\build\outputs\apk\$Variant\*.apk") | Select-Object -First 1
$Suffix = if ($Mode -eq "Slim") { "slim-$Abi-$Variant" } else { "$Abi-$Variant" }
$OutApk = Join-Path $DistDir "oas-android-$Suffix.apk"
Copy-Item $BuiltApk.FullName $OutApk -Force
$Hash = (Get-FileHash $OutApk -Algorithm SHA256).Hash

Write-Host "`n构建成功！" -ForegroundColor Green
Write-Host "产物路径: $OutApk"
Write-Host "文件大小: $([Math]::Round((Get-Item $OutApk).Length / 1MB, 2)) MB"
Write-Host "SHA-256 : $Hash"

if ($InstallTo) {
    $AdbExe = "$SdkRoot\platform-tools\adb.exe"
    if (-not (Test-Path $AdbExe)) { $AdbExe = "D:\Program Files\NetEase\MuMu\nx_main\adb.exe" }
    Write-Host "正在安装到设备 $InstallTo ..." -ForegroundColor Cyan
    & $AdbExe -s $InstallTo install -r $OutApk
}
