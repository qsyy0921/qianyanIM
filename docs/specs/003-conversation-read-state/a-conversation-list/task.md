# 003A 会话列表 · 实施任务

2026-12-13 · **实施任务已获用户批准，进度见[实施记录](../evidence.md)**。[验收清单](checklist.md)已按授权自动评审通过。依据[需求](spec.md)和[方案](plan.md)。命令、根路径和跨项顺序见[总任务](../task.md)。索引由 [B01](../b-unread-sync/task.md) 随 V005 一次建立。

## A01 组合有权限的会话列表

**依赖**　B02、C02。覆盖 F-01、F-02、F-03、F-05、N-02、AC-01、AC-02、AC-04、AC-05。

**动作**　从 `social/SocialApi.java` 提取 v2、v3 共用的可见范围与关系查询。扩展 `reading/WorkspaceQuery.java`、`reading/ReadingApi.java` 和 `WorkspaceTest.java`，新增 `WorkspaceQueryTest.java`。在一条 SQL 内按参与者筛选，按末序号取消息，组合 B02 计数、关系、申请和本人设置。按服务端时间降序、规范千言号升序排列，空行最后。校验 activeRoom，回执先留空，C03 接入授权计算。

**验证**　运行 Java `WorkspaceTest,WorkspaceQueryTest,UnreadQueryTest`。空账号、申请中、两段空对话、首条保存后行数依次为 0、0、2、2。验证同时间、跨毫秒精度、序号与保存时间不同序、空对话和只读历史。检查空白折叠与 80 个 Unicode 码点截断，历史全文不变。无权与不存在的对话同样拒绝，异常缺失末条报错，v2 不新增字段。核对多会话不逐行追加查询。

## A02 接入可失效的工作区快照

**依赖**　A01、C03。覆盖 F-02、F-03、F-05、N-01、N-02、AC-02、AC-03、AC-04、AC-05。

**动作**　更新 `contacts/workspace.ts`、`session/SessionBoundary.ts`、`chat/send.ts`、`contacts/workspace.test.ts` 和 `session/api.test.ts`。解析 T02 样本，保留服务端顺序，按登录、选中会话和请求代次整份替换。合并发送核对、阅读、设置、提示与 5 秒前台刷新。超时退避，失效先遮挡，恢复先核验。

**验证**　运行 Web `test:contacts`、`test:session`、`test:send`。延迟旧列表再换号或切换对话，旧结果不得覆盖新摘要、总数或标记。并发触发时仅一个请求在途、至多合并一次待刷新。丢确认后服务端已保存的消息只出现一次。未打开的会话不拉全文。

## A03 保持用户选择和草稿归属

**依赖**　A02。覆盖 F-01、F-02、F-03、F-04、N-02、AC-01、AC-02、AC-03、AC-04、AC-05、E-01。

**动作**　新增 `chat/ConversationList.tsx` 和 `chat/conversationList.test.ts`，调整 `main.tsx`、`contacts/Panel.tsx`、`style.css`。取消自动进入首行，以会话 ID 定位。展示账号、昵称、只读、时间、单行纯文本摘要、“我”、空态及添加入口。绑定各行与总角标，零时隐藏。内存草稿按登录、会话、好友版本隔离。

**验证**　运行 Web `test:send`、`test:contacts` 和 `build`。模拟乙草稿、丙来信、乙旧确认、切面板再返回，选中与草稿仍属乙。待确认、失败和草稿不改变摘要，换号或关系终止后草稿不可恢复。刷新后未选中任何行。

## A04 验证静默重连与跨端排序

**依赖**　T04。覆盖 F-04、F-05、N-01、N-02、AC-01、AC-02、AC-03、AC-04、AC-05、E-01。

**动作与验证**　在 `tests/e2e/reading.mjs` 添加列表场景并运行 Web `test:e2e`。在桌面和窄屏依次验证空列表、申请、同时间排序、长文本、重排与草稿。前台保存后 15 秒内另一端列表正确。断网时让乙丙交错发信后静默，再恢复并重放旧响应，30 秒内两行末条和顺序与新登录一致，无需逐段打开。分批核对只读、重加、撤销和换号，用第三人检查响应，摘要、联系人和活动时间不得泄露。
