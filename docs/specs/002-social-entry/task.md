# 002 从注册到好友私聊 · 实施任务

2026-12-12 · **用户已批准全部 23 项任务，已执行，验收结果见[清单](checklist.md)**。[验收清单](checklist.md)已批准。依据[已批准的需求](spec.md)、[总方案](plan.md)和 [ADR-0003](../../decisions/0003-direct-authorization.md)。本轮共 23 项，含本页 7 项集成工作及三个子项。批准范围包含下表所有任务。

| 任务入口 | 数量 | 完成后可以验证的行为 |
|---|---:|---|
| [A 注册与登录](a-registration/task.md) | 4 | 唯一注册、旧账号兼容、限额与切换账号 |
| [B 登录会话管理](b-sessions/task.md) | 4 | 同账号多处登录、撤销、前台退出与原意图核对 |
| [C 好友与私聊授权](c-friend-chat/task.md) | 8 | 建立和解除关系、并发发言、历史补拉与多对话隔离 |
| 本页 T01 至 T07 | 7 | 旧版基线、迁移、版本保护、三机贯通与复验 |

## 执行顺序

从左到右按阶段推进。同行从左到右是可执行顺序，具体前置依赖见任务正文。所有 002 验证目标均待实测。

| 阶段 | 任务 | 完成条件 |
|---|---|---|
| 1. 保留基线 | T01 → T02 | 保存原制品、历史摘要和测试结果，准备隔离验证入口 |
| 2. 建立数据与身份边界 | A01 → A02 → B01 → B02 → A03 → C01 | 账号、登录、关系表和授权入口可在隔离库验证 |
| 3. 先验证升级和回退限制 | T03 → T04 | 可重复迁移，遇到不兼容的旧实例时停止切换 |
| 4. 验证关系和消息的并发顺序 | C02 → C03 → C04 → C05 → B03 → C06 | 迟到写入、撤销、只读历史及旧连接均有确定结果 |
| 5. 接入页面和本地数据升级 | B04 → A04 → C07 → C08 | 账号隔离、主动核对和多对话切换在浏览器生效 |
| 6. 三机交付 | T05 → T06 → T07 | 兼容制品、真实双向收发、越权拒绝、故障与恢复证据完整 |

## 路径和验证约定

- 在 Windows 仓库根目录激活[项目环境](../../environment.md)。Java 源码、测试类分别相对 `backend/src/main/java/im/qianyan/`、`backend/src/test/java/im/qianyan/`，前端相对 `web/src/`，迁移相对 `backend/src/main/resources/db/migration/`。新增目录同时建立各级 AGENTS.md。
- 子任务的 **Java 验证**列列出测试类。以 `python -X utf8 deploy/verify-backend.py "-Dtest=AccountNameTest,PasswordsTest" test` 为例，替换引号内逗号分隔的类名。必须连到隔离库，检查实际运行数，跳过数为零。禁止把测试数据写入演示库。
- **Web 验证**按列出的命令在根目录执行。沿用 `test:send`、`test:sync`、`test:e2e`，T02 补充分区测试入口。2026-12-13 按实际测试入口合并了类名和脚本名，验收条件沿用批准版本。
- 先在受控测试中复现原行为或缺失能力，再实现并复测。并发场景通过测试事务屏障确定提交顺序，不靠随机等待。保留失败批次和修复后的独立证据，单项测试不能替代贯通验收。

## T01 固化 001 基线

**依赖**　无。关联 E-04。

**动作**　检查 Git 状态、工作树及未跟踪源码，在 L 盘仓库外记录源码清单与摘要、当前应用制品和活动实例、迁移版本、旧对话成员与消息身份摘要、序号及事件总量。核对 [001 验收记录](../001-reliable-direct-text/checklist.md)。执行本阶段只读基线检查时不替换当前实例。

**验证**　运行 `./deploy/preflight.ps1`、`python -X utf8 deploy/verify-backend.py clean verify`、`npm.cmd --prefix web ci`、`npm.cmd --prefix web run build`、`npm.cmd --prefix web run test:send`、`npm.cmd --prefix web run test:sync`。记录工具版本和测试数，确认环境健康、构建成功、数据库测试无跳过。已有偏差单独记录并定位。

## T02 建立隔离入口和共用协议

**依赖**　T01。关联 E-01 至 E-04。

**动作**　调整 `deploy/database.py`、`database.ps1`、`verify-backend.py` 与 `DbFixture.java`。为 002 建立独立测试库，限制目标库名，明确演示库禁用测试模式。按已存在的迁移版本准备夹具。改造 `ApiErrors.java`、`identity/RequestBoundary.java`、`session/api.ts` 与 `web/package.json`。新增 v2 请求与错误契约、会话绑定、序号字符串校验和会话、联系人测试脚本。新入口与原 001 驱动在切换前分别测试。

**验证**　运行 `./deploy/database.ps1 -PrepareTestDatabase` 及 Java 验证 `DatabaseBoundaryTest,ApiContractTest`。执行 `npm.cmd --prefix web run test:session`。误指演示库时任何迁移或测试写入前即拒绝。请求标识可关联，非法来源、错误会话绑定和不合法序号被拒绝，超时不会自动重放写入。后续版本脚本加入后再次准备隔离库。

## T03 在隔离库演练迁移与恢复

**依赖**　A03、B02、C01。关联 A-AC-06、B-AC-04、C-AC-12、E-04。

**动作**　扩展 `deploy/database.py` 的验证路径。依次覆盖空库、含旧数据的副本、重复初始化、备份恢复、删除关系后再次迁移。先完成 V001 和必要种子，再执行 V002 至 V004。替换固定单版本断言，逐项核对校验值、外键、权限和原记录。注入账号规范化碰撞、异常成员数和重复用户对，各自应中止切换。

**验证**　执行 `./deploy/database.ps1 -VerifyInIsolatedDatabase`。四个版本各一次，恢复前后账号、过期时间、消息身份、序号及事件摘要一致，第三人未获权，已删除关系未复活。异常样本被明确拒绝，应用角色无建表权限，临时库清理完成。

## T04 保护启动、切换和回退路径

**依赖**　T03。关联 E-04。

**动作**　改造 `deploy/release.py`、`runtime.py`、`verify-release.py`、`verify-release.ps1` 和 `tests/e2e/control.py`。制品清单标明支持的结构版本及权限模式。控制器在启动、重启、人工切换和自动回退前核对兼容下限及制品摘要。下限丢失、异常或不兼容时禁止启动。正常启动先检查数据库和新授权，再放行。同步更新项目健康探测中的旧业务路径。

**验证**　新增并运行 `python -m unittest discover -s deploy -p "test_release*.py"`。模拟首次启动、旧制品、就绪失败、兼容回退和控制器中断。旧版不得收到启动指令。无兼容实例时停留在维护状态，确保测试未操作真实服务。T07 再做隔离实例演练。

## T05 整合驱动、观测和正式构建

**依赖**　T04、A04、B04、C07、C08。关联 E-01 至 E-04。

**动作**　升级 `tests/e2e/run.mjs`、`control.py`、`faults/network.mjs` 及 `deploy/verify-release.py` 的业务协议与字符串序号处理。保留 001 断言和故障阶段。新增 `tests/e2e/social.mjs` 串联三份子规格。扩展 `observability/Telemetry.java` 和浏览器计时，关联请求、操作、实例与结果，采集授权失效、列表收敛、限额、过期版本拒绝、锁等待与连接池占用。更新 `deploy/metrics/prometheus.yml` 的必要配置，保留监控自身的接口版本。

**验证**　重跑 T01 全部构建、测试命令和新增的 `test:session`、`test:contacts`。补做 Java 验证 `TelemetryTest,ApiContractTest`。核对正式包和前端静态制品不含故障、调时或事务屏障入口。业务 v1 写入及握手被拒，旧页面提示升级。测试流量与正式配置分离，日志及指标无敏感测试标记。

## T06 三机切换与兼容性验证

**依赖**　T05。关联 E-04。

**动作**　在[原环境约束](plan.md)内执行。先验证备份可恢复、旧制品可定位、维护模式有效，停旧写与旧实例。保存最后一份数据摘要和备份，迁移后先保持维护状态。在开放 002 写入前持久化最低兼容版本。将双构建入口分为候选构建和受控激活，避免旧脚本在校验完成前写入。Windows 本机容器文件始终保存在 L 盘，远端只接收制品与配置。

**验证**　依次执行 `./deploy/preflight.ps1`、`./deploy/verify-release.ps1 -BuildTwice -StageOnly`、`./deploy/database.ps1 -Migrate -Maintenance` 和 `./deploy/verify-release.ps1 -ActivateStaged`。检查两次独立构建的摘要和两个实例的顺序接替。旧记录不变、旧登录可核验、原第三人仍被拒绝、两个新制品均可读写后才能结束维护。任何前置验证失败都停止切换。写入开放后只允许兼容回退或向前修复。

## T07 贯通场景与证据归档

**依赖**　T06。关联全部分项及 E-01 至 E-04。

**动作与验证**　在 Windows 启动新版 Web，运行 `npm.cmd --prefix web run test:e2e` 和 `./deploy/preflight.ps1 -ExerciseStop`。按批次分开保存 001 回归和 002 分项及贯通结果。三机验证最多同时三个独立登录。使用隔离合成账号测试关系变化，保留原演示关系和历史。回退故障、受控时间及并发屏障仅在隔离环境启用。

| 场景 | 对应任务 | 必须看到的结果 |
|---|---|---|
| E-01 | A04、C03、C07、C08 | 两名新用户自主成为好友并双向聊天，乙断网后恢复，10 条各一次且顺序正确，在线与补齐两个终点的较晚者不超过 30 秒，回复成功 |
| E-02 | B02、B03、B04、C06 | 三个登录中撤销指定登录，旧凭据立即拒绝，正常网络前台 15 秒内退出，其余登录仍可收发 |
| E-03 | C04、C05、C06、C08 | 两种提交顺序均有独立数据库读数，原结果可核对，未提交旧请求在重新加好友后也不能入库 |
| E-04 | T03、T04、T06 | 重复初始化、旧版回退拒绝、兼容实例接替及 001 消息回归有证据，没有新增越权或重复记录 |

清理本轮临时资源并恢复正常制品，核对既有服务健康和配额。更新 `docs/README.md`、`environment.md`、`performance.md`、`interview.md` 及后续验收文档，区分通过、失败和未验证。禁止以单元测试通过推断三机验收结果。
