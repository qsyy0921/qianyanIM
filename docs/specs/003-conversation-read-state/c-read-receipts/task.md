# 003C 好友已读回执 · 实施任务

2026-12-13 · **实施任务已获用户批准，进度见[实施记录](../evidence.md)**。[验收清单](checklist.md)已按授权自动评审通过。依据[需求](spec.md)与[方案](plan.md)。命令、文件根路径和顺序见[总任务](../task.md)。选择字段与约束由 [B01](../b-unread-sync/task.md) 建立。

## C01 终止关系时同步撤销共享

**依赖**　B03。覆盖 F-03、N-02、AC-03、AC-04、E-03。

**动作**　新增 `reading/ReceiptPreferences.java` 的 resetPair 及 `ReceiptResetTest.java`，修改 `social/Contacts.java`。删除或拉黑终止关系时，在原事务内按固定账号顺序关闭两方选项、清空边界、推进各自版本。无对话时不创建。保留原阅读位置。

**验证**　运行 Java `ReceiptResetTest,BlockTest,BoundaryRaceTest`。用已开启夹具分别控制阅读在先、删除在先和重加好友。原历史可读，阅读行不重建，新关系默认关闭。中途注入异常时关系和两方选择一起回滚，撤销单一登录不改变账号偏好。

## C02 序列化设置与发信

**依赖**　C01。覆盖 F-01、F-03、F-04、N-01、N-02、AC-01、AC-03、AC-04、AC-05。

**动作**　扩展 `reading/ReadingApi.java`、`reading/ReceiptPreferences.java`，增加 `ReceiptPreferenceTest.java` 和 `ReceiptRaceTest.java`。处理 receipt-preference，校验有效登录、当前好友、friendEpoch 和 expectedVersion。按用户对、对话、本人状态行的顺序与发信互斥。首次开启记录当前末序号，同值命令保留边界，成功均递增本人版本。

**验证**　运行 Java `ReceiptPreferenceTest,ReceiptRaceTest,MessageCommitTest`。发信先提交时该消息在边界内被排除，开启先提交时才可能入选。同版本两窗口仅一方成功，另一方返回 409。明确关闭可使尚未提交的旧开启失效。旧好友版本、第三人、已撤销登录和代填边界均不能修改设置。

## C03 只返回获准披露的本人发送区间

**依赖**　A01、C02。覆盖 F-02、F-03、N-02、AC-01、AC-02、AC-03、AC-04。

**动作**　新增 `reading/ReceiptView.java` 和 `ReceiptViewTest.java`，接入 `reading/WorkspaceQuery.java` 的同一快照。仅对当前打开的有效好友会话，在双方选择均属本次好友关系时，以双方开启位置和升级起点的最大值为排他下界。仅取对方已读范围内本人在当前好友版本发送的首尾消息。本人设置只返回自己的值与版本。

**验证**　运行 Java `ReceiptViewTest,WorkspaceQueryTest,HistorySyncTest,DeliveryTest`。复现[方案中的 41 至 44](plan.md)，先仅 42 可见，关闭时为空，重开后仅 44 可见。插入对方消息使其私人位置高于最后一条本人发送序号，仍只返回本人发送端点。未打开、无授权、无符合消息、尚未阅读均返回空区间，v2、历史、发送确认、通知和错误无私有字段。

## C04 展示选择、未知结果和消息状态

**依赖**　A03、B05、C03。覆盖 F-01、F-02、F-04、N-02、AC-01、AC-02、AC-03、AC-05。

**动作**　新增 `chat/ReceiptSettings.tsx`、`chat/MessageStatus.tsx`、`chat/receipts.test.ts`。接入 `main.tsx` 和 `session/SessionBoundary.ts`。说明范围、双方选择与关闭效果，支持确认和取消。超时提示待核对，冲突重新获取本人版本，禁止自动换版本重试。区间只在当前窗口内存保留，空值覆盖旧值。离线、切换、关系变化、身份失效及页面缓存恢复时先隐藏旧标记。

**验证**　运行 Web `test:send`、`test:session`、`test:contacts` 和 `build`。取消不发请求，超时后读到旧版本仍不宣称已关闭。过期快照不得复写新状态。仅本人已保存且落在授权区间内的消息显示已读，其他已保存消息保持已发送。待确认、失败、摘要时间、未读数和消息顺序不因回执改变。

## C05 多端复验授权与隐私

**依赖**　T04、B06。覆盖 N-01、N-02、AC-01、AC-02、AC-03、AC-04、AC-05、E-02、E-03。

**动作与验证**　在 `tests/e2e/reading.mjs`、`faults/network.mjs` 补充双向授权和响应丢失场景，运行 Web `test:e2e`。分批测试默认、取消、单方、双方与另一段私聊相互独立。乙后台补齐不算读，分两次读完后甲的两处登录仅显示对应结果。分别从阅读、关闭和终止关系成功起计时，受影响前台均在 15 秒内更新。

截断设置成功响应并重启，核对本人版本。离线期间由对方关闭，重连或页面缓存返回时观察首帧及后续变化，旧回执不得闪现。重加后重放旧选择、已读和通知，不恢复共享。对照双方、第三人与失效登录的页面、响应字段和订阅结果，核对日志与指标无阅读轨迹或对方选择。
