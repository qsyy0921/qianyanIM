# 005 实施任务

2026-12-13 · 按[设计](plan.md)完成依赖与验证自审，按用户授权通过。T1 至 T4 均已实施，[验收记录](evidence.md)含主工程复验与切换。004 业务隔离验证通过后，允许先在 L 盘独立临时构建目录按同样顺序验证 005 反例与实现，使用独立测试库，不替换运行实例。待 004 工程验收完成，核对原文件摘要后才合入本机并重跑全套。此并行验证安排于 2026-12-13 按授权自审通过。Java 路径以 im/qianyan 为根，使用项目环境的 python -X utf8 deploy/verify-backend.py "-Dtest=测试类" test。Web 使用 npm.cmd --prefix web run 后接脚本名。

1. T1，AC-01 至 AC-03。在 V007__personal.sql、personal/PersonalService、工作区投影和 deploy 中增加个人设置、授权下限与迁移校验。用 PersonalServiceTest 验证并发版本、本人下界和对方视图。
2. T2，依赖 T1，AC-03 至 AC-06。修改 messaging/CommitService、Message、sync/History、reading/WorkspaceQuery、ReceiptView 和群投影，加入撤回授权、占位与重放过滤。用 RecallTest 和历史回归验证旧接口、超时和并发边界。
3. T3，依赖 T2。在 web/src/main.tsx、chat/ConversationList、chat/store.ts、sync/channel.ts 及管理面板实现设置、清空确认和撤回，按内容版本重新同步。执行 test:send、test:sync、test:contacts、test:session、build，旧数据不再显示。
4. T4，依赖 T3。在 tests/e2e/run.mjs 接入管理场景，按[复验顺序](../../environment.md#复验顺序)跑 test:e2e 与三机接替。按清单核对旧身份、投影、推送、日志、各端刷新和资源恢复。更新文档索引及证据。
