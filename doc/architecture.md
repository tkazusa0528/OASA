# 系统架构 / System architecture

## 中文

当前边界以 [项目约定](project-contract.md) 为准。Android 宿主提供原生 Kotlin/Compose 控制台，OAS 热层提供任务业务；OASX 网页仅作为嵌入式补充入口。

```text
Android 原生界面
  OasConsoleRepository / OasApiClient → OAS API 与日志 SSE
  RootfsProvisioner → 容器部署与升级
  ProotHost → 执行器校验、会话启动与回收
  特权服务 → 虚拟屏、截屏与触控
        ↓ 本机 proot / 回环接口
Ubuntu rootfs → OAS Python server → 调度进程 → 游戏任务
```

| 边界 | 当前实现 |
|---|---|
| 进程控制 | `/android/configs`、`/android/status`、`/android/start`、`/android/stop` |
| 业务 | `/{script}/tasks`、`/{script}/schedule`、任务参数接口、`/stats/{script}` |
| 实时日志 | `/logs/{script}/stream`，SSE `append.lines[].text` |
| 网页补充 | `/gui/`；不替代原生调度和设置页面 |
| 默认服务 | OAS 22288、OCR 22268、图像 22269、设备桥 22301；部署端口可配置 |

App 通过 `RuntimeConnection` 使用运行时描述的连接地址。控制请求携带 `X-Oas-Android-Token`；不要输出令牌或把鉴权配置写入公开证据。旧 `/api/v1/ws` 网关和 `/healthz` 说明不适用于当前 OAS 主链路。

proot 和 loader 从安装后的 nativeLibraryDir 执行；Python 在 rootfs 内。启动与部署前检查真实 ELF 和容器声明。会话 stdin 保持敞开；停止通过既有生命周期收回进程。取消守望协程必须传播 CancellationException，不能丢失仍存活的进程句柄。

OAS 日志实体在 `files/rootfs/opt/oas/log/`；按天 txt 与 `error/<script>_<timestamp>/` 保留原结构，兼容旧数字目录。启动器日志在 externalFiles/log 与 debug。日志页直接读取文件，所以容器未启动也应能查看历史记录。导出 ZIP 的规范结构为 `log/<relpath>`。

宿主更新、容器更新和 Python 热更各有边界。构建、签名、安装、重启与发布见 [发布通道](release-channel.md)。变更热层需要另一检出的审批与门禁。

## English

The [project contract](project-contract.md) defines ownership. Kotlin/Compose is the primary native control surface; OAS Python owns task business logic. Embedded OASX `/gui/` remains a supplementary entry.

OasConsoleRepository/OasApiClient use native OAS business APIs and log SSE. RootfsProvisioner deploys the container; ProotHost verifies executors and owns session lifecycle; the privileged service manages virtual display capture/input. OAS runs its scheduler and tasks inside Ubuntu through proot.

Process control uses `/android/configs`, `/android/status`, `/android/start` and `/android/stop`. Business routes include `/{script}/tasks`, `/{script}/schedule`, task arguments and `/stats/{script}`. Log SSE uses `/logs/{script}/stream` with `append.lines[].text`. Defaults are OAS 22288, OCR 22268, image 22269 and device bridge 22301; deployment settings may change ports. RuntimeConnection uses the described endpoint. App control requests carry X-Oas-Android-Token; do not disclose tokens. Old `/api/v1/ws` and `/healthz` descriptions do not describe this OAS path.

Executors run from nativeLibraryDir; Python runs inside rootfs. Verify real ELF architectures and the manifest before startup/deployment. Keep session stdin open and preserve the process handle during cancellation so shutdown can reclaim it.

OAS files live under files/rootfs/opt/oas/log, including daily txt and prefixed or legacy timestamp error scenes. Launcher logs use externalFiles/log and debug. Historical logs remain available without a running container; ZIP entries preserve log/<relpath>. Host updates, rootfs updates and Python hot updates are separate operations with separate approval/validation boundaries.
