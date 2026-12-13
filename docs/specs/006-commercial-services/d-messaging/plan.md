# messaging 服务设计

2026-12-13 · 按授权自审通过，继承[总方案](../plan.md)的数据权限、超时、独立交付与回退要求。范围见[分项](spec.md)。

F-01、F-02 · D 提供 v2 私聊和 v4 群消息提交、历史、v5 撤回。D 拥有对话创建、清空边界的事务接口。登录与资格在同一事务下复核。提交后独立转发水位给 F，迟到确认用原发送身份核对。

主要 Java 位置为 messaging/CommitService、Recall、sync/History、delivery/Outbox。由 deploy 的 006 控制器管理独立制品和验证角色。发布失败停止该实例，保留提交记录，换回上一份兼容包后逐项复验。
