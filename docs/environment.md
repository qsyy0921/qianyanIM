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

数据机服务已启动，未设置开机自动启用。重启机器后可在数据机执行以下命令。停止时将 start 换成 stop，保留数据目录。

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

应用机重启后，先在 Windows 执行 `./deploy/preflight.ps1` 并检查数据服务，再执行 `python deploy/release.py restart`。此命令会中断正在运行的项目实例。应用没有开机自启。若发布失败，可用 `python deploy/release.py switch <实例名>` 切回已验证且数据库兼容的制品。核对授权、历史和双向发送后恢复演示。

应用机仅容器管理使用 sudo，独立运行时和状态路径分别为 `/opt/qianyanim-001`、`/run/qianyanim-001`。业务进程以 UID 1000 运行，无额外能力。容器共享宿主网络，使用项目专用监听端口，凭据目录只读挂载。原有 Docker 只用于只读健康核对。源码和镜像构建留在 Windows。普通开发工具缓存与容器构建缓存分开。

### 用两个账号体验社交核心

1. 在两个独立浏览器配置中注册并登录甲、乙。甲在「联系人」中输入乙的完整千言号并发起申请。乙同意后，双方进入同一段私聊。用第三个浏览器配置再次登录甲，可以观察未读同步，或从「设备」撤销这处登录。
2. 双方在各自的私聊「管理」中开启已读回执，再发送一条新消息。让乙在前台打开对话并读到底部，检查甲的发送状态。旧消息和群聊都不会补发回执。
3. 甲从「群聊」创建群，在「群管理」邀请乙。乙从「群聊」接受邀请。断开乙的网络，甲发送消息，乙恢复网络并打开群核对补拉。退出后不能重新查看群记录，再次加入也只看新消息。私聊拉黑不改变已经加入的群。
4. 在私聊或群聊的「管理」中试用置顶、免打扰和收起。点击「已收起」能找到原会话，再从「管理」移回。收到新消息也会自动恢复。免打扰保留行内未读，顶部总数排除该会话。
5. 用合成文本试发后在 120 秒内点本人消息的「撤回」，核对两端占位。最后试用「清空聊天记录」，只隐藏自己所有设备上截至确认位置的记录。服务端保留原文和重试身份，已下载的副本也可能留存。

## 复验顺序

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
