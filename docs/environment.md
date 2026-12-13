# 三机独立开发环境

2026-12-12 · 初始环境实测。源码、Git 工作树、Java 编译和前端构建都在 Windows 开发机。两台 Ubuntu 只接收运行包、编译产物和必要配置。各节点沿用宿主操作系统和系统管理工具，项目工具链、数据库、监控实例、凭据与数据均单独建立。

## Windows 开发机

在项目根目录打开 PowerShell，执行以下命令。首行仅激活当前终端，关闭终端后退出。IDE 需单独选择同一套项目 JDK、Maven 和 Node。

```powershell
. "$env:LOCALAPPDATA\qianyanIM\activate.ps1"
Get-Command java, javac, mvn.cmd, node, npm.cmd | Select-Object Name, Source
mvn.cmd -version
node --version
npm.cmd --version
```

| 项目专用目录 | 内容 |
|---|---|
| `%LOCALAPPDATA%\qianyanIM\dev-001` | Temurin JDK 25.0.5.1+2、Maven 3.9.16、Node.js 24.24.0、npm 11.21.3 |
| 该目录下的 `maven-home`、`maven-repo`、`npmrc`、`npm-cache`、`npm-global` | 独立设置、本地仓库与缓存 |
| 该目录下的 `probe` | 本地环境验证样例，独立于业务源码。Maven 编译通过，React 19.3.1 服务端渲染样例通过 |
| `L:\qianyan\qianyanIM-runtime` | 本机容器的所有文件。基础包在 `cache`，独立构建工作区与空缓存放 `tmp`，OCI 包、配置和校验清单在 `releases`，验收记录在 `evidence`，活动实例名在 `current` |

本地 Git 分支为 main，origin 对应项目 GitHub 仓库。初始化不包含提交和发布。正式依赖版本以评审后的工程清单和锁文件为准。

## Ubuntu 节点

两个节点均使用各自用户目录下的 `~/.local/share/qianyanIM/dev-001`。目录权限为 0700，应用连接凭据文件为 0600。主机和账号从本机私有清单读取。

| 角色 | 实测状态 | 管理入口 |
|---|---|---|
| 应用 | 项目专用 runc，Ubuntu Base 和 Temurin JRE 25 的只读根文件系统，单个 Java 实例，2 核、2 GiB、256 个进程上限 | 在 Windows 使用 `python deploy/release.py restart` 重建当前实例 |
| 数据 | Ubuntu PostgreSQL 18.7 独立集群、库与角色。服务上限 2 核、2 GiB | 用户服务 `qianyanim-001-pg.service` |
| 观测 | 数据节点上的 Prometheus 3.17.0，仅监听本机回环地址，每 5 秒采集自身和带认证的应用指标。服务上限 0.5 核、512 MiB | 用户服务 `qianyanim-001-metrics.service` |

数据机的两个用户服务已加入开机启动目标。需要手动恢复时可在数据机执行以下命令。停止时将 start 换成 stop，保留数据目录。

```bash
systemctl --user start qianyanim-001-pg.service qianyanim-001-metrics.service
systemctl --user is-active qianyanim-001-pg.service qianyanim-001-metrics.service
curl -fsS http://127.0.0.1:19090/-/ready
```

数据库仅允许应用节点使用项目受限账户经 TLS 连接，应用校验服务端证书与地址。管理操作通过数据机本地用户套接字完成。测试证书有效期 365 天，轮换时同步更新应用信任文件和数据机证书，并重做跨机验证。

## 运行内部演示

2026-12-13 · [005 切换记录](specs/005-conversation-management/evidence.md)。当前使用数据库 V007、授权下限 5、Web 工作区 v5。兼容回退只使用已核对摘要的 7/5 制品。升级 004 页面遇到提示后刷新一次。

**从 001 升级时，请手动刷新原有标签页。** 旧页面收到 HTTP 426 时会显示通用连接错误。不要在旧页反复提交。刷新后登录原账号，在原对话中核对没有好友版本的待确认项。

在本机项目根目录激活上述环境。内部演示已开启注册。千言号为 5 至 24 位，以字母开头，密码至少 15 个字符且不超过 72 个 UTF-8 字节。注册后主动登录，用完整千言号查找朋友，对方明确同意后开始聊天。新账号无权查看原演示历史。应用运行时，直接访问 [千言](http://localhost:5173)。若本地页面没有启动，运行下面的命令。一个 Chrome 普通窗口与一个无痕窗口可分别登录 `alice` 和 `bob`，`charlie` 只用于权限反例。第二个普通标签页会共享同一枚 Cookie。

```powershell
python deploy/demo.py
npm.cmd --prefix web run dev
```

第一条命令只在当前 Windows 用户下显示本地演示账号窗口。关闭窗口后启动前端。也可在构建后进入 web 目录执行 `node node_modules/vite/bin/vite.js preview`。固定使用 localhost。浏览器到本机代理仅走回环 HTTP 和 WS，代理到应用走 HTTPS 和 WSS，使用项目证书验证应用地址。外部上线前需为浏览器入口配置 HTTPS 和 WSS。不要把开发代理开放到局域网。

应用机重启后先检查下文的自动恢复状态。如果未能自动恢复，在 Windows 执行 `./deploy/preflight.ps1` 并检查数据服务，确认没有维护或演练后再执行 `python deploy/release.py restart`。此命令会中断正在运行的项目实例。若发布失败，可用 `python deploy/release.py switch <实例名>` 切回已验证且数据库兼容的制品。

应用机仅容器管理使用 sudo，独立运行时和状态路径分别为 `/opt/qianyanim-001`、`/run/qianyanim-001`。业务进程以 UID 1000 运行，无额外能力。容器共享宿主网络，使用项目专用监听端口，凭据目录只读挂载。原有 Docker 只用于只读健康核对。源码和镜像构建留在 Windows。普通开发工具缓存与容器构建缓存分开。

### 三机自动恢复

2026-12-13 · **已配置**。仅恢复日常 005 演示。006 是隔离验收环境，不随主机启动。

| 节点 | 启动与故障处理 | 核对方式 |
|---|---|---|
| Windows 开发机 | 用户选择登录后启动。计划任务 `qianyanIM-005-Web` 用当前普通用户运行归档的 005 Web，仅监听 localhost。每分钟补启动一次，已运行时忽略新触发 | `Get-ScheduledTask -TaskName qianyanIM-005-Web`，访问 [千言](http://localhost:5173) |
| 应用机 | systemd 的 multi-user.target 启动当前发布对应的独立 OCI 容器。每次启动检查配置与 JAR 摘要。进程退出后等待 10 秒重试，仍受原有配额约束 | `systemctl list-units 'qianyanim-001-qy001-*.service'`，再检查应用健康和实际登录 |
| 数据机 | 已核对 Linger=yes，项目 PostgreSQL 和 Prometheus 通过用户级 default.target 随系统启动，异常退出后 5 秒重试 | `systemctl --user is-enabled qianyanim-001-pg.service qianyanim-001-metrics.service`，再核对 is-active 和监控抓取 |

**维护注意事项**。Windows 登录前、注销后不会提供本机 Web。需临时停用时，先用 Disable-ScheduledTask 禁用上述任务，再用 Stop-ScheduledTask 停止，恢复时用 Enable-ScheduledTask 和 Start-ScheduledTask。手动预览前先停止托管实例，避免重复占用端口。

在新开发机恢复同一配置时，先准备配套 005 静态包和项目 Node 环境，在仓库根目录激活后执行下列命令。当前机器已注册，无需重复创建。任务只以登录用户的普通权限运行，启动参数不包含用户凭据。

```powershell
$user = [Security.Principal.WindowsIdentity]::GetCurrent().Name
$folder = (Resolve-Path web).Path
$archive = 'L:\qianyan\qianyanIM-runtime\evidence\006\baseline\dist005'
if (!(Test-Path "$archive\index.html")) { throw '缺少 005 页面' }
$action = New-ScheduledTaskAction -Execute (Get-Command node.exe).Source -WorkingDirectory $folder -Argument "node_modules/vite/bin/vite.js preview --outDir $archive --host localhost --strictPort --port 5173"
$login = New-ScheduledTaskTrigger -AtLogOn -User $user
$retry = New-ScheduledTaskTrigger -Once -At ((Get-Date).AddMinutes(1)) -RepetitionInterval (New-TimeSpan -Minutes 1)
$identity = New-ScheduledTaskPrincipal -UserId $user -LogonType Interactive -RunLevel Limited
$settings = New-ScheduledTaskSettingsSet -StartWhenAvailable -ExecutionTimeLimit ([TimeSpan]::Zero) -RestartCount 100 -RestartInterval (New-TimeSpan -Minutes 1) -AllowStartIfOnBatteries -DontStopIfGoingOnBatteries -MultipleInstances IgnoreNew
Register-ScheduledTask -TaskName 'qianyanIM-005-Web' -Action $action -Trigger @($login,$retry) -Principal $identity -Settings $settings
```

应用机的[安装工具](../deploy/boot.py)仅为已核验、正在运行的正常 005 制品安装专用单元，保留只读凭据挂载。已安装的实例无需重复安装。[发布控制器](../deploy/release.py)在计划停服和 006 演练时禁用对应单元，恢复同一已托管实例时重新启用。若换成新发布编号，需先核对兼容性，再为新编号执行一次 `python -X utf8 deploy/boot.py install`。数据机用 `systemctl --user add-wants default.target qianyanim-001-pg.service qianyanim-001-metrics.service` 建立启动依赖。

**实测**。Windows 单靠失败重试未能在观察窗口内恢复，增加每分钟触发后，结束预览进程至页面恢复约 21 秒。应用容器收到退出信号后 18.7 秒内启动新进程并通过健康检查。计划停服等待 12 秒未误启动，恢复后启动依赖重新生效。数据机两个服务均启用且运行中。登录、列表、50 条连续历史、实时订阅和心跳通过，两个监控目标在线，待投递事件为 0。本次未重启整机、注销 Windows 或强制中断数据库。

### 005 重启恢复记录

2026-12-13 · **实测**。应用机重启后 SSH 可达，应用实例未运行，监控显示应用离线。数据库与监控进程正常，无需重启。先按上文校验当前发布和项目配额，确认无隔离演练后恢复原 005 实例。本机 Web 也未运行，从根目录激活环境后用以下命令启动配套的归档页面。

```powershell
$env:QY_SIX='0'
npm.cmd --prefix web run preview -- --outDir L:/qianyan/qianyanIM-runtime/evidence/006/baseline/dist005 --host localhost --port 5173 --strictPort
```

首页与归档版本一致，静态资源、登录、会话列表、WebSocket 订阅与心跳通过。历史查询返回 50 个不同消息 ID，序号从 1 连续到 50。待投递事件为 0，应用和监控自身均在线。仅退出本次测试登录，未向已有会话发送测试消息。此次恢复未变更开机自启或异常重启策略。

### 用两个账号体验社交核心

1. 在两个独立浏览器配置中注册并登录甲、乙。甲在「联系人」中输入乙的完整千言号并发起申请。乙同意后，双方进入同一段私聊。用第三个浏览器配置再次登录甲，可以观察未读同步，或从「设备」撤销这处登录。
2. 双方在各自的私聊「管理」中开启已读回执，再发送一条新消息。让乙在前台打开对话并读到底部，检查甲的发送状态。旧消息和群聊都不会补发回执。
3. 甲从「群聊」创建群，在「群管理」邀请乙。乙从「群聊」接受邀请。断开乙的网络，甲发送消息，乙恢复网络并打开群核对补拉。退出后不能重新查看群记录，再次加入也只看新消息。私聊拉黑不改变已经加入的群。
4. 在私聊或群聊的「管理」中试用置顶、免打扰和收起。点击「已收起」能找到原会话，再从「管理」移回。收到新消息也会自动恢复。免打扰保留行内未读，顶部总数排除该会话。
5. 用合成文本试发后在 120 秒内点本人消息的「撤回」，核对两端占位。最后试用「清空聊天记录」，只隐藏自己所有设备上截至确认位置的记录。服务端保留原文和重试身份，已下载的副本也可能留存。

## 006 隔离复验

当前分支使用[六服务复验步骤](specs/006-commercial-services/runbook.md)。聚合 Maven 工程只用于编译检查和实库测试，独立包由 build_services.py 构建。验证期间停用正常演示，六服务与 005 不能同时运行。迁移、故障演练和测试分别使用三个专用数据库，另有同数据成本对照副本。恢复原演示后，监控目标应回到原来的单应用实例。

## 复验顺序

以下为 005 基线版本的历史步骤，仅在配套的 005 源码与制品上执行。

控制脚本依赖现有 Windows 用户的本机清单、DPAPI、SSH 主机信任、Python 及其 paramiko、pywin32、bcrypt、cryptography 和 requests 依赖。浏览器使用已安装的 Chrome。完整复验会切换实例、暂时中断连接并写入合成消息，在演示空闲时执行。保留历史及待确认项。

```powershell
./deploy/preflight.ps1 -Probe
./deploy/database.ps1 -PrepareTestDatabase
./deploy/database.ps1 -VerifyInIsolatedDatabase
python -m unittest discover -s deploy -p "test_release*.py"
python -X utf8 deploy/verify-backend.py clean verify
npm.cmd --prefix web ci
npm.cmd --prefix web run test:send
npm.cmd --prefix web run test:sync
npm.cmd --prefix web run test:session
npm.cmd --prefix web run test:contacts
npm.cmd --prefix web run build
./deploy/verify-release.ps1 -BuildTwice -StageOnly
./deploy/verify-release.ps1 -VerifyStagedIsolated
# 用配套 Web 包执行一次隔离 test:e2e，结束后核对恢复结果。
# 核对两份候选摘要与隔离恢复结果后，在维护时段执行以下两步
./deploy/database.ps1 -Migrate -Maintenance
./deploy/verify-release.ps1 -ActivateStaged
# 另开已激活的终端启动前端，再执行
npm.cmd --prefix web run test:e2e
./deploy/preflight.ps1 -ExerciseStop
```

后端脚本临时转发到专用测试库并调用 Maven。仅执行 Maven 时缺少测试连接参数会跳过数据库用例。Java 测试使用独立的 005 测试库，浏览器故障演练通过 OCI 环境配置指向另一专用副本。维护命令停写并在数据机本地做最终备份，恢复到临时库验证后才升级。从 V004 起校验数据库版本和授权下限，V005 只允许 5/3 制品，V006 仅允许 6/4，V007 仅允许 7/5。部署中断先看当前实例、迁移版本和下限，优先修正后继续激活兼容候选，禁止旧备份覆盖新写入。双构建脚本为两个空目录各自下载 Maven 依赖，复用已校验的基础包。端到端脚本从测试类生成一次性故障包，结束后切回正常构建。如测试进程被外部中断，在项目根目录执行 `python tests/e2e/control.py restore` 并检查采集状态。

## 初始探针记录

- Linux 直接访问外部下载源受限。运行包经 Windows 下载，按发布方校验值或 Ubuntu 包索引核对，上传后再次比较 SHA-256。后续优先按同样路径分发产物。
- Windows 用新 Maven 和 JDK 编译独立探针，应用机在 1 核、512 MiB 限额下执行。通过 PostgreSQL JDBC 42.7.11 校验 TLS 1.3、临时表写入、读取和提交。Windows 收到探针 HTTP 200。临时表随提交释放，业务表数为 0。
- Prometheus 就绪且自身采集结果为 1。初始验证前后两台机器已有容器的运行 ID 集合一致。正式应用、业务指标和独立容器运行环境的验收见 [001 方案](specs/001-reliable-direct-text/plan.md)。

## 隔离演练排错

复验开始前留存最近一次验收的静态目录。005 的旧版提示测试使用 L 盘容器目录中的 `evidence/004/baseline/dist004`。这份归档由 004 的两次独立构建共同校验，禁止将真实 Cookie、终端日志或登录文件放入静态目录。

- `-BuildTwice -StageOnly` 在两个独立目录构建并登记同一应用摘要和 Web 摘要。`-VerifyStagedIsolated` 先备份再恢复副本，两份候选依次启动，核对数据和阅读结果。只有全套隔离回归通过且摘要仍一致，才允许维护切换。
- 端到端测试期间必须固定同一组 JAR、测试类、Web 静态包与部署控制器。开发下一版可以使用独立临时构建副本，测试库分开。不要在正在跑故障演练的目录执行清理或重新编译，避免一次性故障包缺少测试类。
- 浏览器驱动正常结束会恢复原实例并清理本次隔离库。失败保留证据。确认原兼容实例已恢复后，可用 `python -X utf8 tests/e2e/control.py cleanup` 清理当前版本的合成库。若维护已经提交新迁移，禁止用旧包启动新库。
- 完整回归不要设置 QY_ONLY。只复测指定场景时，在当前终端设置 `$env:QY_ONLY='groups'` 或 `$env:QY_ONLY='personal'`，完成后用 `Remove-Item Env:QY_ONLY` 取消。专项通过仍需核对完整回归结果。
