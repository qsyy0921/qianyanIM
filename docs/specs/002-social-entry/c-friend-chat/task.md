# 002C 好友关系与私聊权限 · 实施任务

2026-12-12 · **用户已批准实施任务，已执行，验收结果见[清单](checklist.md)**。[验收清单](checklist.md)已批准。依据[需求](spec.md)、[技术方案](plan.md)及 [ADR-0003](../../../decisions/0003-direct-authorization.md)。依赖编号、代码路径及命令见[总任务](../task.md)。验收编号均指本子规格。

## C01 用户对与旧对话迁移

**依赖**　A02、B02。覆盖 F-08、N-01，关联 AC-12、E-04。

**动作**　增加 `V004__social.sql`、`social/Relationship.java` 和 `messaging/DirectConversations.java`。按固定字节顺序规范两个账号，建立用户对、申请、操作回执和对话映射表。限制单一待处理申请和单一私聊。保留参与者及原发送唯一键，仅对确认的 001 双人对话首次回填好友版本 1 和原消息版本。迁移前拦截成员异常、重复映射和无法确认来源的旧对话。

**验证**　重新准备测试库，Java 验证 `SocialMigrationTest,DirectAuthorizationTest`。交换账号顺序仍得到同一映射，自身申请不建行。旧消息、联系人及对话序号不变。手工构造重复申请、重复对话及矛盾关系均受约束。删除后重复初始化不恢复好友。T03 验证真实迁移路径。

## C02 精确查找与创建申请

**依赖**　C01、A01、A02、B02、T04。覆盖 F-01、F-02、N-01、N-03、N-04，关联 AC-01、AC-02、AC-03、AC-13。

**动作**　新增 `social/Directory.java`、`FriendRequests.java`、`SocialOperations.java` 与 HTTP 入口。复用千言号规范化和限额。首次创建用户对时先唯一插入，再按主键锁定。申请、计数与操作回执同事务提交。相同操作重放只返回安全结果，异参冲突。反向申请展示已有来信，必须明确同意。只给出当前用户可见资料。

**验证**　Java 验证 `DirectoryTest,FriendDecisionTest`。匿名、前缀、昵称、本人和无结果均符合规格。并发交叉申请仅有一份待处理记录。检查每分钟查找 20 与 21 次、申请 5 与 6 次、窗口过期和同一操作重放。重复申请不二次计数，查询体与目标账号不进入指标。

## C03 同意、撤回、拒绝与首次对话

**依赖**　C02。覆盖 F-02、F-03、N-01、N-04，关联 AC-02、AC-03、AC-04、AC-05、AC-13。

**动作**　修改 `social/FriendRequests.java`、`Relationship.java`，新增 `social/Friendships.java`。锁定关系后按申请 ID 重查状态与操作人，只有收件人可决定同意或拒绝，发件人可撤回。同意时原子更新好友关系与版本，调用 `messaging/DirectConversations.java` 创建或复用对话并保存回执。失败整笔回滚，拒绝后记录原方向冷却。

**验证**　Java 验证 `FriendDecisionTest,DirectAuthorizationTest`。交错同意与撤回、重复同意、丢响应重试、旧决定重放以及建对话时抛错。成功时恰好一个关系、一个对话和两名参与者，失败不残留半成品。拒绝后同向 24 小时内受限、反向仍可申请，边界后恢复。

## C04 删除好友和双向拉黑

**依赖**　C03。覆盖 F-05、F-06、N-01、N-03，关联 AC-04、AC-07、AC-08、AC-09、AC-10。

**动作**　实现 `social/Blocks.java`，扩展 `Friendships.java`、`Relationship.java` 及社交接口。删除绑定预期好友版本，拉黑和解除分别校验本人方向版本。拉黑结束关系和未决申请，保留原参与者及对话。各方向独立解除，不恢复好友。更新查找结果、黑名单和回执可见范围。

**验证**　Java 验证 `BlockTest,BoundaryRaceTest`。分别让拉黑和同意先完成，最终都不得有发言资格。双向拉黑后只解除一方仍受限。重放旧删除、旧同意和旧解除不能改写新状态。被对方拉黑与查无此人返回同形，不披露另一方的黑名单。

## C05 写入资格与只读核对

**依赖**　C04、B02。覆盖 F-05、F-06、F-07、N-01、N-03，关联 AC-06、AC-07、AC-08、AC-09、AC-10、AC-11、E-03。

**动作**　新增 `social/DirectPolicy.java`，改造 `messaging/SendApi.java`、`CommitService.java` 和 `Message.java`。按登录、用户对、对话顺序锁定并重验。先查本人可见的原发送并比较对话与正文，再判新写入资格与创建时的好友版本。只有新写入可分配序号并追加消息、事件。增加纯查询的 verify 接口和 v2 响应契约。暂未查到时保留结果未知，拒绝把核对变成发送。

**验证**　Java 验证 `MessageCommitTest,DirectAuthorizationTest,BlockTest`。对照三次发送。K1 在删除前提交，K2 在第一次关系期间创建但尚未提交，K3 在重新成为好友后主动创建。K1 重试返回原序号，异文冲突。K2 不产生任何新行或序号。K3 只提交一次。再测第三人、无权核对、失效登录、并发重复、提交前回滚和提交结果未知。

## C06 历史、工作区和实时授权

**依赖**　C05、B03。覆盖 F-04、F-05、F-06、F-07、N-02、N-03，关联 AC-05、AC-06、AC-07、AC-08、AC-10、AC-11、E-02、E-03。

**动作**　新增 `social/WorkspaceQuery.java`，扩展 `sync/History.java`、`delivery/SocketConfig.java`、`Subscriptions.java` 和 `Outbox.java`。用只读一致快照组装工作区。只读对话可独立分页，握手和通知发送前均复核登录、关系与版本。关系终止后清理订阅，迟到旧事件不向新关系投递提示。保留事件租约、隔离重放及慢连接保护。数据库异常停止提示，恢复后查询历史。

**验证**　Java 验证 `WorkspaceTest,HistorySyncTest,DeliveryTest,PeerTest,SubscriptionRevocationTest`。原参与者能读取离线末条但不能续订，第三人发送、历史、补拉、订阅和核对均失败。重放旧事件不得穿越好友版本。核验 64 条上限、租约接替、隔离事件重放、可见范围和工作区快照一致性。

## C07 联系人、申请和黑名单页面

**依赖**　C06、B04、A04。覆盖 F-01、F-02、F-03、F-05、F-06、N-02、N-03、N-04，关联 AC-01 至 AC-05、AC-07 至 AC-09、AC-13、E-01。

**动作**　由 `contacts/Panel.tsx` 和 `contacts/workspace.ts` 实现查找、申请、好友和黑名单操作。接入 `main.tsx` 与 `style.css`，复用 B04 工作区核验，不增加独立轮询。展示千言号、昵称和可执行操作。提供删除、拉黑、解除的影响说明与取消路径。重复点击复用操作 ID，超时先核对当前状态。限制期间显示可重试时间。

**验证**　运行 `npm.cmd --prefix web run test:contacts` 和 `npm.cmd --prefix web run build`。加入 `contacts/workspace.test.ts` 和 `tests/e2e/social.mjs`。演练交叉申请、拒绝、撤回、同意、双向拉黑、取消和解除。延迟响应不能恢复已终止关系，双方前台正常网络在 15 秒内收敛。T07 独立验证限额，不挤占贯通场景的可用名额。

## C08 多对话切换与本地待确认项升级

**依赖**　C07、B04、C05。覆盖 F-04、F-07、F-08、N-02、N-03，关联 AC-05 至 AC-12、E-01、E-02、E-03、E-04。

**动作**　新增 `main.tsx` 中的对话列表，改造 `main.tsx`、`chat/store.ts`、`chat/send.ts` 和 `sync/channel.ts`。取消固定选择首个对话，按账号、对话、页面代号管理输入和回包。升级 IndexedDB 序号索引、游标与待确认项，保留创建时的好友版本。旧无版本项先核对，不能自动补发。只读历史直接补拉，可写对话先订阅再补拉。升级受阻时提示关闭旧页，迁移失败保留原库。

**验证**　运行 `npm.cmd --prefix web run test:send`、`npm.cmd --prefix web run test:sync`、`npm.cmd --prefix web run test:session` 和构建。增加 `chat/upgrade.test.ts`、`sync/switch.test.ts`、`tests/e2e/conversations.mjs`。覆盖超过 JavaScript 安全整数的序号、事务回滚、旧库升级、两个联系人间切换时的迟到确认、撤销后重新登录、离线末条与只读补拉。T07 核对原始发送标识、两个对话的游标和唯一展示结果。
