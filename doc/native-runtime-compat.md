# 原生执行器与容器兼容修复 / Native executor compatibility

本轮恢复 ARM64 手机与 x86_64 模拟器共用通用更新 APK 的路径。Android 原生界面与任务代码共用，proot、loader、Python、容器声明必须与设备原生 ABI 一致。MuMu 可能偏好 ARM 转译安装；通用包在模拟器上用 `adb install -r --abi x86_64 <apk>` 明确选择原生 ABI。普通安装器的 ABI 选择仍须实测。

This change restores one universal update APK for ARM64 phones and x86_64 emulators. UI and task code are shared; proot, loader, Python and rootfs declarations must match the native device ABI. MuMu may prefer ARM translation; explicit ABI installation selects its native executors. Ordinary installer selection still needs device testing.

## Changes / 修改

- RuntimeArch reads actual ELF headers and resolves guest-absolute Python links beneath rootfs. Startup and provisioning stop on mismatches and retain data.
- Updates require a matching artifact with explicit supportedAbis. Ambiguous legacy flat links are rejected.
- CI builds a universal lightweight update, retains the ARM64 full APK, builds both rootfs architectures on native runners, and verifies packaged ELF architectures. No workflow was pushed or dispatched.
- Four locales include mismatch diagnostics. Existing log export fixes are included in the rebuilt shell.

## Local validation / 本地验证

```powershell
python app/scripts/verify_runtime_arch.py
python app/scripts/check_i18n_strings.py
cd app
.\gradlew.bat compileDebugKotlin -x verifyBundledAzurPilotRuntime
```

The standalone JVM regression script executes the production architecture guard and update-selection function with minimal Android/JSON adapters. It covers matching ARM64/x86_64, mixed executors, conflicting manifest, corrupt loader, missing Python, missing update ABI, conflicting supportedAbis and ambiguous legacy updates. It requires Java and the local Gradle 9.4.1 distribution; it does not run the orphaned Android unit-test suite.

APK validation: `python app/scripts/check_apk_runtime_arch.py <apk> --abis arm64-v8a x86_64`.

## Recovery / 恢复

Baseline: b28db5c396070a70e527c5e8ae7e4c68035a858b, clean main, porcelain count 0.
Recovery ref: backup/oas-android-native-compat-20261127_161930-codex.
Backup directory: G:\OAS-OYM\backups\oas-android-native-compat-20261127_161930-codex.
Installed APK SHA256: 0a25006d3e1c15dffa064397bed9ea7a7dde77c2de3d86e6311ee05c4c4c271a.
App data archive: app-data-before.tar (1699705344 bytes, 37421 entries), SHA256 6303d231fcc270ad49c8102e7672b7c3770e71121edb0533a4c0c32ea2c82d5a.
Original oas1.json SHA256: b18c21b83bbbf438f567b39ca263a118b61b53dec787972687f2a9f9840ba79b.
Original files and external logs are preserved in the backup directory. The old installed APK could not start OAS; rolling back restores that baseline, not a proven healthy service.

## Known limits / 未完成项

ARM64 physical-device startup and remote CI builds require separate validation; no phone installation or network publication is authorized. Device runtime outcomes are recorded separately after installation. Python login fixes are outside this change.
