# AGENTS.md — OAS Android

## What this repo is

An Android host (Kotlin / Jetpack Compose) for OAS Python, inherited from AzurPilot for Android.
Read [the project contract](doc/project-contract.md) before architecture, build, installation,
update or release work. It defines current ownership, evidence and validation boundaries.
Application ID: `com.oas.oas`; source namespace/JNI/AIDL identifiers retain `com.oas.ghio`.
Preserve inherited licenses and compatibility identifiers.

## Approval and recovery

- Questions and inspection requests are read-only. Present affected files, validation and recovery
  before changes; installation, restart and publication must be explicitly included in approval.
- Recheck branch, full HEAD, index and worktree after approval. Preserve user changes, create and
  verify a local recovery reference, and retain exact copies and SHA-256 for replaced files.
- Validate independent changes, review staging, and commit locally using the acting agent's
  identity and `Agent:` trailer. Report commits and recovery points. Push only with explicit approval.

## Repository layout

| Path | Purpose |
|---|---|
| `app/` | Gradle root for the Android project (AGP 9 + KGP 2.3, Kotlin DSL) |
| `app/app/` | Main `:app` module — all Kotlin/Compose UI, services, and native bridge code |
| `app/build-logic/` | Convention plugins (`azurpilot.android.*`); SDK/JVM baselines live in `AndroidCommon.kt` |
| `app/annotation-api/`, `app/ksp-processor/` | `@PrefSchema` / `@PrefKey` KSP code-gen for DataStore preferences |
| `app/hidden-api/` | Kotlin compile-only stubs for hidden Android framework APIs |
| `app/app/src/main/native/` | C++17 NDK bridge library (capture, input injection, frame buffer) |
| `app/app/src/main/prootLibs/` | Committed ARM64 and x86_64 native executors shipped as `jniLibs` |
| `rootfs/` | CI build scripts (`build/`), Python overlay shims (`overlays/`), seed configs (`seeds/`), and tests for the Ubuntu rootfs |
| `doc/` | Bilingual (zh-CN + en) Google-style technical documentation |
| `docs/` | Screenshots used in READMEs |
| `tools/` | Developer utilities (e.g. `watch-android-logs.ps1`) |
| `spike/` | Proof-of-concept experiments (outputs not committed) |
| `handoff/` | Session handoff notes; only `latest.md` is tracked |

### Key source packages (`app/app/…/com/oas/ghio/`)

`auth` · `bridge` · `config` · `constant` · `di` · `domain` · `i18n` ·
`keepalive` · `log` · `overlay` · `privileged` · `proot` · `provision` ·
`remote` · `root` · `service` · `settings` · `theme` · `third` · `ui` ·
`update` · `util` · `widget`

## Build & verify

```powershell
# From repository root: read-only build preflight and universal local-test APK:
.\build-local.ps1 -CheckOnly
.\build-local.ps1 -Mode Slim -Abi universal -Variant release -Signing Debug

# i18n consistency check (values/ zh-CN base vs values-en/):
python app/scripts/check_i18n_strings.py

# Kotlin check without the absent bundled-rootfs gate or orphaned unit tests:
Push-Location app
try { .\gradlew.bat compileDebugKotlin -x verifyBundledAzurPilotRuntime }
finally { Pop-Location }
```

**Do not run `:app:testDebugUnitTest`** — the test source set has orphaned tests
that fail to compile. Use `compileDebugKotlin` to validate Kotlin changes.
Run `python tools/test_local_build.py` for build transaction changes and
`python app/scripts/verify_runtime_arch.py` for architecture/update-selection changes.
Check actual APKs with `app/scripts/check_apk_runtime_arch.py` and save provenance with
`app/scripts/record_apk_artifact.py`. A build does not authorize installation or publication.

## Architecture essentials

The active OAS control path is described in [architecture.md](doc/architecture.md):

1. **App shell** (Kotlin/Compose process) — UI, settings, privileged services
   (Shizuku or root via `app_process`), virtual display management, and the
   native bridge for screen capture and input injection.
2. **PRoot runtime** — OAS Python with native task/config/statistics routes, log SSE,
   embedded `/gui/` and the thin `/android/*` process-control API. The deployed manifest
   determines Python and ABI versions; build defaults live in `rootfs/build/build-oas.sh`.

Key subsystems:
- **RootfsProvisioner** (`provision/`) — first-time deploy & upgrade of the runtime
- **ProotHost** (`proot/`) — spawns and supervises the PRoot session; stdin-pipe keepalive
- **OasConsoleRepository / OasApiClient** (`oas/`) — native OAS console data and log SSE
- **Privileged service** (`privileged/`, `remote/`) — virtual display + bridge; runs in a separate process
- **KeepAlive** (`keepalive/`) — four-fold background persistence (silent audio, 1px overlay, CompanionDeviceService, accessibility daemon)
- **AppWidget** (`widget/`) — Jetpack Glance 1.1.1 MD3 widgets

## Coding conventions

### Kotlin / Compose
- **Source directories**: keep Kotlin sources in `src/<sourceSet>/kotlin/`, including framework API stubs; do not add Java sources or use `java/` source directories.
- **DI**: Koin (module files in `di/`). No Hilt/Dagger.
- **Theme**: reuse existing App components and the current theme; do not change UI frameworks as cleanup.
- **DataStore preferences**: annotate with `@PrefSchema`; KSP generates accessors. Keys follow camelToSnakeCase mapping (`useGithubMirror` → `use_github_mirror`). Migrations must use the snake_case raw key strings.
- **Logging**: Timber. No `Log.d/i/w/e` directly.
- **Serialization**: `kotlinx.serialization` (JSON). No Gson/Moshi.
- **Min SDK 28 / Target SDK 36 / Compile SDK 37**; Java 17; JVM target 17.

### i18n
- `values/strings.xml` = zh-CN (source of truth).
- Translations: `values-en/`, `values-ja/`, `values-zh-rTW/`.
- Run `python app/scripts/check_i18n_strings.py` after touching any strings file.
- The script only validates `values-en/` against `values/` (key parity, placeholder match, residual Chinese detection).

### Comments
- All comments follow [`doc/comment-style.md`](doc/comment-style.md): Google style guides
  (Kotlin KDoc / C++ §7 / Python docstrings) plus the repo bilingual rule —
  doc comments carry Chinese first then the English mirror, inline comments are Chinese
  and explain why, not what.

### Documentation
- `doc/` files are bilingual (Chinese section first, English section second), written in Google developer-doc style.
- All Kotlin files carry bilingual KDoc per [`doc/comment-style.md`](doc/comment-style.md).
- User-facing copy must be ≤ ~100 Chinese characters, plain language, no jargon.

### Native code
- C++17, CMake 3.22.1, `c++_shared` STL.
- Bridge library handles virtual display frame buffer, screen capture, and input injection.

## Three-Repository Decoupled Model (`tkazusa0528`)

Following the upstream `LGG686` three-repository architecture, host, Python script, and web UI live in independent repositories:

| Layer | Local Workspace | Remote Repository & Branch | Role & Rules |
|---|---|---|---|
| **Android Host** (this repo) | `G:\OAS-OYM\v2\OASA` | `tkazusa0528/OASA` (`main`) | Thin native console, privileged bridge, proot lifecycle and rootfs packaging. Releases publish to `oas-android-latest`. |
| **OAS Script** (hot layer) | `G:\OAS-OYM\v2\OnmyojiAutoScript` | `tkazusa0528/OnmyojiAutoScript` (`self`, upstream `master`/`dev`) | OAS Python tasks, `oasaos` bridge client and thin `/android/*` routes. Validated by `hotupdate_gate.py`. |
| **OASX Web** (`/gui/` bundle) | `G:\OAS-OYM\v2\OASX-self` | `tkazusa0528/OASX-self` (`self`) | Publishes rolling `oasx-web-latest/oasx-web.zip` mounted at `/gui/`. |

When dependency locks or sitecustomize overlays change, include both host (`OASA`) and script (`OnmyojiAutoScript@self`) in the
approval/validation plan so the frozen rootfs and hotupdate gate remain aligned. Do not silently
edit the other checkout or assume publication has already happened.

## CI

- **`oas-android.yml`** (on `OASA@main`) — plans a universal slim update, an ARM64 full APK and
  two native rootfs builds pulling `tkazusa0528/OnmyojiAutoScript@self` and `tkazusa0528/OASX-self` (`oasx-web-latest`).
- **`oas-hotupdate-gate.yml`** (on `OnmyojiAutoScript@self`) — runs `deploy/android/hotupdate_gate.py --mode full` inside a frozen Python 3.10 + `sitecustomize.py` environment on every push/PR.

## Gotchas

- The rootfs tarball (`rootfs.tar.xz`, 300 MB+) and `BUILD_MANIFEST` are **not** committed; they're built by CI and copied in before release builds.
- PRoot libraries must be named `lib*.so` and placed in `jniLibs`/`prootLibs` — that's the only `execve`-able location at targetSdk 35+.
- The `keystore/` directory is gitignored. Debug builds work without it.
- On Windows dev machines, `bash` in Python `subprocess` invokes WSL, not Git Bash. Use `uv run` for Python scripts.
- `python3` might be a Windows App Installer stub; probe before using.

## Docs to read before sensitive changes

- [`doc/project-contract.md`](doc/project-contract.md) — current ownership and sources of truth
- [`handoff/latest.md`](handoff/latest.md) — current handoff; older records remain historical
- [`doc/architecture.md`](doc/architecture.md) — full system architecture (bilingual)
- [`doc/runtime-provisioning.md`](doc/runtime-provisioning.md) — inherited details; cross-check the current project contract
- [`doc/release-channel.md`](doc/release-channel.md) — dual update channels (app + runtime)
- [`doc/multi-arch.md`](doc/multi-arch.md) — ARM64 + x86_64 support constraints
