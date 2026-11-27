# 多架构与安装 / Architecture and installation

## 中文

| 设备原生 ABI | rootfs | 本地/CI 容器构建宿主 |
|---|---|---|
| arm64-v8a | arm64 | 原生 aarch64 Linux |
| x86_64 | amd64 | 原生 x86_64 Linux |

PRoot 不做指令翻译。设备原生 ABI、libproot.so、libproot-loader.so、Python ELF 与 BUILD_MANIFEST.rootfs_arch 必须一致。RuntimeArch 在启动和已有容器的部署检查中拦截混装；保留数据，不把混装容器当成缺失而覆盖。

### 同一应用的产物

- 通用轻量更新 APK：两种原生执行器，不含 rootfs。
- ARM64 完整首装 APK：ARM64 执行器及同架构容器。
- 环境包：两种 rootfs 分别构建；用户配置和热层源码不靠覆盖 APK 更新。

当前 CI 文件见 `.github/workflows/oas-android.yml`。rootfs job 使用双原生 runner；本地修改不证明远端构建已通过。精确产物名和清单见 [发布通道](release-channel.md)。

### MuMu 的实际限制

普通安装可能优先选择 ARM 转译，即使通用 APK 也包含 x86_64。先备份并核对签名，在获批安装范围内使用同一通用包：

```powershell
adb -s <serial> install -r --abi x86_64 <universal.apk>
adb -s <serial> shell dumpsys package com.oas.oas
```

核对 primaryCpuAbi、实际执行器和原入口启动结果。不要通过卸载清数据处理架构不一致，也不要用旧专用 APK 冒充当前版本。ARM64 手机使用其原生执行器，不需要上述模拟器参数。

本轮未验证 32 位架构。增加架构必须同时完成原生库、Python 依赖、rootfs、构建校验和实际设备验证，不能只增加 ABI 字符串。

## English

ARM64 devices require arm64 rootfs built on native aarch64 Linux; x86_64 devices require amd64 rootfs built on native x86_64 Linux. PRoot does not translate instructions. Device ABI, proot, loader, Python ELF and manifest must agree. RuntimeArch blocks mixed installations without overwriting existing data.

One universal lightweight update contains both executors and no rootfs. The ARM64 full installer bundles matching executors/rootfs; containers are built separately for each architecture. The current workflow uses two native runners, but local workflow edits do not prove remote CI success. See [release-channel.md](release-channel.md) for artifact names.

MuMu may prefer ARM translation even for universal APKs. Back up data and verify certificates before authorized installation; select x86_64 explicitly with the command above, inspect primaryCpuAbi and validate the original entry. Do not uninstall user data or substitute an outdated dedicated APK. Native ARM64 phones do not need the emulator ABI argument.

32-bit architectures are not validated. Adding one requires native executors, Python dependencies, rootfs, packaging checks and actual device tests, not just a new ABI string.
