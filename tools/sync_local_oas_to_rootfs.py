#!/usr/bin/env python3
"""将本地 OnmyojiAutoScript 二开代码直接同步更新到缓存的 rootfs.tar.xz 与 BUILD_MANIFEST 中。

避免在 Windows 上每次只改 Python 脚本时都要重跑完整 Linux chroot 镜像构建。
"""

import argparse
import datetime
import hashlib
import io
import json
import lzma
import subprocess
import tarfile
from pathlib import Path

SKIP_PREFIXES = ('.git/', '.venv/', 'log/', 'logs/', '__pycache__/', '.idea/', '.vscode/')


def make_tarinfo(name: str, data: bytes, mode: int = 0o644) -> tuple[tarfile.TarInfo, io.BytesIO]:
    info = tarfile.TarInfo(name=name)
    info.size = len(data)
    info.mode = mode
    info.mtime = int(datetime.datetime.now(datetime.timezone.utc).timestamp())
    return info, io.BytesIO(data)


def main() -> None:
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument('--oas-dir', type=Path, required=True)
    parser.add_argument('--repo-root', type=Path, required=True)
    parser.add_argument('--rootfs-xz', type=Path, required=True)
    parser.add_argument('--manifest', type=Path, required=True)
    args = parser.parse_args()

    oas_commit = subprocess.check_output(
        ['git', '-C', str(args.oas_dir), 'rev-parse', 'HEAD'], text=True
    ).strip()
    host_commit = subprocess.check_output(
        ['git', '-C', str(args.repo_root), 'rev-parse', 'HEAD'], text=True
    ).strip()

    manifest_data = json.loads(args.manifest.read_text(encoding='utf-8'))
    manifest_data['oas_commit'] = oas_commit
    manifest_data['android_host_commit'] = host_commit
    manifest_data['rootfs_version'] = f"{oas_commit[:12]}-local"
    manifest_data['built_at_utc'] = datetime.datetime.now(datetime.timezone.utc).isoformat()
    manifest_bytes = (json.dumps(manifest_data, indent=2) + '\n').encode('utf-8')

    # 收集本地 OAS Git 跟踪与新建文件（排除 .git / log / __pycache__）
    local_files: dict[str, tuple[bytes, int]] = {}
    for p in args.oas_dir.rglob('*'):
        if not p.is_file():
            continue
        rel = p.relative_to(args.oas_dir).as_posix()
        if rel.startswith(SKIP_PREFIXES) or '/__pycache__/' in rel or rel.endswith('.pyc'):
            continue
        if rel.startswith('config/') and rel != 'config/template.json':
            continue
        mode = 0o755 if rel.endswith('.sh') else 0o644
        local_files[f'opt/oas/{rel}'] = (p.read_bytes(), mode)

    # 附加宿主 overlay 与种子文件
    local_files['opt/oas/android_host.py'] = (
        (args.repo_root / 'rootfs/overlays/android_host.py').read_bytes(), 0o755
    )
    local_files['opt/oas/seed_oas.py'] = (
        (args.repo_root / 'rootfs/seeds/seed_oas.py').read_bytes(), 0o755
    )
    local_files['opt/oas/config/deploy.yaml'] = (
        (args.repo_root / 'rootfs/seeds/deploy-oas.yaml').read_bytes(), 0o644
    )
    local_files['opt/oas/OAS_SOURCE_COMMIT'] = (oas_commit.encode('utf-8'), 0o644)
    local_files['opt/oas/BUILD_MANIFEST'] = (manifest_bytes, 0o644)

    tmp_xz = args.rootfs_xz.with_suffix('.xz.tmp')
    keep_in_opt_oas = ('opt/oas/.venv/', 'opt/oas/toolkit/', 'opt/oas/module/server/web/gui/')

    with lzma.open(args.rootfs_xz, 'rb') as src_xz, \
         tarfile.open(fileobj=src_xz, mode='r|') as src_tar, \
         lzma.open(tmp_xz, 'wb', preset=3) as dst_xz, \
         tarfile.open(fileobj=dst_xz, mode='w|') as dst_tar:

        for member in src_tar:
            clean = member.name.lstrip('./')
            if clean in local_files:
                continue
            if clean.startswith('opt/oas/') and member.isfile() and not clean.startswith(keep_in_opt_oas):
                continue
            fileobj = src_tar.extractfile(member) if member.isfile() else None
            dst_tar.addfile(member, fileobj)

        for tar_path, (payload, mode) in sorted(local_files.items()):
            info, bio = make_tarinfo(tar_path, payload, mode)
            dst_tar.addfile(info, bio)

    tmp_xz.replace(args.rootfs_xz)
    args.manifest.write_bytes(manifest_bytes)
    print(f"Synced {len(local_files)} files from {args.oas_dir} into {args.rootfs_xz} (version={manifest_data['rootfs_version']})")


if __name__ == '__main__':
    main()
