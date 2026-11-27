"""预检、备份并构建本地 APK，记录来源且恢复临时资源。

Preflights, backs up and builds local APKs with provenance and asset restoration.
"""
from __future__ import annotations

import argparse
import contextlib
from datetime import datetime
import hashlib
import json
import os
from pathlib import Path
import re
import shutil
import subprocess
import sys
import zipfile

ROOT = Path(__file__).resolve().parents[1]
ABIS = ('arm64-v8a', 'x86_64')


def digest(path: Path) -> str:
    """流式校验大文件，避免把容器归档读入内存。

    Hashes large archives without loading them into memory.
    """
    h = hashlib.sha256()
    with path.open('rb') as f:
        for chunk in iter(lambda: f.read(1024 * 1024), b''):
            h.update(chunk)
    return h.hexdigest()


def execute(args: list[str], **kwargs) -> str:
    """捕获诊断，不输出环境中的签名密码。

    Captures diagnostics without displaying signing passwords from the environment.
    """
    result = subprocess.run(args, capture_output=True, text=True, encoding='utf-8', errors='replace', **kwargs)
    if result.returncode:
        raise RuntimeError(f'{Path(args[0]).name} failed ({result.returncode}): {result.stderr or result.stdout}')
    return result.stdout.strip()


def git_state() -> dict:
    """记录构建所用检出状态，识别构建期间的并发变更。

    Records checkout state to detect concurrent source changes during a build.
    """
    def git(*args):
        return execute(['git', '-C', str(ROOT), *args])
    return {'head': git('rev-parse', 'HEAD'), 'branch': git('branch', '--show-current'),
            'porcelain': git('status', '--porcelain')}


def backup_file(path: Path, backup: Path, entries: list) -> Path | None:
    """保存带原路径与哈希的原样副本，拒绝覆盖旧备份。

    Saves an exact copy with origin/hash and refuses to overwrite existing backups.
    """
    if path.is_symlink():
        raise RuntimeError(f'Symlink requires an explicit preservation plan: {path}')
    if not path.exists():
        return None
    dest = backup / path.relative_to(ROOT)
    dest.parent.mkdir(parents=True, exist_ok=True)
    if dest.exists():
        raise RuntimeError(f'Backup already exists: {dest}')
    before = digest(path)
    shutil.copy2(path, dest)
    if digest(dest) != before or digest(path) != before:
        raise RuntimeError(f'Backup verification failed: {path}')
    entries.append({'original': str(path), 'backup': str(dest), 'sha256': before})
    # 原文件被替换前就持久化索引，进程意外终止时仍能定位原路径与哈希。
    pending = backup / '.files.pending.json'
    with pending.open('w', encoding='utf-8') as index:
        json.dump(entries, index, ensure_ascii=False, indent=2)
        index.flush()
        os.fsync(index.fileno())
    pending.replace(backup / 'files.json')
    return dest


@contextlib.contextmanager
def staged_assets(replacements: dict[Path, Path | None], backup: Path, entries: list):
    """构建失败也恢复资源；遇到并发修改时保留现场而非覆盖。

    Restores assets even on failure and preserves concurrent edits rather than overwriting them.
    """
    staged = []
    try:
        for target, source in replacements.items():
            original = backup_file(target, backup, entries)
            expected = digest(source) if source else None
            if original and digest(target) != digest(original):
                raise RuntimeError(f'Asset changed before staging: {target}')
            target.parent.mkdir(parents=True, exist_ok=True)
            if source:
                shutil.copy2(source, target)
            elif target.exists():
                target.unlink()
            staged.append((target, original, expected))
        yield
    finally:
        failures = []
        for target, original, expected in reversed(staged):
            try:
                current = digest(target) if target.exists() else None
                if current != expected:
                    failures.append(f'Concurrent asset edit retained: {target}; original backup: {original}')
                    continue
                if original:
                    shutil.copy2(original, target)
                    if digest(target) != digest(original):
                        raise RuntimeError(f'Asset restore verification failed: {target}')
                elif target.exists():
                    target.unlink()
            except Exception as error:
                failures.append(str(error))
        if failures:
            raise RuntimeError('; '.join(failures))



def preflight(args, root: Path = ROOT) -> dict:
    """只读核对依赖与架构，在构建前给出明确失败原因。

    Checks prerequisites and architecture read-only before any build mutations.
    """
    if args.mode == 'Full' and args.abi == 'universal':
        raise ValueError('Full requires one rootfs ABI; use Slim for the universal update.')
    if args.sync_local_oas and args.mode != 'Full':
        raise ValueError('SyncLocalOas requires Full mode.')
    java = shutil.which('java')
    java_home = Path(os.environ['JAVA_HOME']) if os.environ.get('JAVA_HOME') else (Path(java).resolve().parent.parent if java else None)
    if not java_home or not (java_home / 'bin/java.exe').is_file():
        raise ValueError('A Windows JDK is required; configure JAVA_HOME or PATH.')
    java_result = subprocess.run([str(java_home/'bin/java.exe'), '-version'], capture_output=True, text=True)
    match = re.search(r'version "(\d+)', java_result.stderr + java_result.stdout)
    if java_result.returncode or not match or int(match[1]) < 17:
        raise ValueError('JDK 17 or newer is required.')
    sdk_text = args.sdk_root or os.environ.get('ANDROID_SDK_ROOT') or os.environ.get('ANDROID_HOME')
    props = root/'app/local.properties'
    if not sdk_text and props.is_file():
        match = re.search(r'^sdk.dir=(.+)$', props.read_text(encoding='utf-8-sig'), re.M)
        if match:
            sdk_text = match[1].strip().replace('\\:', ':').replace('\\\\', '\\')
    sdk = Path(sdk_text) if sdk_text else root.parent/'.toolchains/android-sdk'
    common = (root/'app/build-logic/convention/src/main/kotlin/com/oas/ghio/gradle/AndroidCommon.kt').read_text(encoding='utf-8-sig')
    compile_sdk = int(re.search(r'COMPILE_SDK = (\d+)', common)[1])
    platforms = [p for p in (sdk/'platforms').glob('*') if (p/'android.jar').is_file()
                 and (p/'source.properties').is_file()
                 and re.search(rf'^AndroidVersion.ApiLevel\s*=\s*{compile_sdk}(?:\.0)?\s*$',
                               (p/'source.properties').read_text(encoding='utf-8-sig'), re.M)]
    if not platforms:
        raise ValueError(f'Missing Android platform {compile_sdk}: {sdk}')
    if not (sdk/'cmake/3.22.1/bin/cmake.exe').is_file():
        raise ValueError(f'Missing CMake 3.22.1 under {sdk}; install tooling explicitly.')
    candidates = [p for p in (sdk/'build-tools').glob('*') if (p/'aapt.exe').is_file() and (p/'apksigner.bat').is_file()]
    if not candidates:
        raise ValueError(f'Missing aapt/apksigner: {sdk}')
    tools = max(candidates, key=lambda p: tuple(int(n) for n in re.findall(r'\d+', p.name)))
    env = dict(os.environ, JAVA_HOME=str(java_home), ANDROID_HOME=str(sdk), ANDROID_SDK_ROOT=str(sdk))
    if args.signing == 'Debug':
        env.update(KEYSTORE_PATH=str(root/'app/app/debug.keystore'), KEYSTORE_PASSWORD='android',
                   KEY_ALIAS='androiddebugkey', KEY_PASSWORD='android')
    elif args.variant != 'release':
        raise ValueError('Configured signing is supported for release builds only.')
    keys = ('KEYSTORE_PATH', 'KEYSTORE_PASSWORD', 'KEY_ALIAS', 'KEY_PASSWORD')
    if any(not env.get(k) for k in keys):
        raise ValueError('Configured signing requires KEYSTORE_PATH, KEYSTORE_PASSWORD, KEY_ALIAS and KEY_PASSWORD.')
    keystore = Path(env['KEYSTORE_PATH']).resolve()
    if not keystore.is_file():
        raise ValueError(f'Missing signing keystore: {keystore}')
    env['KEYSTORE_PATH'] = str(keystore)
    cert = subprocess.run([str(java_home/'bin/keytool.exe'), '-exportcert', '-keystore', str(keystore),
                           '-alias', env['KEY_ALIAS'], '-storepass:env', 'KEYSTORE_PASSWORD'], env=env, capture_output=True)
    if cert.returncode:
        raise ValueError('Signing certificate cannot be read; verify keystore credentials and alias.')
    for abi in (ABIS if args.abi == 'universal' else (args.abi,)):
        for name, machine in [('libproot.so', 183 if abi == 'arm64-v8a' else 62), ('libproot-loader.so', 183 if abi == 'arm64-v8a' else 62)]:
            p = root/'app/app/src/main/prootLibs'/abi/name
            if not p.is_file() or p.read_bytes()[:6] != b'\x7fELF\x02\x01' or int.from_bytes(p.read_bytes()[18:20], 'little') != machine:
                raise ValueError(f'Missing or mislabeled native executor: {p}')
    catalog = root/'.tmp/device-catalog/device-report/device-names.catalog'
    if not catalog.is_file():
        raise ValueError(f'Missing device catalog: {catalog}; generate it explicitly with app/scripts/build_device_catalog.py.')
    artifact = root/'.tmp/oas-artifact'/args.abi
    manifest = None
    if args.mode == 'Full':
        if (artifact/'BUILD_MANIFEST').is_file() and (artifact/'rootfs.tar.xz').is_file():
            manifest = json.loads((artifact/'BUILD_MANIFEST').read_text(encoding='utf-8'))
        elif args.seed_apk:
            with zipfile.ZipFile(args.seed_apk) as z:
                manifest = json.loads(z.read('assets/rootfs/BUILD_MANIFEST'))
                z.getinfo('assets/rootfs/rootfs.tar.xz')
        else:
            raise ValueError(f'Missing matching rootfs cache: {artifact}; provide an explicit SeedApk or build rootfs first.')
        if manifest.get('rootfs_arch') != args.abi:
            raise ValueError(f'Rootfs ABI mismatch: requested {args.abi}, manifest {manifest.get("rootfs_arch")}')
    if args.sync_local_oas and not (Path(args.local_oas_dir or root.parent/'OnmyojiAutoScript')/'.git').exists():
        raise ValueError('LocalOasDir must identify the explicitly selected Python checkout.')
    return {'env': env, 'sdk': sdk, 'tools': tools, 'certificate_sha256': hashlib.sha256(cert.stdout).hexdigest(),
            'artifact': artifact, 'manifest': manifest, 'catalog': catalog}


def build(args, info) -> Path:
    """保存恢复点、恢复资源并记录构建产物，不执行安装或重启。

    Preserves recovery state, restores assets and records artifacts without installation or restart.
    """
    stamp = datetime.now().strftime('%Y%m%d_%H%M%S_%f')
    out = ROOT/'dist/local'/stamp
    backup = ROOT.parent/'backups'/f'local-build-{stamp}-{args.agent}'
    before = git_state()
    ref = f'backup/local-build-{stamp}-{args.agent}'
    exists = subprocess.run(['git', '-C', str(ROOT), 'show-ref', '--verify', '--quiet', f'refs/heads/{ref}'])
    if exists.returncode == 0:
        raise RuntimeError(f'Recovery ref exists: {ref}')
    execute(['git', '-C', str(ROOT), 'branch', ref, before['head']])
    if execute(['git', '-C', str(ROOT), 'rev-parse', ref]) != before['head']:
        raise RuntimeError('Recovery reference verification failed.')
    out.mkdir(parents=True, exist_ok=False)
    backup.mkdir(parents=True, exist_ok=False)
    record = {'source': before, 'parameters': {k:v for k,v in vars(args).items()}, 'recovery_ref': ref,
              'backup_directory': str(backup), 'backups': [], 'status': 'started', 'installed': False}
    entries = record['backups']
    (out/'build-record.json').write_text(json.dumps(record, ensure_ascii=False, indent=2)+'\n', encoding='utf-8')
    try:
        if git_state() != before:
            raise RuntimeError('Source state changed before build.')
        for p in (ROOT/f'app/app/build/outputs/apk/{args.variant}').glob('*'):
            if p.is_file():
                backup_file(p, backup, entries)
        if before['porcelain']:
            patch = subprocess.check_output(['git', '-C', str(ROOT), 'diff', '--binary', 'HEAD'])
            (backup/'tracked-user-changes.patch').write_bytes(patch)
        # SDK 通过环境传入，保留已有 local.properties 原文。
        artifact = info['artifact']
        if args.mode == 'Full' and not all((artifact/name).is_file() for name in ['rootfs.tar.xz', 'BUILD_MANIFEST']):
            artifact.mkdir(parents=True, exist_ok=True)
            with zipfile.ZipFile(args.seed_apk) as z:
                for name in ['rootfs.tar.xz', 'BUILD_MANIFEST']:
                    backup_file(artifact/name, backup, entries)
                    with z.open('assets/rootfs/'+name) as src, (artifact/name).open('wb') as dest:
                        shutil.copyfileobj(src, dest, 1024*1024)
        if args.sync_local_oas:
            for name in ['rootfs.tar.xz', 'BUILD_MANIFEST']:
                backup_file(artifact/name, backup/'before-sync', entries)
            execute([sys.executable, str(ROOT/'tools/sync_local_oas_to_rootfs.py'), '--oas-dir',
                     str(args.local_oas_dir or ROOT.parent/'OnmyojiAutoScript'), '--repo-root', str(ROOT),
                     '--rootfs-xz', str(artifact/'rootfs.tar.xz'), '--manifest', str(artifact/'BUILD_MANIFEST')])
        if args.mode == 'Full':
            info['manifest'] = json.loads((artifact/'BUILD_MANIFEST').read_text(encoding='utf-8'))
            if info['manifest'].get('rootfs_arch') != args.abi:
                raise RuntimeError('Rootfs architecture changed after preflight.')
            record['rootfs_archive_sha256'] = digest(artifact/'rootfs.tar.xz')
        assets = ROOT/'app/app/src/main/assets/rootfs'
        replacements = {assets/name: artifact/name if args.mode == 'Full' else None for name in ['rootfs.tar.xz', 'BUILD_MANIFEST']}
        sdk_property = out/'selected-sdk.properties'
        sdk_property.write_text('sdk.dir='+info['sdk'].as_posix().replace(':', r'\:')+'\n', encoding='ascii')
        replacements[ROOT/'app/local.properties'] = sdk_property
        gradle = [str(ROOT/'app/gradlew.bat'), f':app:assemble{args.variant.capitalize()}', '--console=plain', '--stacktrace',
                  '-Dorg.gradle.jvmargs=-Xmx4g -XX:MaxMetaspaceSize=1g']
        if args.abi != 'universal':
            gradle.append(f'-Pazurpilot.releaseAbi={args.abi}')
        if args.mode == 'Slim':
            gradle.append('-Pazurpilot.slimApk=true')
        record['gradle_arguments'] = gradle[1:]
        with staged_assets(replacements, backup, entries):
            with (out/'gradle.log').open('w', encoding='utf-8') as log:
                result = subprocess.run(gradle, cwd=ROOT/'app', env=info['env'], stdout=log, stderr=subprocess.STDOUT)
            if result.returncode:
                raise RuntimeError(f'Gradle failed ({result.returncode}); see {out/"gradle.log"}')
        if git_state() != before:
            raise RuntimeError('Source changed during build; artifact provenance is not accepted.')
        metadata = json.loads((ROOT/f'app/app/build/outputs/apk/{args.variant}/output-metadata.json').read_text(encoding='utf-8-sig'))
        if len(metadata['elements']) != 1:
            raise RuntimeError('Expected exactly one APK output.')
        element = metadata['elements'][0]
        apk = ROOT/f'app/app/build/outputs/apk/{args.variant}'/element['outputFile']
        expected = list(ABIS) if args.abi == 'universal' else [args.abi]
        sys.path.insert(0, str(ROOT/'app/scripts'))
        from record_apk_artifact import collect
        checked = collect(apk, expected, info['tools'], args.mode, args.variant)
        if checked['certificate_sha256'] != info['certificate_sha256']:
            raise RuntimeError('Built certificate differs from the preflight certificate.')
        if (checked['package'] != metadata['applicationId'] or
            checked['versionCode'] != element['versionCode'] or
            checked['versionName'] != element['versionName']):
            raise RuntimeError('APK metadata does not match Gradle output metadata.')
        record['artifact'] = checked
        suffix = 'update' if args.mode == 'Slim' else 'full'
        target = out/f'oas-android-{suffix}-{args.abi}-{args.variant}.apk'
        shutil.copy2(apk, target)
        if digest(target) != digest(apk):
            raise RuntimeError('Artifact copy checksum mismatch.')
        record.update(status='passed', apk=str(target), sha256=digest(target), supportedAbis=expected,
                      package=checked['package'], versionCode=element['versionCode'], versionName=element['versionName'],
                      certificate_sha256=checked['certificate_sha256'], rootfs=info['manifest'])
        print(f'PASS build: {target}\nSHA256: {record["sha256"]}')
        return target
    except Exception as error:
        record.update(status='failed', error=str(error))
        raise
    finally:
        (out/'build-record.json').write_text(json.dumps(record, ensure_ascii=False, indent=2)+'\n', encoding='utf-8')
        (backup/'backup-record.json').write_text(json.dumps(record, ensure_ascii=False, indent=2)+'\n', encoding='utf-8')
        print(f'Build record: {out/"build-record.json"}')


def main():
    """解析明确的构建参数；预检模式保持只读。

    Parses explicit build parameters; preflight-only mode stays read-only.
    """
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument('--mode', choices=['Slim','Full'], default='Slim')
    parser.add_argument('--variant', choices=['debug','release'], default='debug')
    parser.add_argument('--abi', choices=['universal',*ABIS], default='universal')
    parser.add_argument('--signing', choices=['Debug','Configured'], default='Debug')
    parser.add_argument('--agent', choices=['codex','deepseek','gmn'], default='gmn')
    parser.add_argument('--check-only', action='store_true')
    parser.add_argument('--sync-local-oas', action='store_true')
    parser.add_argument('--local-oas-dir')
    parser.add_argument('--seed-apk')
    parser.add_argument('--sdk-root')
    args = parser.parse_args()
    try:
        info = preflight(args)
        print(f'PASS preflight: {args.mode}/{args.abi}/{args.variant}, signing={args.signing}, SDK={info["sdk"]}')
        if not args.check_only:
            build(args, info)
    except Exception as error:
        print(f'ERROR: {error}', file=sys.stderr)
        return 1
    return 0


if __name__ == '__main__':
    raise SystemExit(main())
