# messaging 实施任务

2026-12-13 · 按授权自审通过。参见[总顺序](../task.md)。

- T1 · 在总 T1 数据权限就绪后，核对 messaging/CommitService、Recall、sync/History、delivery/Outbox 的入口、授权和数据归属。执行 python -X utf8 deploy/verify-backend.py "-Dtest=DeliveryTest,RecallTest" test。预期正常和拒绝路径均通过且无跳过。
- T2 · 依赖 T1 和六服务候选。在 tests/e2e 按 npm.cmd --prefix web run test:e2e 及专项验证 AC-03、AC-15、005-AC-03-04、005-AC-05。对照 AC-01、AC-02 的状态与事件，核对[总方案](../plan.md)的独立恢复要求。
