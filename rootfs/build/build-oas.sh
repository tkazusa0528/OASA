#!/usr/bin/env bash
# 构建 OAS for Android rootfs（供 GitHub Actions / WSL / Linux 原生构建调用）。
# 支持目标架构：
#   OAS_ABI=arm64-v8a（默认，需 aarch64 Linux 环境）
#   OAS_ABI=x86_64   （需 x86_64 Linux 环境）
set -euo pipefail

REPO_ROOT="$(cd "$(dirname "${BASH_SOURCE[0]}")/../.." && pwd)"
WORK_DIR="${WORK_DIR:-$REPO_ROOT/.tmp/oas-build}"
ROOTFS_DIR="$WORK_DIR/rootfs"
DIST_DIR="${DIST_DIR:-$REPO_ROOT/dist}"
OAS_REPO="${OAS_REPO:-https://github.com/tkazusa0528/OnmyojiAutoScript-Android.git}"
OAS_BRANCH="${OAS_BRANCH:-self}"
OAS_REF="${OAS_REF:-}"
OASX_WEB_URL="${OASX_WEB_URL:-https://github.com/tkazusa0528/OASX-self/releases/download/oasx-web-latest/oasx-web.zip}"
OASX_WEB_FALLBACK_URL="${OASX_WEB_FALLBACK_URL:-https://github.com/LGG686/OASX-self/releases/download/oasx-web-latest/oasx-web.zip}"
PYTHON_VERSION="${OAS_PYTHON_VERSION:-3.10.11}"
TARGET_ABI="${OAS_ABI:-arm64-v8a}"
ROOTFS_EXECUTOR="${ROOTFS_EXECUTOR:-chroot}"

case "$TARGET_ABI" in
    arm64-v8a) UBUNTU_ARCH=arm64; HOST_ARCH=aarch64 ;;
    x86_64)    UBUNTU_ARCH=amd64; HOST_ARCH=x86_64 ;;
    *) echo "OAS_ABI 仅支持 arm64-v8a / x86_64，收到：$TARGET_ABI" >&2; exit 1 ;;
esac

BASE_URL="${UBUNTU_BASE:-https://cdimage.ubuntu.com/ubuntu-base/releases/24.04/release/ubuntu-base-24.04.5-base-$UBUNTU_ARCH.tar.gz}"

if [[ $ROOTFS_EXECUTOR == chroot && $(id -u) -ne 0 ]]; then
    exec sudo -E env "PATH=$PATH" "OAS_ABI=$TARGET_ABI" bash "$0" "$@"
fi
[[ $(uname -m) == "$HOST_ARCH" ]] || { echo "构建 $TARGET_ABI rootfs 需要原生 $HOST_ARCH 环境，当前 $(uname -m)" >&2; exit 1; }
command -v uv >/dev/null || { echo "构建环境需要安装 uv" >&2; exit 1; }

mkdir -p "$WORK_DIR" "$DIST_DIR"
BASE_ARCHIVE="$WORK_DIR/ubuntu-base-$UBUNTU_ARCH.tar.gz"
if [[ ! -s $BASE_ARCHIVE ]]; then
    curl -fL --retry 3 "$BASE_URL" -o "$BASE_ARCHIVE"
fi

rm -rf -- "${ROOTFS_DIR:?}/"
mkdir -p "$ROOTFS_DIR"
if [[ $ROOTFS_EXECUTOR == proot ]]; then
    tar -xzf "$BASE_ARCHIVE" -C "$ROOTFS_DIR" --exclude='./dev/*' --exclude='dev/*'
else
    tar -xzf "$BASE_ARCHIVE" -C "$ROOTFS_DIR"
fi

source "$REPO_ROOT/rootfs/build/guest-env.sh"
trap cleanup_guest EXIT
setup_guest

guest apt-get -o APT::Update::Error-Mode=any update
guest apt-get install -y --no-install-recommends \
    ca-certificates curl git unzip xz-utils libglib2.0-0t64 libgomp1 libgl1 \
    libstdc++6 libatomic1 libsm6 libxext6 libvulkan1 python3 openssh-client
guest apt-get clean
rm -f "$ROOTFS_DIR/var/cache/apt/pkgcache.bin" "$ROOTFS_DIR/var/cache/apt/srcpkgcache.bin"

cp -L "$(command -v uv)" "$ROOTFS_DIR/usr/local/bin/uv"
mkdir -p "$ROOTFS_DIR/opt/uv-python"
guest env UV_PYTHON_INSTALL_DIR=/opt/uv-python uv python install "$PYTHON_VERSION"

mkdir -p "$ROOTFS_DIR/opt/oas"
git -C "$ROOTFS_DIR/opt/oas" init -q
git -C "$ROOTFS_DIR/opt/oas" remote add origin "$OAS_REPO"
if [[ -n "$OAS_REF" ]]; then
    git -C "$ROOTFS_DIR/opt/oas" fetch --depth 1 origin "$OAS_REF"
else
    git -C "$ROOTFS_DIR/opt/oas" fetch --depth 1 origin "refs/heads/$OAS_BRANCH"
fi
git -C "$ROOTFS_DIR/opt/oas" checkout -q --detach FETCH_HEAD
SOURCE_COMMIT="$(git -C "$ROOTFS_DIR/opt/oas" rev-parse HEAD)"
rm -rf "$ROOTFS_DIR/opt/oas/.git"
printf '%s' "$SOURCE_COMMIT" > "$ROOTFS_DIR/opt/oas/OAS_SOURCE_COMMIT"

install -m 0644 "$REPO_ROOT/rootfs/seeds/deploy-oas.yaml" "$ROOTFS_DIR/opt/oas/config/deploy.yaml"
install -m 0644 "$REPO_ROOT/rootfs/seeds/requirements-linux.txt" "$ROOTFS_DIR/opt/oas/requirements-linux.txt"
install -m 0755 "$REPO_ROOT/rootfs/seeds/seed_oas.py" "$ROOTFS_DIR/opt/oas/seed_oas.py"
install -m 0755 "$REPO_ROOT/rootfs/overlays/android_host.py" "$ROOTFS_DIR/opt/oas/android_host.py"

guest /bin/sh -c "cd /opt/oas && UV_PYTHON_INSTALL_DIR=/opt/uv-python uv venv --python $PYTHON_VERSION .venv && uv pip install --python .venv/bin/python -r requirements-linux.txt"

VENV_SITE_PACKAGES="$(find "$ROOTFS_DIR/opt/oas/.venv/lib" -maxdepth 2 -type d -name site-packages -print -quit)"
[[ -n "$VENV_SITE_PACKAGES" ]] || { echo "OAS venv site-packages 缺失" >&2; exit 1; }
install -m 0644 "$REPO_ROOT/rootfs/overlays/sitecustomize.py" "$VENV_SITE_PACKAGES/sitecustomize.py"

# 内置 OASX 网页控制台 (/gui)
WEB_ZIP="$WORK_DIR/oasx-web.zip"
if ! curl -fL --retry 3 "$OASX_WEB_URL" -o "$WEB_ZIP"; then
    echo "Primary OASX_WEB_URL unavailable, falling back to $OASX_WEB_FALLBACK_URL" >&2
    curl -fL --retry 3 "$OASX_WEB_FALLBACK_URL" -o "$WEB_ZIP"
fi
rm -rf "$ROOTFS_DIR/opt/oas/module/server/web/gui"
mkdir -p "$ROOTFS_DIR/opt/oas/module/server/web/gui"
unzip -q "$WEB_ZIP" -d "$ROOTFS_DIR/opt/oas/module/server/web/gui"

# 生成初始 template.json 并预热验证导入
guest /bin/sh -c 'cd /opt/oas && OAS_ANDROID=1 .venv/bin/python seed_oas.py && rm -f config/oas.json'
guest /bin/sh -c 'cd /opt/oas && OAS_ANDROID=1 .venv/bin/python -c "import cv2, numpy, onnxruntime, fastapi, uvicorn, adbutils, cn2an, uiautomator2; import module.server.app; print(\"OAS_IMPORTS_OK\")"'
mkdir -p "$ROOTFS_DIR/opt/oas/log"

SOURCE_COMMIT="$SOURCE_COMMIT" REPO_ROOT="$REPO_ROOT" TARGET_ABI="$TARGET_ABI" \
    PYTHON_VERSION="$PYTHON_VERSION" ROOTFS_DIR="$ROOTFS_DIR" python3 - <<'PY'
import datetime, hashlib, json, os, pathlib, subprocess

root = pathlib.Path(os.environ['ROOTFS_DIR']) / 'opt/oas'
repo_root = pathlib.Path(os.environ['REPO_ROOT'])
host_commit = subprocess.check_output(['git', '-C', str(repo_root), 'rev-parse', 'HEAD'], text=True).strip()
h = hashlib.sha256()
for rel in ('rootfs/build/build-oas.sh', 'rootfs/overlays/android_host.py', 'rootfs/overlays/sitecustomize.py', 'rootfs/seeds/seed_oas.py', 'rootfs/seeds/requirements-linux.txt'):
    p = repo_root / rel
    if p.is_file():
        h.update(p.read_bytes())
source_hash = h.hexdigest()[:10]
manifest = {
    'rootfs_version': f"{os.environ['SOURCE_COMMIT'][:12]}-{source_hash}",
    'source_hash': source_hash,
    'runtime': 'oas-android',
    'android_host_commit': host_commit,
    'oas_commit': os.environ['SOURCE_COMMIT'],
    'rootfs_arch': os.environ['TARGET_ABI'],
    'python_version': os.environ['PYTHON_VERSION'],
    'runtime_executor': 'proot',
    'webui_port': 22288,
    'ocr_port': 22268,
    'image_port': 22269,
    'bridge_port': 22301,
    'built_at_utc': datetime.datetime.now(datetime.timezone.utc).isoformat(),
}
text = json.dumps(manifest, indent=2) + '\n'
(root / 'BUILD_MANIFEST').write_text(text, encoding='utf-8')
PY

cp "$ROOTFS_DIR/opt/oas/BUILD_MANIFEST" "$DIST_DIR/BUILD_MANIFEST"

cleanup_guest
rm -rf "$ROOTFS_DIR/opt/uv-cache" "$ROOTFS_DIR/opt/npm-cache" "$ROOTFS_DIR/root/.cache" "$ROOTFS_DIR/var/lib/apt/lists"/*
find "$ROOTFS_DIR" -type d -name __pycache__ -prune -exec rm -rf {} +
XZ_OPT=-T0 tar --one-file-system -C "$ROOTFS_DIR" -cJf "$DIST_DIR/rootfs.tar.xz" .
sha256sum "$DIST_DIR/rootfs.tar.xz"
