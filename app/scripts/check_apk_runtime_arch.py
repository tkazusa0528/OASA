"""检查 APK 执行器的真实 ELF 架构，阻止目录名正确但二进制混装的发布。

Checks actual ELF architectures of APK executors to reject mislabeled binaries.
"""
import argparse
import struct
import zipfile
from pathlib import Path

MACHINES = {"arm64-v8a": 183, "x86_64": 62}


def verify(apk: Path, abis: list[str]) -> None:
    """核对两个启动必需文件及 APK 的原生架构集合。

    Checks both required executors and the APK's complete native ABI set.
    """
    with zipfile.ZipFile(apk) as archive:
        actual = {p.split('/')[1] for p in archive.namelist() if p.startswith('lib/') and p.endswith('.so')}
        if actual != set(abis):
            raise ValueError(f'Native ABI set mismatch: expected={abis}, actual={sorted(actual)}')
        for abi in abis:
            for name in ('libproot.so', 'libproot-loader.so'):
                with archive.open(f'lib/{abi}/{name}') as source:
                    header = source.read(20)
                if len(header) != 20 or header[:6] != b'\x7fELF\x02\x01' or struct.unpack_from('<H', header, 18)[0] != MACHINES[abi]:
                    raise ValueError(f'Invalid ELF architecture: {abi}/{name}')
    print(f'PASS APK native executors: {", ".join(abis)}')


if __name__ == '__main__':
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument('apk', type=Path)
    parser.add_argument('--abis', nargs='+', choices=MACHINES, required=True)
    args = parser.parse_args()
    verify(args.apk, args.abis)
