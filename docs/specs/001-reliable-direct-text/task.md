# 001　私聊文本可靠收发实施任务

2026-12-12 · **用户已批准实施任务，13 项任务已实施并验证**。依据[已批准的需求](spec.md)和[技术方案](plan.md)。逐项结果见[验收清单](checklist.md)。

## 执行顺序

先完成 T01，再尽早验证 T02 的独立容器运行条件。若容器受阻，T03 至 T10 可继续在独立测试环境完成。T11 开始要求三机实测。已有 JRE 探针只能证明基本通信，不能代替容器交付证据。

所有路径相对仓库根目录。源码、编译、镜像打包和测试驱动留在 Windows。新建项目目录同步写入各级 AGENTS.md。命令在[项目独立环境](../../environment.md)中执行，涉及 PostgreSQL 的 Maven 测试通过 `python deploy/verify-backend.py` 传入相同目标和测试筛选参数，确保使用独立库。连接队列测试另见 PeerTest。

## 第一阶段　先验证交付条件

### T01　建立可重复构建的工程

- **依赖**　无。关联 AC-10。
- **改动**　新增 `backend/pom.xml`、Java 入口、`web/package.json`、锁文件、`web/vite.config.ts`、`web/tsconfig.json` 和根目录 `.gitignore`。锁定方案中的补丁版本，排除本机配置、密钥和构建产物。
- **验证**　分别运行 `mvn.cmd -f backend/pom.xml clean verify`、`npm.cmd --prefix web ci`、`npm.cmd --prefix web run build`。应产生可启动的 Java 制品和静态页面。检查 Git 状态，仅出现预期项目文件。

### T02　验证独立容器运行方式与资源保护

- **依赖**　T01。关联 AC-09、AC-10、AC-16。
- **改动**　新增 `deploy/preflight.ps1`、`deploy/Containerfile` 和无密钥配置样例。记录两台 Linux 的既有业务健康、磁盘和配额基线。先复查应用机用户命名空间限制，再验证独立运行时和独立镜像存储。将构建输入、基础镜像摘要和制品校验值写入本次制品清单。
- **验证**　执行 `./deploy/preflight.ps1 -Probe`，用本机构建的最小镜像在新环境启动一次，读取实际 CPU、内存限制及就绪状态，再清理本次实例。预期应用上限 2 核、2 GiB，两台 Linux 各剩余至少 20 GiB 磁盘，原业务健康。运行条件不足时返回阻塞原因，禁止回落到旧项目的 Docker 环境。

### T03　建立数据库模型与恢复入口

- **依赖**　T01。关联 AC-02、AC-03、AC-05、AC-07、AC-10。
- **改动**　在 `backend/src/main/resources/db/migration/` 版本化创建账号、会话、参与者、对话计数、消息和 Outbox，落实两组消息唯一约束和事件唯一约束。新增 `deploy/database.ps1`，由数据机管理角色执行迁移，测试账号与对话仅用于隔离环境。
- **验证**　执行 `./deploy/database.ps1 -VerifyInIsolatedDatabase`。在空测试库执行两次迁移，检查版本、成员数与唯一约束。备份后恢复到另一隔离库，比对记录和约束。运行账号应能操作授权表且不能修改表结构。

## 第二阶段　打通发送、确认与历史读取

以下 Java 包位于 `backend/src/main/java/im/qianyan/`。对应测试位于 `backend/src/test/java/im/qianyan/`。涉及事务的测试使用独立 PostgreSQL 18 测试库，测试间隔离数据。

| 任务与依赖 | 文件和具体动作 | 验证操作与预期 | 对应验收 |
|---|---|---|---|
| T04 账号与访问边界，依赖 T03 | 在 `identity/` 实现登录、会话恢复、凭据摘要、Cookie、CSRF、来源校验和统一成员判定 | 运行 `mvn.cmd -f backend/pom.xml -Dtest=SessionAccessTest test`。甲乙身份正确，丙无权，未登录和失效会话被拒绝，伪造发送者字段无法切换身份 | AC-01、AC-08 |
| T05 可靠提交，依赖 T04 | 在 `messaging/` 实现 PUT、正文校验、对话行锁、幂等比较、消息与事件原子提交。区分明确未保存和结果未知 | 运行 `mvn.cmd -f backend/pom.xml -Dtest=MessageCommitTest test`。并发同标识只产生一条消息和一个事件，重试返回原序号，异文冲突，同文新标识可再发。回滚后无消息或事件 | AC-02、AC-03、AC-04、AC-05、AC-12、AC-13 |
| T06 历史与补拉，依赖 T05 | 在 `sync/` 实现按权限分页、固定本轮上界、返回已扫描游标并检查新增记录 | 运行 `mvn.cmd -f backend/pom.xml -Dtest=HistorySyncTest test`。跨页期间追加消息，原范围按序完整，下轮取到新增记录。丙读取失败，应用重启后历史仍在 | AC-06、AC-07、AC-08 |
| T07 通知与重放，依赖 T05 | 在 `delivery/` 实现 WSS 握手与订阅授权、会话失效关闭、事件租约、退避重试、隔离重放和每连接 64 条队列上限 | 运行 `mvn.cmd -f backend/pom.xml -Dtest=DeliveryTest test`。通知仅带对话及序号。模拟领取后中断，租约过期可恢复。慢端积压可控，失效和非成员连接无法继续订阅 | AC-01、AC-06、AC-07、AC-08、AC-14 |

## 第三阶段　让两个浏览器可靠收发

### T08　登录、页面与发送状态

- **依赖**　T04、T05。关联 AC-01、AC-02、AC-03、AC-04、AC-05、AC-08。
- **改动**　在 `web/src/session/`、`web/src/chat/` 实现同源登录、对话、消息列表、输入与重试。按账号和对话在 IndexedDB 保存发送身份及原文后再提交。页面展示待确认、已发送和明确失败，退出时清空当前视图。
- **验证**　执行 `npm.cmd --prefix web run test:send`。重开页面仍复用原标识，两次主动发送使用不同标识，写入本地失败时不发请求。切换账号后不可见上一账号数据。

### T09　增量同步与自动重连

- **依赖**　T06、T07、T08。关联 AC-03、AC-06、AC-07、AC-11、AC-15。
- **改动**　在 `web/src/sync/` 实现先订阅再补拉、心跳与断线提示、最多 5 秒退避、恢复网络立即重试和前台每 10 秒对账。用本地事务合并消息和待确认项、推进游标。
- **验证**　执行 `npm.cmd --prefix web run test:sync`。重叠页、重复通知、确认先于历史、历史先于确认均收敛到同一列表。模拟写入失败后游标不前移，重连补齐静默期间遗漏的最后一条。

### T10　补齐观测与可控故障

- **依赖**　T07、T09。关联 AC-03、AC-04、AC-08、AC-12、AC-13、AC-14。
- **改动**　在 `backend` 的 `observability/`、`web/src/sync/` 和 `tests/e2e/faults/` 增加脱敏关联、阶段耗时和测试专用故障控制。独立数据库读数区分提交前失败、已提交但应用未知、应用已知但浏览器未收到确认。客户端另测请求未到服务端。正式制品排除故障控制。
- **验证**　执行 `mvn.cmd -f backend/pom.xml -Dtest=TelemetryTest test`，并对照四个阶段的测试记录。相同意图重试只计一次成功提交，追踪可区分每次尝试，记录中找不到合成正文及凭据。缺少提交点证据时保留未验证状态。

## 第四阶段　三机集成和回退

### T11　交付独立实例与指标采集

- **依赖**　T02、T03、T10。关联 AC-09、AC-10、AC-14、AC-16。
- **改动**　新增 `deploy/verify-release.ps1`、`deploy/metrics/` 和 `web/vite.config.ts` 的同源代理配置。本机分别用两个干净目录和独立空缓存构建相同版本，校验后传递两个制品。应用机只读挂载凭据，数据机通过受限端点采集指标。
- **验证**　运行 `./deploy/verify-release.ps1 -BuildTwice`。第一实例写入测试消息，第二实例接替后能读到并回复。核对版本、实例标识、TLS、业务指标和配额。数据库上限 2 核、2 GiB，监控 0.5 核、512 MiB。

### T12　执行双浏览器故障演练

- **依赖**　T11。关联 AC-01 至 AC-09、AC-11 至 AC-15。
- **改动**　在 `tests/e2e/` 提供两个隔离浏览器上下文、丙的授权反例、实例替换及故障场景，在 `web/package.json` 提供 `test:e2e`。捕获双方页面、匿名发送标识、实际处理实例及提交记录。
- **验证**　运行 `npm.cmd --prefix web run test:e2e`。甲乙收发、越权拒绝和四个故障点均符合规格。乙恢复网络后 30 秒内自动显示有序的 10 条消息并能回复。确认丢失后更换实例再重试，原消息只有一条。恢复计时使用实际前台浏览器。

### T13　验证停止条件并汇总证据

- **依赖**　T12。关联 AC-10、AC-14、AC-16，汇总全量验收结果。
- **改动**　为 `deploy/preflight.ps1` 增加受控停止演练，在 `docs/performance.md`、`docs/interview.md` 和根目录 AGENTS.md 记录实际结果、取舍和已验证入口。敏感原始证据留在仓库外。
- **验证**　运行 `./deploy/preflight.ps1 -ExerciseStop`，仅调低本轮测试的负载停止阈值，确认停止新增负载。核对原有业务健康，验证新实例失败时能切回兼容制品并保留消息。对照 16 项标准逐项附证据，单独列出失败与未验证项。
