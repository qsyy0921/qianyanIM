# qianyanIM 项目手册

2026-12-13 · **006 六服务已完成三机隔离验收，内部演示已恢复 005**。[验收记录](specs/006-commercial-services/evidence.md) · [重跑步骤](specs/006-commercial-services/runbook.md) · [成本对照](performance.md#006-等配额小样本对照)

Java 与 React Web 已实现[社交核心](product.md#基础功能目标)。[打开千言](http://localhost:5173) · [双账号试用](environment.md#用两个账号体验社交核心) · [三机回归与版本切换](specs/005-conversation-management/evidence.md)

003 的需求、技术方案及任务获用户批准。从 003 清单到 005，用户授权本轮基础功能各 SDD 阶段自动评审。评审与实测分别记录。003 [三机验收](specs/003-conversation-read-state/evidence.md)和 004 [三机验收](specs/004-small-groups/evidence.md)均通过。

2026-12-13 · **002 历史验收结果**。[验收清单](specs/002-social-entry/checklist.md)共 40 项，39 项通过。G-05 的旧页面提示未通过，已打开的 001 页面需手动刷新。见[三机实测与取舍](specs/002-social-entry/evidence.md)。[004 到 005 的实际升级提示](specs/002-social-entry/evidence.md#后续版本的升级提示)已通过专项验证。001 已完成三机验收。[启动演示](environment.md#运行内部演示) · [验收证据](specs/001-reliable-direct-text/checklist.md)

产品面向个人用户，目标是交付一款可独立运营的社交 IM。用真实的消息收发、故障恢复和大群负载研究高并发与分布式系统。后端以 **Java** 为主，优先使用成熟基础设施，团队掌握消息语义、路由、投递与同步规则。

| 想回答的问题 | 入口 | 当前状态 |
|---|---|---|
| 006 验收后优先做什么？ | [007 容量与延迟实验建议](performance.md#007-容量与延迟实验建议) | 建议先定位发送确认变慢的原因，再测长连接、群聊与重连。待评审 |
| 现在如何应用 DDD，业务服务拆分到哪一步？ | [六服务架构](architecture/README.md#006-六服务部署边界) | 005 演示保留模块化单体，006 在隔离环境运行六个服务 |
| 消息提交为什么用 Spring JDBC，何时考虑 MyBatis-Plus？ | [数据访问选型与取舍](interview.md#数据访问选型与取舍) | 006 对照后沿用 Spring JDBC，MyBatis-Plus 仅在测试使用 |
| 按个人社交业务如何拆分微服务、复核技术选型？ | [006 总需求与六项业务边界](specs/006-commercial-services/spec.md) | [设计](specs/006-commercial-services/plan.md) · [任务](specs/006-commercial-services/task.md) · [清单](specs/006-commercial-services/checklist.md) 贯通与分项共 24 项通过，[三机验收记录](specs/006-commercial-services/evidence.md) |
| 005 在现有三机配额下能承载多少活跃会话？ | [单实例容量基线建议](performance.md#005-单实例容量基线建议) | [等配额小样本对照](performance.md#006-等配额小样本对照)已完成，容量上限未测 |
| 读完后另一台电脑还会提醒吗？好友能看到我已读吗？ | [003 总览](specs/003-conversation-read-state/spec.md) · [会话列表](specs/003-conversation-read-state/a-conversation-list/spec.md) · [个人未读与同步](specs/003-conversation-read-state/b-unread-sync/spec.md) · [回执隐私](specs/003-conversation-read-state/c-read-receipts/spec.md) | 分项及贯通验证通过 |
| 清空与撤回分别影响哪些人？ | [005 会话管理](specs/005-conversation-management/spec.md) | [方案](specs/005-conversation-management/plan.md) · [任务](specs/005-conversation-management/task.md) · [清单](specs/005-conversation-management/checklist.md) 按授权自审通过，[全量回归及切换后复验](specs/005-conversation-management/evidence.md)通过 |
| 群成员能看见哪些历史，移除与发言如何排序？ | [004 小群](specs/004-small-groups/spec.md) · [方案](specs/004-small-groups/plan.md) · [任务](specs/004-small-groups/task.md) · [验收](specs/004-small-groups/checklist.md) | [验收通过](specs/004-small-groups/evidence.md) |
| 003 如何保留各端历史、计算未读并阻止旧回执复活？ | [总方案](specs/003-conversation-read-state/plan.md) · [列表](specs/003-conversation-read-state/a-conversation-list/plan.md) · [多端同步](specs/003-conversation-read-state/b-unread-sync/plan.md) · [回执](specs/003-conversation-read-state/c-read-receipts/plan.md) · [ADR-0004](decisions/0004-read-progress.md) | 已实施 |
| 003 怎样分步开发，何时可以切换演示环境？ | [总任务与顺序](specs/003-conversation-read-state/task.md) · [列表](specs/003-conversation-read-state/a-conversation-list/task.md) · [未读](specs/003-conversation-read-state/b-unread-sync/task.md) · [回执](specs/003-conversation-read-state/c-read-receipts/task.md) | 22 项任务已实施 |
| 003 如何验证阅读、隐私和升级安全？ | [贯通与工程检查](specs/003-conversation-read-state/checklist.md) · [列表](specs/003-conversation-read-state/a-conversation-list/checklist.md) · [未读](specs/003-conversation-read-state/b-unread-sync/checklist.md) · [回执](specs/003-conversation-read-state/c-read-receipts/checklist.md) | 清单已批准，见[分阶段证据](specs/003-conversation-read-state/evidence.md) |
| 新用户如何建立联系，退出设备或拉黑后还能做什么？ | [002 技术方案](specs/002-social-entry/plan.md) · [注册登录](specs/002-social-entry/a-registration/plan.md) · [登录会话](specs/002-social-entry/b-sessions/plan.md) · [好友与授权](specs/002-social-entry/c-friend-chat/plan.md) | 需求与技术方案已批准，已实施 |
| 重新加好友后，旧请求还能发出吗？ | [ADR-0003 私聊授权](decisions/0003-direct-authorization.md) | 已批准，已实施 |
| 002 按什么顺序实施和验证？ | [总任务与依赖](specs/002-social-entry/task.md) · [注册](specs/002-social-entry/a-registration/task.md) · [会话](specs/002-social-entry/b-sessions/task.md) · [好友私聊](specs/002-social-entry/c-friend-chat/task.md) | 23 项任务已执行，按验收结果跟踪遗留项 |
| 如何判断 002 达标？ | [总清单与三机验收](specs/002-social-entry/checklist.md) · [注册](specs/002-social-entry/a-registration/checklist.md) · [会话](specs/002-social-entry/b-sessions/checklist.md) · [好友私聊](specs/002-social-entry/c-friend-chat/checklist.md) | 27 项分项、4 项贯通、8 项工程检查通过，G-05 遗留旧页面提示 |
| 首版如何在三台机器上验收可靠私聊？ | [001 需求](specs/001-reliable-direct-text/spec.md) · [技术方案](specs/001-reliable-direct-text/plan.md) · [实施任务](specs/001-reliable-direct-text/task.md) · [验收清单](specs/001-reliable-direct-text/checklist.md) | 16 项业务验收、7 项工程检查通过 |
| 如何使用新环境，代码放在哪里？ | [三机开发环境](environment.md) | 代码与构建在 Windows，本机容器制品在 L 盘，Ubuntu 独立运行 |
| 三机重启后如何恢复演示？ | [三机自动恢复](environment.md#三机自动恢复) | 应用、数据库和监控随系统启动，Web 在 Windows 当前用户登录后启动 |
| 首版交付什么，商业化前要确定什么？ | [产品与运营](product.md) | 首版范围已确认，运营策略待决 |
| 商业 IM 为什么会漏消息、重复展示，甚至越重连越慢？ | [商业 IM 的关键难题](commercial-im.md) | 公开案例与 001 实测对照，多端及大群实验为建议 |
| 为什么选 Java，什么条件下换组件？ | [ADR-0001 与候选技术](decisions/0001-java.md) | Java 已确认，首版组件以 001 技术方案为准 |
| 首版用什么客户端验证消息收发？ | [ADR-0002 首版客户端](decisions/0002-react-web.md) | React Web 已确认，移动端与桌面端后续扩展 |
| 谁决定能否发言，谁保证消息可恢复？ | [领域模型与消息链路](architecture/README.md) | 001 至 005 已实施，详见各项规格 |
| 一个变更如何从讨论变成可验收代码？ | [SDD 工作流](specs/README.md) | 001 至 005 已实施，验收按版本记录 |
| 三台机器如何分工，如何判断瓶颈？ | [实验环境与压测](performance.md) | 已实测双用户恢复和共享资源保护，容量待测 |
| 面试时如何解释设计并拿出证据？ | [面试问题与复盘](interview.md) | 含提交不确定、重试和实例回退的实测案例 |

## 本机试用与排查

打开[千言](http://localhost:5173)，用两个独立浏览器配置注册并互加好友。按[试用步骤](environment.md#用两个账号体验社交核心)依次体验单聊、建群、断线补拉、撤回和清空。只使用测试数据。应用机或本机页面未启动时，见[运行内部演示](environment.md#运行内部演示)。

| 观察到的现象 | 如何核对 |
|---|---|
| 同一个浏览器开两个标签页，登录互相影响 | 标签页共享登录。用不同配置或普通与无痕窗口分别登录 |
| 本人未读消失，对方却看不到已读 | 确认是私聊，且这条消息发送前双方已持续开启回执。群聊只同步本人的阅读位置 |
| 会话仍有未读，提醒总数较小 | 检查该行是否开启免打扰。顶部总数排除免打扰会话 |
| 重新入群看不到旧记录 | 只显示本次加入后保存的内容。已退出期间和上次加入时的记录不恢复 |
| 想重新验证发布 | [复验顺序](environment.md#复验顺序)会临时替换项目实例，先确认当前不在演示。日常试用无需执行迁移 |

## 起步顺序

1. **可靠私聊**。用两个彼此隔离的浏览器会话打开 React Web 客户端，分别登录两个预授权账号，连接 Java 后端。先互发文本，再演示确认丢失、页面重开、离线恢复与权限边界。
2. **真实用户进入产品**。接入注册登录、查找和添加好友、拉黑。复用私聊验收用例，验证权限变化后哪些操作仍允许。
3. **多端阅读**。003 聚焦私聊列表、本人未读与好友回执。004 单列群成员可见范围和个人未读，不展示群回执。005 处理个人清空和撤回。
4. **规模验证**。从首次演示开始记录性能基线，逐步增加连接、热点会话与网关实例。按瓶颈决定拆分和扩容。

## 状态约定

**已确认**来自项目明确决定。**建议**给出可比较的方案。**待决**标明缺失的产品或工程条件。**实测**附环境、日期与结果。示例数字只用于推算。功能评审和验收分别记录，文档获批与运行验证是两个独立状态。
