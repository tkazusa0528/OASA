# OAS Android 1.3.294 模拟器实测记录 / Emulator verification

Source commit: 2eefaf28537bfc940ba6f298301d330c28e686f6
Runtime APK SHA256: 9f7419d183e3b905a0471053438ffaa275be2574c2021f1ef5c76ac9d0fc21b1
Installed APK SHA256: 9f7419d183e3b905a0471053438ffaa275be2574c2021f1ef5c76ac9d0fc21b1
Verified original entry: com.oas.oas/com.oas.ghio.MainActivity, version 1.3.294, primaryCpuAbi x86_64.

## 已验证 / Verified

- CX-E-001: Original APK and private data backed up and checked; recovery ref and hashes are in native-runtime-compat.md.
- CX-E-002: Ordinary universal-APK update retained ARM64 under MuMu. The guard rejected ARM64 proot/loader with x86_64 Python/rootfs before spawning the guest; existing data was retained. Explicit native ABI installation of the same universal APK succeeded.
- CX-E-003: Original entry reached RUNNING at 16:34:12 on 2026-11-27. Config oas1, OCR and image services were retained. Installed APK hash equals the built artifact.
- CX-E-004: Before the user changed courtyard skin, RealmRaid navigation failed after three recoveries; RyouToppa also failed to recognize the courtyard. After the skin change, RealmRaid reached page_realm_raid at 16:45:20, detected no ticket, exited and returned to main. Its battle and soul-switching paths were not exercised.
- CX-E-005: RyouToppa reached the target page, entered one battle at 16:49:21, recognized Lose at 16:49:55, stopped at the one-attack cap, and returned to main at 16:50:01. Gameplay loss is not a process failure.
- CX-E-006: Existing DailyTrifles courtyard-affairs and email options executed from 16:51:07 to 16:51:23. The task completed, scheduled next run for 20:00, and returned to main. No purchase, summon, guild donation or chat step was enabled for this test.
- CX-E-007: Native real-time logs, full log list, timestamped error details and virtual-screen preview were observed. Public Download/OAS/logs export and SAF save both produced ZIPs with valid CRC, daily txt and log/error/oas1_<timestamp>/ entries. The public ZIP had 28 entries. System sharing opened, but no installed app accepts ZIP sharing in this emulator, so actual delivery was not tested.
- CX-E-008: Configuration reads/writes and restoration, scheduler start/stop, queue, statistics UI/API, embedded /gui/ and storage diagnostics worked. Statistics include one new RyouToppa battle. Twelve temporary settings were restored and read back. User-edited RealmRaid settings and completed RealmRaid/DailyTrifles schedules were retained.

## 验证边界 / Limits

- Python login code was not changed. Early-success and selection-wait issues remain known findings; the supported courtyard skin allowed navigation to proceed in this run.
- Automatic installation cannot guarantee MuMu picks its native ABI; explicit --abi x86_64 was required. One universal APK is used, not a separate emulator package.
- A mismatched deployment is blocked with diagnostics in provisioning/logs; the home summary still labels a non-ready runtime as missing. This generic home wording remains a UI limitation.
- No ARM64 phone install, remote push, CI dispatch, full rootfs build, weekly-task retry or actual ZIP recipient delivery was performed. Private export-cache retention was reviewed in source, not enumerated on the release device.
- The scheduler is stopped; OAS service remains running. Original WeeklyTrifles remains enabled and pending, as before testing.

## 原始失败记录 / Diagnostic failures

- Initial external tar destination: `tar: /sdcard/Android/data/com.oas.oas/files/native-compat-before.tar: Permission denied`. Replaced by successful binary ADB streaming backup.
- Initial standalone compiler invocation: `FileNotFoundError: [WinError 206]` (classpath too long). Replaced by a minimal compiler classpath; regression checks passed.
- Python 3.10 YAML import: `ModuleNotFoundError: No module named 'yaml'`. pip attempt failed with `SSLError(SSLEOFError(8, 'EOF occurred in violation of protocol (_ssl.c:1007)'))`; existing Python 3.12 PyYAML was used successfully instead.
- Initial PowerShell Gradle argument: `Task '.slimApk=true' not found`. Quoted the property argument; release build passed.
- Image capture helper initially lacked Pillow: `ModuleNotFoundError: No module named 'PIL'`. Captures were encoded with the standard library instead.
- `/healthz` probe returned `HTTP Error 404: Not Found`; it is not an OAS health endpoint. Actual /android/configs and /android/status were verified.

See the local delivery report for the final record commit, full before/after file hashes and backup locations. Nothing was pushed.
