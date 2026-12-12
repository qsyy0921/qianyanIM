# ADR-0004 私聊未读与对外回执分别计算

2026-12-13 · **随 [003 技术方案](../specs/003-conversation-read-state/plan.md)获批，已实施，见[验证记录](../specs/003-conversation-read-state/evidence.md)**。已确认的产品规则见[需求](../specs/003-conversation-read-state/spec.md)。继承 [ADR-0003](0003-direct-authorization.md) 的好友版本与原历史可见性。

## 决定与代价

持久保存个人已读位置、切换起点和每方本次选择。正文补拉继续使用设备自己的进度。查询时从相同授权快照派生列表、未读和可展示回执。发信事务不新增未读计数写入，回执查询仅处理当前打开的对话。

| 候选 | 优点 | 主要代价及本轮判断 |
|---|---|---|
| 末序号减阅读位置 | 计算量固定 | 混入本人消息，不能满足交错收发规则，排除 |
| 按对话和发送者索引统计区间 | 可按原记录核对，重复通知不会漂移 | 未读积累越多，扫描范围越长。本轮优先采用 |
| 在发信、阅读事务内维护个人计数与摘要 | 列表读取成本较稳定 | 发信需额外更新接收者状态，部分阅读、恢复和回填需专门校准。若读开销主导，优先对比 |
| 异步维护收件箱并分发变化 | 可以减少全量查询和网络传输 | 引入投影滞后、重建、去重和撤销一致性成本。若瓶颈来自全量列表，再评估按用户同步变化 |
| 永久保存每条已读事件或直接公开最高阅读位置 | 易查询历史或展示状态 | 历史行为留存超出需求，直接公开还会披露关闭期间的阅读。改为按当次授权筛选本人消息范围 |

## 外部依据与迁移边界

下表于 2026-12-13 核对。协议与数据库文档支持具体语义，论文与工程案例用于比较方案。表内他方规模与结果不作为千言容量承诺。

| 资料与证据类型 | 场景、机制与观察 | 对 003 的适用范围 |
|---|---|---|
| [Matrix 客户端协议 1.13，私人回执](https://spec.matrix.org/v1.13/client-server-api/#private-read-receipts) | 允许消除本人提醒，同时仅向该本人同步私人阅读位置。公开进度可以落后于私人进度 | 直接支持拆分状态。双方选择、关闭隐藏和禁止追溯来自本项目需求 |
| [XEP-0333，2024-04](https://xmpp.org/extensions/xep-0333.html#businessrules) 与 [XEP-0490，2026-07](https://xmpp.org/extensions/xep-0490.html) | 前者规定显示标记向前移动，忽略不属于本聊天的消息引用。后者处理同一用户多个客户端的显示状态同步 | 借用会话归属和进度单调性。只在个人阅读上取最大值，回执展示允许随授权消失 |
| [PostgreSQL 18 事务隔离](https://www.postgresql.org/docs/18/transaction-iso.html#XACT-READ-COMMITTED)、[行锁](https://www.postgresql.org/docs/18/explicit-locking.html#LOCKING-ROWS)、[复合索引](https://www.postgresql.org/docs/18/indexes-multicolumn.html) | Read Committed 下相邻查询可能看到不同提交。共享锁与更新冲突。B-tree 前导等值约束后可接范围条件 | 直接用于同语句工作区、设置与消息顺序及未读范围扫描。行锁等待和索引效果需本库验证 |
| [W3C IndexedDB 3.0](https://www.w3.org/TR/IndexedDB-3/#transaction-concept)、[页面可见性](https://developer.mozilla.org/en-US/docs/Web/API/Page_Visibility_API)、[焦点](https://developer.mozilla.org/en-US/docs/Web/API/Document/hasFocus)、[相交检测](https://developer.mozilla.org/en-US/docs/Web/API/Intersection_Observer_API) | 浏览器可原子提交一组本地变更。可见、聚焦与元素到达边界是不同信号 | 正文和游标共同落地。阅读判定组合信号并检查应用遮挡。无法由此证明人眼阅读 |
| [Messenger 移动同步，2014-10](https://engineering.fb.com/2014/10/09/production-engineering/building-mobile-first-infrastructure-for-messenger/) | 从重复获取会话状态转向初始快照加变化流。报告非媒体数据用量下降 40% | 移动网络场景的替代方案。先量化本项目每次工作区字节数和空刷新比例，再决定是否增加变化流 |
| [Discord 阅读状态工程报告，2020-02](https://discord.com/blog/why-discord-is-switching-from-go-to-rust) | 数十亿份用户与频道状态，使用缓存及延迟写入。在大缓存负载下观察到周期性延迟尖峰 | 用户与会话维度可借鉴。缓存规模、落库延迟和语言切换缺少本项目依据，不能从该案例推导 Java 的性能 |
| [FlightTracker，OSDI 2020](https://www.usenix.org/conference/osdi20/presentation/shi) | 在 Facebook 多数据中心异步复制与缓存环境中提供读己之写，涉及跨分片访问 | 只借鉴对写后读一致性的显式约束。当前只有一个权威库，优先回读该库并拒收旧快照 |

## 复审实验

在独立测试库固定浏览器数，分别增加可见会话数和每段未读数。对比无未读、大量已读历史、长未读区间和单热会话。记录相同工作量下的查询次数、扫描行、实际返回字节、P50/P95/P99、错误率、锁等待、连接池占用和消息提交尾延迟。使用合成正文，禁止把参数值写进报告。

若工作区频繁达到 3 秒超时或前台超过 15 秒，先按瓶颈选实验。范围扫描主导时用同步计数与原查询逐行核对，传输主导时用变化流与全量快照核对。任一替代方案出现错误清零、权限泄漏或无法从事实重建时停止切换。数据库损坏或阅读事实丢失时不能靠客户端角标还原，必须依据备份和恢复演练处理。
