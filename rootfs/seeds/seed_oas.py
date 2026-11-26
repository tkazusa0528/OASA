#!/usr/bin/env python3
"""首次部署时创建 OAS Android 实例配置与 deploy.yaml，不覆盖用户已有文件。

由 app 侧 ProotHost 在拉起 PRoot 会话前于 guest 内执行：
    .venv/bin/python seed_oas.py

首装时实例配置取自 config/template.json，写成 config/oas.json；此后沿用已有实例，
只把设备段改指 oasaos。部署配置来自 deploy/template，写 config/deploy.yaml。
两者已存在时不被覆盖，用户配置永不被改写。
"""

import json
import os
from pathlib import Path

import yaml

INSTANCE_FILE = 'config/oas.json'
DEFAULT_PACKAGE = 'com.netease.onmyoji'


def existing_instances(root: Path) -> list[Path]:
    """config 目录下的实例配置；template 是模板，不算实例。"""
    return sorted(p for p in (root / 'config').glob('*.json') if p.stem != 'template')


def apply_device(data: dict) -> None:
    """把实例的设备段指向 oasaos 后端，其余用户设置原样保留。"""
    device = data.setdefault('script', {}).setdefault('device', {})
    device.update({
        'serial': 'oasaos',
        'screenshot_method': 'oasaos',
        'control_method': 'oasaos',
        'package_name': os.environ.get('OASAOS_PACKAGE_NAME', DEFAULT_PACKAGE),
        'adb_restart': False,
        'resource_precache_enable': False,
    })


def seed_instance(root: Path) -> None:
    # 已有实例就沿用，只把设备段改成 oasaos。首装时 config 目录里只有 template.json
    # （构建包里排除了 config/*.json），所以「已有实例」只可能是用户自己复制或新建的。
    # 无条件新建 config/oas.json 会让首装出现两个配置，多实例管理交给 App 的配置列表。
    instances = existing_instances(root)
    if instances:
        target = instances[0]
        data = json.loads(target.read_text(encoding='utf-8'))
        device = data.get('script', {}).get('device', {})
        if device.get('serial') == 'oasaos' and device.get('screenshot_method') == 'oasaos':
            print(f'OAS instance {target.stem} already targets oasaos')
            return
        apply_device(data)
        target.write_text(json.dumps(data, ensure_ascii=False, indent=2) + '\n', encoding='utf-8')
        print(f'Adopted existing instance {target.stem}')
        return
    source = root / 'config/template.json'
    data = json.loads(source.read_text(encoding='utf-8'))
    apply_device(data)
    data['config_name'] = 'oas'
    target = root / INSTANCE_FILE
    target.write_text(json.dumps(data, ensure_ascii=False, indent=2) + '\n', encoding='utf-8')
    print(f'Seeded {INSTANCE_FILE}')


def seed_deploy(root: Path) -> None:
    target = root / 'config/deploy.yaml'
    if target.exists():
        print('OAS deploy.yaml already exists')
        return
    source = root / 'deploy/template'
    data = yaml.safe_load(source.read_text(encoding='utf-8')) or {}
    deploy = data.setdefault('Deploy', {})
    # 只绑回环：OAS 没有鉴权，暴露到局域网必须由 App 的「局域网控制」显式开启，
    # 开启时 App 会在每次启动前把这里改成 0.0.0.0 并补上访问口令。
    deploy.setdefault('Webui', {}).update({
        'WebuiHost': '127.0.0.1',
        'WebuiPort': 22288,
    })
    deploy.setdefault('Ocr', {}).update({
        'StartOcrServer': True,
        'OcrServerPort': 22268,
        'OcrClientAddress': '127.0.0.1:22268',
        'OcrServerWorkerCount': 0,
    })
    deploy.setdefault('Image', {}).update({
        'StartImageServer': True,
        'ImageServerPort': 22269,
        'ImageClientAddress': '127.0.0.1:22269',
    })
    target.parent.mkdir(parents=True, exist_ok=True)
    target.write_text(yaml.safe_dump(data, allow_unicode=True, sort_keys=False), encoding='utf-8')
    print('Seeded config/deploy.yaml')


def main() -> None:
    root = Path(os.environ.get('OASAOS_ROOT', '/opt/oas'))
    seed_deploy(root)
    seed_instance(root)


if __name__ == '__main__':
    main()
