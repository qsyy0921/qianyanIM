# 003B 本人阅读与多端未读 · 实施任务

2026-12-13 · **实施任务已获用户批准，进度见[实施记录](../evidence.md)**。[验收清单](checklist.md)已按授权自动评审通过。依据[需求](spec.md)与[方案](plan.md)。编号、命令、文件根路径及隔离约束见[总任务](../task.md)。

## B01 固定升级起点并初始化个人状态

**依赖**　T02。覆盖 F-06、N-02、AC-07、E-04。

**动作**　新增 `backend/src/main/resources/db/migration/V005__reading.sql`，统一承担 A 的消息索引、B 的两张表和 C 的选择字段约束。验证参与者、用户对、末条和空会话，将一条基线、两条个人状态、应用角色权限、授权下限 3 和迁移记录置于同一迁移事务。调整 `deploy/database.py` 的迁移顺序与校验。新增 `reading/AGENTS.md`、`reading/ReadingState.java`，修改 `messaging/DirectConversations.java`、`social/Contacts.java` 和 `DbFixture.java`。首次建会话同事务初始化，复用仅校验。补 `ReadingMigrationTest.java`。

**验证**　运行 `./deploy/database.ps1 -PrepareTestDatabase`、`./deploy/database.ps1 -VerifyInIsolatedDatabase` 及 Java `ReadingMigrationTest,SocialMigrationTest,FriendDecisionTest`。用 V004 样本验证旧对话取切换时末序号，新对话取 0，个人进度为 0，选项关闭。重复执行、重加好友不改起点。成员异常、末条不符或中途失败时没有部分升级，应用角色不能重写基线。V001 至 V004 文件校验值不变。

## B02 只统计可见来信

**依赖**　T03。覆盖 F-01、N-02、AC-01、AC-02、AC-06。

**动作**　在 `reading/WorkspaceQuery.java` 增加供 A01 组合的范围聚合，新增 `UnreadQueryTest.java`。按对话取升级起点与本人位置的较大值，在同一快照统计其后至已提交末条之间的可见来信及首条序号。先独立聚合，再合并其他关系。缺失必需状态时拒绝返回伪零。

**验证**　运行 Java `UnreadQueryTest`。两段私聊分别收到 2、1 条，总计 3。本人发送、重复通知、未保存项和申请均不增加计数。读完第一段后余 1，空集首条为 null。按 41、43、44 为来信和 42 为本人消息建立样本，确认到 43 后只剩 44。只读会话仍可计数。

## B03 幂等推进本人位置

**依赖**　B02。覆盖 F-02、F-04、F-05、N-02、N-03、AC-02、AC-03、AC-04、AC-06、E-03。

**动作**　新增 `reading/ReadingService.java` 和 `reading/ReadingApi.java` 的 read-position 写入口，复用 `identity/Access.java`。在事务中检查有效登录、原参与者、可见消息 ID 和序号，按总方案锁序推进本人一行，提交后返回。增加 `ReadingServiceTest.java`、`ReadingRaceTest.java`，用独立事务控制两端提交顺序和撤销时机。

**验证**　运行 Java `ReadingServiceTest,ReadingRaceTest,DirectAuthorizationTest`。先写 44 再写 43、重复写 44 均返回 44。先写 43 不清除更新的 44。错误身份、越界、跨会话、撤销在先均不能推进。拉黑后原参与者可清理自己的未读。比对双方状态、消息和 Outbox，只有本人位置允许改变。

## B04 分开恢复本地正文与账号未读

**依赖**　B03、A03。覆盖 F-03、F-04、N-02、AC-03、AC-04、AC-05、AC-07。

**动作**　更新 `sync/channel.ts`、`chat/store.ts`、`sync/sync.test.ts`。报告本轮固定上界、完整性和真实末条身份。只有分页正文和游标在 IndexedDB 一起提交才推进本端。可写会话先订阅，原只读会话直接查历史。空页核对本地末条，存储失败或仍有缺口时禁止报告完成。

**验证**　运行 Web `test:sync`、`test:send`。账号已读到 44、本端到 40，仍从 40 后补齐 41 至 44。覆盖空页、重放、分页中断、存储回滚、新上界和缓存重建，消息各一条且保留待确认项。仅有工作区、发送确认或通知时游标不变。

## B05 按实际展示位置发起阅读

**依赖**　B04。覆盖 F-01、F-02、F-04、N-01、AC-01、AC-02、AC-03、AC-04、E-01。

**动作**　新增 `chat/useReadPosition.ts`、`chat/readPosition.test.ts`，调整 `main.tsx`、`style.css`。进入时定位首条未读或末尾，上翻停止跟随，提供跳到最新入口。复核登录、选择代次、焦点、可见性、面板遮挡、同步完整性和末条底部。每窗口只保留一个在途请求和一个更高候选。失焦等条件变化取消候选，未知结果先核对工作区。

**验证**　运行 Web `test:send`、`test:sync` 和 `build`。用模拟事件验证后台、遮挡、长消息只露开头、中间页、发送动作本身和缺口均不触发。跳到最新且条件齐备时提交精确身份。旧请求晚到不改新视图，未成功时须再次满足条件才提交。真实滚动交由 B06 复验。

## B06 实测跨端补齐、误清零及确认丢失

**依赖**　T04、A04。覆盖 N-01、N-02、N-03、AC-01、AC-02、AC-03、AC-04、AC-05、AC-06、AC-07，关联 E-01 至 E-04。

**动作与验证**　在 `tests/e2e/reading.mjs`、`faults/network.mjs` 加入 B 场景并运行 Web `test:e2e`。用两个隔离登录和一个共享标签真实切换焦点、上翻、遮挡、跳到末尾，确认未读只按合格展示消除。分别丢弃提交前请求和提交后响应，替换实例后先在列表核对，前者保留未读，后者保持已读。撤销立即拒绝，前台 15 秒内清理。

重复十条离线样本，分别从已打开会话恢复网络、恢复后主动打开开始计时，30 秒内在线且正文各一次、顺序正确、计数正确。在线端从消息保存或阅读确认到角标正确不超过 15 秒。另测升级前后来信各一条、延迟首次登录、清缓存、重启与新端登录，初始只计一条，读完后不重计，旧历史可见且不产生历史回执。
