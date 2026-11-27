"""校验 APK 并生成不含签名密码的来源记录。

Validates an APK and records provenance without signing passwords.
"""
import argparse
from datetime import datetime, timezone
import hashlib
import json
import os
from pathlib import Path
import re
import subprocess

from check_apk_runtime_arch import verify


def collect(apk: Path, abis: list[str], tools: Path, mode: str, variant: str) -> dict:
    """从实际产物读取版本、包名、证书和架构，避免复制预期值。

    Reads version, package, certificate and ABIs from the actual artifact rather than expected values.
    """
    verify(apk, abis)
    def run(args):
        return subprocess.check_output(args, text=True, encoding='utf-8', errors='replace').strip()
    suffix = '.exe' if os.name == 'nt' else ''
    badging = run([str(tools/f'aapt{suffix}'), 'dump', 'badging', str(apk)])
    match = re.search(r"package: name='([^']+)' versionCode='(\d+)' versionName='([^']+)'", badging)
    if not match:
        raise ValueError('Cannot read APK version/package metadata.')
    signer = tools/('apksigner.bat' if os.name == 'nt' else 'apksigner')
    certs = run([str(signer), 'verify', '--print-certs', str(apk)])
    cert = re.search(r'certificate SHA-256 digest: ([0-9a-f]+)', certs)
    if not cert:
        raise ValueError('Cannot verify APK signing certificate.')
    root = Path(__file__).resolve().parents[2]
    h = hashlib.sha256()
    with apk.open('rb') as f:
        for block in iter(lambda: f.read(1024*1024), b''):
            h.update(block)
    return {'source_commit': run(['git','-C',str(root),'rev-parse','HEAD']),
            'source_status': run(['git','-C',str(root),'status','--porcelain']),
            'created_utc': datetime.now(timezone.utc).isoformat(), 'mode': mode, 'variant': variant,
            'package': match[1], 'versionCode': int(match[2]), 'versionName': match[3],
            'supportedAbis': abis, 'certificate_sha256': cert[1], 'sha256': h.hexdigest(),
            'size': apk.stat().st_size, 'file': apk.name, 'installed': False}


def main():
    """将记录写入明确的新文件，拒绝覆盖已有交付记录。

    Writes an explicit new record without overwriting an existing delivery record.
    """
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument('apk', type=Path)
    parser.add_argument('--abis', nargs='+', choices=['arm64-v8a','x86_64'], required=True)
    parser.add_argument('--mode', choices=['Slim','Full'], required=True)
    parser.add_argument('--variant', choices=['debug','release'], required=True)
    parser.add_argument('--output', type=Path, required=True)
    parser.add_argument('--tools', type=Path)
    args = parser.parse_args()
    sdk = os.environ.get('ANDROID_HOME') or os.environ.get('ANDROID_SDK_ROOT')
    tools = args.tools
    if tools is None:
        if not sdk:
            parser.error('Supply --tools or ANDROID_HOME/ANDROID_SDK_ROOT.')
        candidates = list((Path(sdk)/'build-tools').glob('*'))
        candidates = [p for p in candidates if (p/('aapt.exe' if os.name=='nt' else 'aapt')).is_file()]
        if not candidates:
            parser.error('No Android build tools found.')
        tools = max(candidates, key=lambda p: tuple(int(n) for n in re.findall(r'\d+',p.name)))
    result = collect(args.apk, args.abis, tools, args.mode, args.variant)
    with args.output.open('x', encoding='utf-8') as f:
        json.dump(result, f, ensure_ascii=False, indent=2)
        f.write('\n')
    print(f'Artifact record: {args.output}')


if __name__ == '__main__':
    main()
