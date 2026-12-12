# 004 小群实施任务

2026-12-13 · 依照[方案](plan.md)按用户授权自动评审通过。顺序执行，每项先运行新增反例，保留实际结果。沿用根目录的激活脚本、L 盘制品和[三机顺序](../../environment.md#复验顺序)。下述 Java 路径相对于 im/qianyan，验证用 python -X utf8 deploy/verify-backend.py "-Dtest=类名" test。

| 任务及依赖 | 动作 | 验证 |
|---|---|---|
| T1 · 003 切换后 | V006__groups.sql、deploy/database.py、release.py、runtime.py、verify-release.py、tests/e2e/control.py 和 DbFixture 切换隔离库、校验 6/4。groups/GroupService 管理创建、邀请、成员资格及解散 | ./deploy/database.ps1 -PrepareTestDatabase 后运行 GroupServiceTest。AC-01 至 AC-03 核对授权、名额、幂等、旧邀请失效 |
| T2 · T1 | 接入群历史、提交、订阅、个人阅读与工作区。扩展消息提交事务及连接权限检查，补充 groups/GroupApi。按个人版本与加入水位限制访问 | GroupDeliveryTest、GroupRaceTest，AC-04 至 AC-06 检查两个提交次序、事件条数、成员下界与重试 |
| T3 · T2 | 修改 web/src/main.tsx、contacts/workspace.ts、chat/store.ts、sync/channel.ts，新增群管理界面和成员分区测试。绑定本人、群、加入版本 | npm.cmd --prefix web run test:sync、test:send、test:contacts、build。核对新成员初始游标及跨版本隔离 |
| T4 · T3 | tests/e2e/groups.mjs 接入 run.mjs，覆盖邀请、移除、实例接替、重新加入与多端。更新环境和取证文档 | npm.cmd --prefix web run test:e2e，逐项核对 AC-01 至 AC-07。按清单完成全套回归与兼容切换 |
