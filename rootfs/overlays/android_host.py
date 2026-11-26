#!/usr/bin/env python3
"""让 Android App 成为 OAS WebUI 进程树的生命周期属主。

rootfs 的入口进程：由 app 侧 ProotHost 经 PRoot 拉起，chdir 到 /opt/oas 后
以 venv Python 启动 OAS server.py（WebUI 22288，并自动起 OCR 22268 / 图像 22269）。
本进程退出或父进程消亡（stdin 管道 EOF）都会终结整棵子进程组，运行时因此不会
在 app 侧死亡后变成孤儿。

Makes the Android app the lifecycle owner of the OAS WebUI process tree.

This is the rootfs entry process: spawned by the app-side ProotHost through
PRoot, it chdirs to /opt/oas and starts OAS server.py with the venv Python.
Its own exit or the parent's death (EOF on the stdin pipe) tears down the whole
child process group, so the runtime cannot outlive the app as an orphan.
"""

import json
import os
import signal
import stat
import subprocess
import sys
import threading
import time

# WebUI 热更完成后用这个退出码请求重启；入口进程收到就换一个新 WebUI
HOT_UPDATE_RESTART_CODE = 75


def read_webui_config(root):
    """读 Webui 段并保留 YAML 标量类型；兼容嵌套（Deploy.Webui）与平铺（顶层 Webui）两种格式。"""
    import yaml

    with open(os.path.join(root, 'config/deploy.yaml'), encoding='utf-8') as stream:
        data = yaml.safe_load(stream) or {}
    return (data.get('Deploy') or {}).get('Webui') or data.get('Webui') or {}


def read_password(root):
    """读取部署口令，将旧配置中的数字等标量转换成字符串。"""
    password = read_webui_config(root).get('Password')
    return str(password) if password is not None else None


def connection_config(root):
    """读取部署配置对应的本机连接地址，不返回访问口令。"""
    webui = read_webui_config(root)
    host = webui.get('WebuiHost') or '127.0.0.1'
    if host not in ('127.0.0.1', 'localhost', '0.0.0.0', '::1', '::'):
        raise ValueError('Android WebUI host must allow loopback connections')
    port = int(webui.get('WebuiPort') if webui.get('WebuiPort') is not None else 22288)
    if not 1 <= port <= 65535:
        raise ValueError('WebUI port must be between 1 and 65535')
    return {'host': '[::1]' if ':' in host else '127.0.0.1', 'port': port,
            'tls': bool(webui.get('WebuiSSLKey') and webui.get('WebuiSSLCert'))}


def webui_listen_host(root):
    """WebUI 监听地址；缺省只绑回环，局域网访问由 App 的「局域网控制」开关显式开启。"""
    host = str(read_webui_config(root).get('WebuiHost') or '127.0.0.1')
    if host not in ('127.0.0.1', 'localhost', '0.0.0.0', '::1', '::'):
        raise ValueError(f'Unsupported WebuiHost: {host!r}')
    return host


def main():
    """拉起 OAS server.py 并守望其整个子进程组，返回子进程退出码。

    热更场景下 WebUI 会以 [HOT_UPDATE_RESTART_CODE] 退出请求重启：此时先收干净同一进程组
    里的 OCR / 图像 / 脚本子进程（端口必须释放），再换一个新的 WebUI 进程继续守望。
    """
    root = os.path.dirname(os.path.abspath(__file__))
    if sys.argv[1:] == ['--describe-connection']:
        print('ANDROID_CONNECTION=' + json.dumps(connection_config(root)))
        return 0
    # OAS 按相对路径解析 config / assets，必须先落到安装目录再启动。
    os.chdir(root)
    port = connection_config(root)['port']

    def spawn():
        return subprocess.Popen(
            [os.path.join(root, '.venv/bin/python'), 'server.py',
             '--host', webui_listen_host(root), '--port', str(port)],
            cwd=root, stdin=subprocess.DEVNULL, start_new_session=True,
            # 热更靠这个标记判断「有人会重启我」，PC 上直接跑 OAS 时不该退出
            env={**os.environ, 'OAS_ANDROID_HOST': '1'},
        )

    current = {'child': spawn()}
    closing = threading.Event()

    def purge(child):
        """按进程组收尾并等到组内确实空掉，避免下一轮 WebUI 抢不到端口。"""
        try:
            os.killpg(child.pid, signal.SIGTERM)
        except ProcessLookupError:
            child.wait()
            return
        child.wait()
        deadline = time.monotonic() + 5
        while time.monotonic() < deadline:
            try:
                os.killpg(child.pid, 0)
            except ProcessLookupError:
                return
            time.sleep(0.1)
        try:
            os.killpg(child.pid, signal.SIGKILL)
        except ProcessLookupError:
            return
        for _ in range(50):
            try:
                os.killpg(child.pid, 0)
            except ProcessLookupError:
                return
            time.sleep(0.1)

    def stop(*_):
        # 幂等：信号与 stdin EOF 可能同时到达，清理只执行一次。
        if closing.is_set():
            return
        closing.set()
        purge(current['child'])

    def watch_stdin():
        # 阻塞读管道直到 EOF；EOF 即 app 侧已死，是整个运行时的停机信号。
        try:
            while os.read(sys.stdin.fileno(), 4096):
                pass
        finally:
            stop()

    signal.signal(signal.SIGTERM, stop)
    signal.signal(signal.SIGINT, stop)
    try:
        if stat.S_ISFIFO(os.fstat(sys.stdin.fileno()).st_mode):
            threading.Thread(target=watch_stdin, name='android-parent-watch', daemon=True).start()
    except (OSError, ValueError):
        pass

    while True:
        code = current['child'].wait()
        if closing.is_set():
            return code
        if code != HOT_UPDATE_RESTART_CODE:
            stop()
            return code
        # 热更重启：旧 WebUI 已退出，同组残留子进程由这里统一清掉
        print('[android_host] hot update finished, restarting WebUI', flush=True)
        purge(current['child'])
        current['child'] = spawn()


if __name__ == '__main__':
    sys.exit(main())
