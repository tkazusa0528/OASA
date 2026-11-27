# 构建与发布通道 / Build and release channel

## 中文

以 [项目约定](project-contract.md) 区分本地源码、构建产物、已安装应用和远端发布。当前宿主工作流为 `.github/workflows/oas-android.yml`，固定发布标签为 `oas-android-latest`；旧 azurpilot-android-latest/CNB 资料属于继承背景，不作为当前发布指令。

| CI 产物 | 内容 |
|---|---|
| `oas-android-update.apk` | ARM64+x86_64 通用轻量宿主更新 |
| `oas-android-arm64-v8a.apk` | ARM64 完整首装包 |
| `rootfs-arm64-v8a.tar.xz` / `rootfs-x86_64.tar.xz` | 对应架构环境 |
| `latest.json` | 版本与附件校验信息 |

清单中 updateApks 按 ABI 索引；两个键可以指向同一个通用 APK，附件必须含 supportedAbis、url、sha256、size。fullApks 描述完整首装包；runtimes 按 ABI 描述 version、url、sha256、size。AppUpdateManager 拒绝没有匹配 ABI 或缺少显式支持声明的附件，不回退到不明架构的旧 apkUrl。

版本名和版本码规则以 `app/build-logic/convention/src/main/kotlin/com/oas/ghio/gradle/GitVersion.kt` 为准。APK 版本与 Python/rootfs 版本分别记录，不能用版本名称代替提交或哈希。

### 本地入口

```powershell
.\build-local.ps1 -CheckOnly
.\build-local.ps1 -Mode Slim -Abi universal -Variant release -Signing Debug
.\build-local.ps1 -Mode Full -Abi arm64-v8a -Variant release -Signing Configured
```

默认只构建。Debug 是明确的本地测试签名选择，不等同正式 CI 证书。Configured 要求四个 KEYSTORE 环境变量齐全；不打印密码。先核对签名才允许保留数据覆盖安装。完整包要求同架构容器缓存；缺失时预检失败，不从其他仓库静默复制依赖。

本地构建保存受影响文件的备份并恢复临时 assets 状态，产物及 JSON 构建记录写入新的时间戳目录。记录关联源码 HEAD、工作区状态、参数、版本、包名、支持 ABI、证书摘要和 SHA-256。

### CI 与发布审批

slim 构建通用宿主；full 另构建双原生容器及 ARM64 完整包。真实 ELF 在打包后校验。清单生成和附件路径可以本地验证；只有获批后才推送或运行远端流程。远端工作流目前会按其触发条件发布，推送前必须审查影响，不能把推送当成只上传源码。

每次安装或发布记录 Source commit、Release commit、Runtime APK SHA256、Installed APK SHA256、Verified original entry，并列出未验证项。保留旧入口、配置、账户数据、日志和恢复引用；回滚核对原入口实际加载结果。

## English

The [project contract](project-contract.md) separates source, build artifacts, installed apps and remote releases. The current workflow is oas-android.yml and release tag is oas-android-latest; inherited AzurPilot/CNB instructions are not current publication commands.

CI produces universal oas-android-update.apk, ARM64 full oas-android-arm64-v8a.apk, two rootfs archives and latest.json. updateApks is indexed by ABI; both entries may reference the same universal APK. Each artifact declares supportedAbis, URL, SHA-256 and size. fullApks describes full installers; runtimes carries each ABI's version/archive metadata. Ambiguous old flat APK links are rejected.

Version rules live in GitVersion.kt. Host, Python and rootfs versions are separate; record commits and checksums. The local commands above preflight and build without installation by default. Debug signing is explicit local testing, not the CI certificate. Configured signing requires all four KEYSTORE environment variables and never logs passwords. Full builds require matching cached rootfs; missing prerequisites fail without silently copying another repository's tooling.

Local builds back up affected files, restore temporary assets, and save artifacts plus a JSON provenance record in a new timestamped directory. Record source HEAD/worktree state, parameters, version, application ID, ABIs, certificate digest and SHA-256.

Slim CI builds the universal host; full CI also builds two native containers and the ARM64 installer, validating actual ELF files. Local manifest checks are not remote CI passes. Pushes and remote runs require separate approval; inspect automatic publication triggers before pushing. Record Source commit, Release commit, Runtime/Installed APK SHA256 and Verified original entry, with validation limits. Preserve user data and recovery points and verify the original entry after rollback.
