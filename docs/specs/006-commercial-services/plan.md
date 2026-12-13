# 006 技术方案

2026-12-13 · 按授权自审通过。以[需求](spec.md)与 A 至 F 子方案为准。F-01 至 F-06 分别对应 A 至 F。F-07 由本机部署和验收控制器负责。

## 数据所有权和服务调用

Windows 上 Vite 同源入口按版本、路径分发 HTTPS 和 WSS。应用机部署六个独立 OCI 实例，从各自源码和共享契约独立编译 Spring Boot 产物、独立配置和进程。端口按 A 至 F 顺序配置，内部接口使用服务凭证、项目证书和按调用方划分的权限，限时限并发。外层不代理内部接口。生产包不装入故障类。版本不匹配时拒绝启动。身份、群资格服务不可达时拒绝受影响的访问。

PostgreSQL 18 共用一个物理事务库。每服务使用单独的受限角色，独立数据写权限。对外仅授予契约视图或指定函数执行权，禁直接操作他人私表。005 表布局保留，群阅读进度与个人清空的混合字段用不同写入口管控。只在隔离库安装契约，旧应用角色在六服务运行期间禁止写入。拒绝将连接池共享账号授予六个进程。

对资格变更与发言沿用同一对话行锁，登录、关系、对话、阅读按已有顺序核对。跨服务权威写入通过拥有方发布的数据库事务函数完成，包括创建对话、初始化个人阅读及清空。授权的远程预检不能代替事务锁后复核。好友同意时若建聊失败则回滚，客户端复用原意图。没有不可恢复的数据库与队列双写。代价是共享数据库故障域、服务契约升级需要兼容窗口。拆独立物理库前必须先证明顺序与撤权保证等价。

## 候选与依据

| 依据 | 适用部分与排除条件 |
|---|---|
| [Zanzibar，ATC 2019](https://www.usenix.org/conference/atc19/presentation/pang) | 内容变化与撤权有因果顺序。这里复用行锁与代次，不外推其跨地域性能 |
| [Slack 实时消息实践](https://slack.engineering/real-time-messaging/) 与 [Spring WebSocket](https://docs.spring.io/spring-framework/reference/web/websocket/server.html) | 将连接生命周期与持久消息分开，单写有界。小群试验复用现有 Spring WebSocket，独立 Netty 须有连接资源证据 |
| [数据库私有化](https://microservices.io/patterns/data/database-per-service.html) 与 [共享库代价](https://microservices.io/patterns/data/shared-database.html) | 采用独立角色与窄接口，保留一个物理集群以满足回退和原子性，锁竞争不可忽略 |
| [PostgreSQL 18 视图](https://www.postgresql.org/docs/18/sql-createview.html)、[函数](https://www.postgresql.org/docs/18/sql-createfunction.html)、[隔离](https://www.postgresql.org/docs/18/transaction-iso.html) | 受限写函数固定查找路径、撤销公共执行权，锁等待后重新读取资格。对照角色实测决定是否可用 |
| [事务 Outbox](https://docs.aws.amazon.com/prescriptive-guidance/latest/cloud-design-patterns/transactional-outbox.html) 与 [超时和重试](https://aws.amazon.com/builders-library/timeouts-retries-and-backoff-with-jitter/) | 从消息库异步发出可重复提示，通知确认仅表示处理提示。超时按租约退避，隔离项可重放，客户端定时核对。单消费端暂不承担 Kafka 集群运维 |
| [数据访问对照](../../interview.md#数据访问选型与取舍) | Spring JDBC 保留 005 基线。测试域实跑 MyBatis-Plus 和 PostgreSQL RETURNING，比较事务失败、耗时及维护量后决定。保留 SQL 自主权 |
| 现有三机部署和资源预算 | 固定地址清单、TLS HTTP 和 Prometheus 足以支持六个单副本。动态扩缩容后再评估注册中心、gRPC、路由缓存与分布式追踪。静态地址需随迁移同步更新 |

## 迁移与故障

基线固定 0b7afbd。先备份、恢复至专用副本并对账。停旧实例再启六服务，检查身份、旧记录、反例、消息事件和新写入。旧版本回退仅在所有新写者停止、释放独立权限并确认兼容后启动，与升级使用同一份最新数据。单角色替换核验其余进程。故障演练使用合成库，完成后恢复 005 和原监控。独立记录 CPU、内存、流量、存储及连接峰值。演练不做公开发布。
