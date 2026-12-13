# inbox 服务设计

2026-12-13 · 按授权自审通过，继承[总方案](../plan.md)的数据权限、超时、独立交付与回退要求。范围见[分项](spec.md)。

F-01、F-02 · E 提供 v3 至 v5 工作区、个人设置与阅读操作。从受限摘要与成员投影实时重建，更新群阅读只可写本次成员代次的阅读位置。清空通过 D 的事务接口。工作区不可用时已打开对话允许经 D 重新鉴权提交，旧列表和回执须遮挡。

主要 Java 位置为 reading/ReadingService、WorkspaceQuery、groups/GroupWorkspace、personal/PersonalService。由 deploy 的 006 控制器管理独立制品和验证角色。发布失败停止该实例，保留提交记录，换回上一份兼容包后逐项复验。
