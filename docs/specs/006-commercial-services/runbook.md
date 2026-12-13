# 006 三机复验

只用于现有项目内网环境。源码、签出目录与编译均留在 Windows，部署介质和按批次保存的原始证据在 L 盘的 qianyanIM-runtime。需要事先完成[项目初始化](../../environment.md)，保留 005 的正常演示实例和监控。以下命令从仓库根目录执行，三机演练必须串行。

## 前提与构建

1. 确认部署节点无本项目其他试验，检查当前发布清单与运行状态。保留已验证的 005 可执行包为运行目录下的 evidence/006/baseline/app005.jar，控制器按当前发布记录比对 SHA-256。兼容性回归还会读取 evidence/004/baseline/dist004。保留这些固定基线，不能用本次构建替换。
2. 在原始库做逻辑备份，恢复到空白演练副本，对账账号、会话、消息、参与者与事件。首次运行 compare_services.py 会在迁移副本不存在时执行恢复。已有迁移副本将保留最新数据，后续试验仅重新生成带有试验标记的成本对照副本。
3. 在 Windows 项目环境执行以下命令。任一命令失败时先定位原因。实际测试需检查数据库用例零跳过。

```powershell
. "$env:LOCALAPPDATA\qianyanIM\activate.ps1"
./deploy/preflight.ps1 -Probe
python -X utf8 deploy/services.py prepare
python -X utf8 deploy/verify-backend.py clean verify
python -X utf8 -m unittest discover -s deploy -p test_services.py
python -X utf8 deploy/build_services.py
npm.cmd --prefix web ci
npm.cmd --prefix web run build
npm.cmd --prefix web run test:send
npm.cmd --prefix web run test:sync
npm.cmd --prefix web run test:session
npm.cmd --prefix web run test:contacts
```

独立构建可在 build_services.py 后只写一个角色名，如 `messaging`。脚本从源码清单单独编译，无需其他服务的 JAR。输出位于 evidence/006/packages。打包前保留原始制品与摘要，升级时复核旧服务和新服务对同一份数据库契约的兼容性。聚合工程的测试输出供故障注入使用，正常包禁止混入测试类。

## 三机验证

在独立终端激活项目环境，设置 `$env:QY_SIX='1'` 后运行 `npm.cmd --prefix web run preview`，仅允许本机访问 5174。执行下列命令的终端也需要激活环境。控制器停止旧服务后才会启用候选进程。每个批次结束自动恢复原演示实例与监控。

```powershell
$env:QY_SIX='1'
$env:QY_ONLY=''
npm.cmd --prefix web run test:e2e
$env:QY_ONLY='services'
npm.cmd --prefix web run test:e2e
$env:QY_ONLY=''
python -X utf8 deploy/compare_services.py
./deploy/preflight.ps1 -ExerciseStop
```

- 完整回归和专项演练各使用空的合成数据库。失败时保留现场与 evidence/006 下的报告，核对后仅可用 `python -X utf8 tests/e2e/control.py cleanup` 清理专用 E2E 库。先确认 QY_SIX 为 1，演练实例已停止。
- 专项通过真实 HTTPS、WSS 以及测试专用的数据源故障点复验。分别观察登录失效、好友建聊中断、群服务不可用、会话故障、实时连接停止、消息进程提交前后中断。正常服务没有故障触发入口。
- 仅检查 Actuator 健康不足以确认依赖就绪。部署后用未签发的凭据请求各服务，必须返回 401。预热期只允许对 503 再试三次，异常放行、超时或持续不可用都应中断切换。测量时不重试业务操作。
- 成本试验需要运行中的 005 基线。用相同数据分别演练两种部署，核对迁移、回退、再升级以及六个角色逐一替换。保留消息的新旧版本只切换写者和兼容触发器，禁止恢复旧备份覆盖新消息。
- 若控制终端被意外关闭，保留 evidence/006/fleet.json。重新激活环境后用 `python -X utf8 deploy/fleet.py restore` 按记录停止演练实例并恢复监控与原实例。核对数据库访问角色、当前发布 ID、监控抓取和其他工作负载的指纹。停止专用预览，移除当前终端的 QY_SIX 与 QY_ONLY。原演示使用 5173 和已验证的 005 Web 产物。
