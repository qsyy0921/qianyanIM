# qianyanIM 项目协作指南

本文件适用于整个仓库。默认使用中文沟通和编写项目文档，代码标识符遵循所用语言的惯例。

## 目录与讨论记录

- 每个项目目录都必须有自己的 `AGENTS.md`，新建目录时同步创建，包括各级中间目录和每个功能规格目录。写明本目录职责、局部约束和验证方式，继承上级约定。移动或重命名目录时同步更新引用。
- 工作前从根目录到目标目录依次读取适用的 `AGENTS.md`。交付前检查所有新增项目目录是否覆盖。工具管理的元数据、外部依赖和自动生成的构建目录由相应工具维护。
- 每轮讨论有重要结论时，在同一轮更新 [docs 索引](docs/README.md)及相关正文。提炼技术选型、业务规则、难点、备选方案与取舍、失败路径、验证证据、面试追问以及商业化影响。结论变化时保留变更原因和替代关系。
- 讨论记录按已确认、建议、待决、实测标明状态。只归档与项目有关的信息，私有环境细节和凭据留在本机。

## 仓库与开发环境

- 本机容器的基础包、镜像、临时打包目录和构建缓存均在 L 盘，统一使用 `L:\qianyan\qianyanIM-runtime`，与源码分开。应用机的 sudo 仅授权本项目独立容器及其配额管理。

- GitHub 仓库为 [qsyy0921/qianyanIM](https://github.com/qsyy0921/qianyanIM)。
- 源码、工作树和构建保留在 Windows 本机。三台机器为 qianyanIM 单独准备工具链、依赖缓存、运行时、数据与凭据。禁止复用旧项目环境。远端只接收运行包、编译产物和必要的部署配置。参见[三机开发环境](docs/environment.md)。
- 本机 SSH 主机清单位于 `%LOCALAPPDATA%\qianyanIM\hosts.json`。连接凭据由当前 Windows 用户加密保存在同一目录，避免将凭据写入仓库、日志或对话输出。

## 项目目标

- 构建面向个人用户的完整社交即时通信产品，覆盖账号、好友、单聊、群聊、会话管理、离线消息和多端同步。
- 兼顾商业化运营、高并发与分布式系统研究。通过可复现的实验、故障分析和设计决策记录展示工程能力。
- 优先采用成熟组件。重点自主设计消息协议、连接管理、可靠投递、同步机制和群消息分发。

## 技术方向与决策

- 后端以 [Java](docs/decisions/0001-java.md) 为主语言，首版使用 [React Web 客户端](docs/decisions/0002-react-web.md)。按[已批准的 001 技术方案](docs/specs/001-reliable-direct-text/plan.md)采用 Java 25、Maven、Spring Boot 4.1 系列、Spring MVC、WebSocket、PostgreSQL 18 与 JDBC，前端使用 React 19、TypeScript 和 Vite。[006 六服务](docs/specs/006-commercial-services/plan.md)使用独立 Java 进程、共享 PostgreSQL 的受限角色、Spring JDBC、HTTPS 与事务 Outbox。独立 Netty 网关及消息队列按实测需求复审。
- 按 DDD（领域驱动设计）梳理业务语言、规则、数据归属与一致性边界，具体拆分参见 [领域设计草案](docs/architecture/README.md)。
- 开发采用 SDD（规格驱动开发），按 [规格流程](docs/specs/README.md)逐项明确需求、设计、任务和验收。功能规格及各阶段评审状态以对应功能目录为准。
- 区分已确认的需求、候选方案、设计目标和实测结果。讨论中的示例配置与性能数字仅供方案评估。
- 先明确模块职责和数据归属。引入独立服务、新语言或中间件时，说明它解决的具体问题、运维成本和验证方式。
- 架构讨论阶段先说明业务场景、关键约束和方案取舍。进入实现阶段后，优先交付可端到端验证的功能。

## IM 核心设计约束

- 区分服务端持久化确认、设备送达和用户已读。明确发送成功的持久化条件，以及该确认能承受的故障范围。
- 发送重试复用客户端消息 ID，服务端保证幂等。重复投递时，客户端按稳定的消息标识去重。
- 明确会话内排序规则。设备重连后应能发现并补齐遗漏消息，分别维护设备同步进度和用户阅读进度。
- 服务端校验身份、会话成员资格和消息可见范围。实时推送、历史查询与离线同步遵循一致的访问规则。
- 连接发送队列应有容量上限和过载处理策略。考虑慢客户端、热点群和集中重连对其他用户的影响。
- 日志和链路追踪优先使用消息 ID、请求 ID 等标识，避免记录消息正文、令牌和密钥。

## 验证与交付

- 修改前检查相关代码、文档和已有变更。保持改动聚焦，沿用仓库已有的构建与测试方式。
- 涉及消息链路时，按改动范围验证正常收发、确认丢失后重试、重复或乱序投递、断线补拉和多端同步。
- 压测分别报告在线连接数、消息写入量和实际投递量。记录硬件、运行时配置、消息大小、群规模、活跃比例、测试时长、延迟分位数、错误率和资源占用。
- 交付时说明改动、实际执行的验证及结果，明确尚未验证的部分。激活项目环境后，006 先运行 `python -X utf8 deploy/services.py prepare` 准备隔离测试库，再执行 `python -X utf8 deploy/verify-backend.py clean verify`，确认数据库测试跳过数为零。通过 `python -X utf8 deploy/build_services.py` 独立构建服务包。根 Maven 工程用于全量校验，禁止直接上线聚合 JAR。前端执行 `npm.cmd --prefix web ci`、`npm.cmd --prefix web run build`、`npm.cmd --prefix web run test:send`、`npm.cmd --prefix web run test:sync`、`npm.cmd --prefix web run test:session` 和 `npm.cmd --prefix web run test:contacts`。三机演练会替换项目实例，006 按[本轮复验](docs/specs/006-commercial-services/runbook.md)执行。005 基线按[复验顺序](docs/environment.md#复验顺序)执行。
