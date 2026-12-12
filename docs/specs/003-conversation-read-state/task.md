# 003 私聊会话与阅读状态 · 实施任务

2026-12-13 · **实施任务已获用户批准，进度见[实施记录](evidence.md)**。[验收清单](checklist.md)已按授权自动评审通过。[总需求](spec.md)、[总方案](plan.md)、三个子方案和 [ADR-0004](../../decisions/0004-read-progress.md) 已批准。本次一并审阅 [A 会话列表](a-conversation-list/task.md)、[B 本人未读](b-unread-sync/task.md)、[C 回执](c-read-receipts/task.md)。

## 交付顺序

共 22 项。T 负责公共工程和三机验证。每行从左到右执行，上一行完成后进入下一行。子任务的依赖列出直接前置项，避免多人分别修改同一份迁移或查询。

| 顺序 | 任务 | 这一步结束时能验证什么 |
|---|---|---|
| 1 | T01 → T02 | 002 基线可重复，v3 请求与隔离测试入口可用 |
| 2 | B01 → T03 | V005 一次建立基线、阅读行、回执约束和索引，旧制品无法误接新库 |
| 3 | B02 → B03 → C01 → C02 | 同一账号反序确认不回退，关系终止不会恢复旧授权 |
| 4 | A01 → C03 → A02 → A03 | 一次查询得到授权列表，切换、重排和迟到响应不串会话 |
| 5 | B04 → B05 → C04 | 实际滚动、焦点和同步状态决定本人阅读，授权范围决定标记 |
| 6 | T04 → A04 → B06 → C05 | 在隔离实例分批验证列表、跨端补齐、隐私与失败恢复 |
| 7 | T05 → T06 → T07 | 贯通验收、兼容回退、受控切换和证据归档 |

## 任务共用约定

本页 T02、T03、T04 所列 Python 文件未另注路径时位于 `deploy/`。从仓库根目录激活[本机项目环境](../../environment.md)。下列命令是实施时的验证入口。新文件、测试类及参数由首次使用它们的任务建立。先写相应失败用例，再实现和复验。每步保存命令、制品摘要、结果与脱敏证据，失败时保留现场，停止依赖该结果的任务。

- Java 文件以 `backend/src/main/java/im/qianyan/` 为根，测试放在 `backend/src/test/java/im/qianyan/`。文中“运行 Java `X,Y`”指 `python -X utf8 deploy/verify-backend.py "-Dtest=X,Y" test`，替换为所列类名，确认测试被发现、无失败且数据库用例零跳过。
- Web 文件以 `web/src/` 为根。“运行 Web `test:contacts`”指 `npm.cmd --prefix web run test:contacts`，其他脚本同理。浏览器场景通过 T04 接入 `npm.cmd --prefix web run test:e2e`，使用合成账号，每批最多三个独立登录。真实焦点、遮挡和网络恢复由浏览器验证。
- 每次新增项目目录同时创建本级 AGENTS.md。源码、构建和证据留在 Windows，容器临时文件、镜像和构建缓存位于 `L:\qianyan\qianyanIM-runtime`。远端仅接收制品与必要配置。演练会暂时替换项目实例，按[复验顺序](../../environment.md#复验顺序)在演示空闲时执行，故障与合成写入仅针对隔离库。

## T01 记录 002 基线

**依赖**　无。对应 E-04。

**动作**　检查工作树和未跟踪文件。记录当前 Web、应用包和配置摘要、活动实例、V001 至 V004 校验值、授权下限及旧库消息身份、参与者、序号和事件的汇总摘要。核对 [002 遗留项](../002-social-entry/evidence.md)，保存可复验的旧客户端。仅留本地脱敏证据。

**验证**　运行以下命令。探针健康，构建及测试通过，数据库用例无跳过。记录用例数量，区分原有 G-05 与新增失败。

```powershell
./deploy/preflight.ps1 -Probe
python -X utf8 deploy/verify-backend.py clean verify
npm.cmd --prefix web ci
npm.cmd --prefix web run test:send
npm.cmd --prefix web run test:sync
npm.cmd --prefix web run test:session
npm.cmd --prefix web run test:contacts
npm.cmd --prefix web run build
```

**基线修订 · 2026-12-13 自动评审通过**　T01 中数据库首个测试失败，复现栈为 Paramiko WindowsPipe.set 在通道关闭时写入失效套接字。将 T02 涉及的 `deploy/verify-backend.py` 转发修复提前到 T01，仅调整双向流的关闭顺序。要求独立运行 ApiContractTest 后再跑完整基线，G-01 核对零断流、数据库测试零跳过。保持 TLS、短期回环监听和目标库校验。

## T02 隔离测试数据并固定 v3 契约

**依赖**　T01。对应 E-01 至 E-04。

**动作**　调整 `deploy/database.py`、`verify-backend.py`、`DbFixture.java` 和 `DatabaseBoundaryTest.java`，将 Java 测试与浏览器测试分别限定到 003 专用库，在新的 Java 测试库 qianyanim_test003 和浏览器隔离库 qianyanim_e2e003 中先准备 V004 基线，B01 再升级。核对连接实际库名，保留 002 数据。调整 `identity/RequestBoundary.java`、`ApiErrors.java` 和 `session/api.ts`，显式选择 v2 或 v3。用 `tests/reading-contract.json` 共享样本，供 `ApiContractTest.java`、`session/api.test.ts` 和后续工作区测试读取。

**验证**　运行 `./deploy/database.ps1 -PrepareTestDatabase`、Java `DatabaseBoundaryTest,ApiContractTest`、Web `test:session`。模拟非目标库时在写入前拒绝。检查登录绑定、来源、请求头、错误码与 requestId、空值、超出 JS 安全整数的序号及非法十进制。旧接口契约不变，写入超时不自动重试。

## T03 校验升级与发布控制器

**依赖**　B01。对应 E-04。

**动作**　同步修改 `deploy/database.py`、`runtime.py`、`release.py`、`verify-release.py`、`test_release.py` 和 `tests/e2e/control.py`。区分 4/2 与 5/3，隔离库、候选清单与备份分版本保存。启动、重启、切换和回退均重读实际目标库下限、迁移校验值和制品摘要。测试控制器仅操作匹配的隔离实例，恢复前再次校验正常制品。

**验证**　执行 `./deploy/database.ps1 -VerifyInIsolatedDatabase` 和 `python -m unittest discover -s deploy -p "test_release*.py"`。在空库、002 副本和备份恢复库上核对重复迁移及数据摘要。模拟损坏校验值、未知下限、旧包、进程中断和候选未就绪。旧包不得接入 5/3，无兼容包则保持维护，迁移未提交仍可回到 4/2。

## T04 集成浏览器驱动、监控与兼容页面

**依赖**　T03、A03、B05、C04。对应 E-01 至 E-04。

**动作**　扩展 `tests/e2e/run.mjs`、`social.mjs`、`boundaries.mjs`、`control.py`、`faults/network.mjs`，新增 `tests/e2e/reading.mjs`。原用例显式选中对话再等连接。提供独立登录、共享标签、断线、截断回包、延迟快照、实例接替和同一观察时钟的计时方法。更新 `observability/Telemetry.java`、`TelemetryTest.java` 和 `main.tsx`，支持核对服务能力并提示刷新。保留 v2 收发、补拉和登录能力。

**验证**　重复 T01 命令，运行 Java `TelemetryTest,ApiContractTest`。在本机另开已激活终端运行 `npm.cmd --prefix web run dev`，以隔离实例运行 Web `test:e2e`，核对原 001、002 回归与 v2 补拉无阅读副作用。检查正式制品不含故障入口，日志和指标不含正文、账号清单、令牌、阅读轨迹或对方选择。已加载的旧页面仍需手动刷新，单独记录 G-05。

## T05 在三机隔离环境验证候选

**依赖**　A04、B06、C05。仅在错误清零与旧回执复活反例通过后测成本。

**动作**　调整 `deploy/verify-release.ps1`、`verify-release.py`，将候选的隔离演练与正式激活分开。先停止本机开发服务，按复验顺序重跑探针、测试库准备、隔离迁移、发布单测和 T01 全量构建测试。执行 `./deploy/verify-release.ps1 -BuildTwice -StageOnly`，保留两份独立构建和配套 Web 摘要。增加 `-VerifyStagedIsolated` 模式，顺序启动候选连接 002 升级副本，验证兼容接替及失败回退，不迁移演示库。

**验证**　运行 `./deploy/verify-release.ps1 -VerifyStagedIsolated`，本机在 web 目录执行 `node node_modules/vite/bin/vite.js preview` 提供已构建的静态资源，使用 `test:e2e` 完成以下场景。隔离测试结束恢复原兼容实例，核对演示库未变。记录 SQL 执行计划、扫描行数、锁等待、连接池、工作区请求量、字节数及各节点配额。已有业务异常或节点可用空间不足 20 GiB 即停止新增负载。

| 场景 | 任务 | 预期结果 |
|---|---|---|
| E-01 | A04、B05 | 乙丙交错来信，保留乙草稿，按最新消息重排，读完丙后总未读从 4 到 1 |
| E-02 | B06、C05 | 甲一读完后乙在 15 秒内见回执。甲二重连立即打开，30 秒内补齐十条各一次，未读为零 |
| E-03 | B03、B06、C01、C05 | 区分提交后丢包与撤销在先，拉黑后本人进度可保留，恢复好友不复活旧授权 |
| E-04 | B01、T03、T04 | 保留旧身份、顺序和权限，切换后首条来信只计一次。重启、重复初始化、换端均不误计，收发、重试、只读和撤销仍有效 |

## T06 受控切换演示环境

**依赖**　T05。对应 E-04。

**动作与验证**　复核候选与已测摘要一致。运行 `./deploy/preflight.ps1 -Probe`、`./deploy/database.ps1 -Migrate -Maintenance`。停写停旧实例后完成最终备份、临时库恢复及摘要比对，再提交 V005。运行 `./deploy/verify-release.ps1 -ActivateStaged`，在维护中核对 5/3、旧登录及历史、第三人拒绝、每段会话一条基线和两条初始状态、回执默认关闭。核对配套 Web 后放行，演示库不写测试消息。提交前失败可恢复 4/2，提交后仅允许兼容 5/3 的候选，状态不明先查库和实例，不用旧备份覆盖新写入。

## T07 复验与归档

**依赖**　T06。对应所有分项及贯通场景。

**动作与验证**　以已激活版本配套的 Web 静态包运行 `npm.cmd --prefix web run test:e2e` 和 `./deploy/preflight.ps1 -ExerciseStop`。确认合成写入仍限定在隔离库、结束后恢复正常制品、监控和原服务健康，清理本轮临时资源。在本目录新增 `evidence.md`，按分项和贯通场景记录实际结果、耗时与失败证据。更新后续验收清单及 `docs/README.md`、`environment.md`、`performance.md`、`interview.md`，分别说明通过、失败、未验证及商用前仍需测量的容量与恢复风险。
