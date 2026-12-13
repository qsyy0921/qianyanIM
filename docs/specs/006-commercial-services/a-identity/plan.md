# identity 服务设计

2026-12-13 · 按授权自审通过，继承[总方案](../plan.md)的数据权限、超时、独立交付与回退要求。范围见[分项](spec.md)。

F-01、F-02 · 账号表与登录由 A 维护，v2 注册、登录和设备接口不变。内部核验仅收令牌摘要，返回账号及会话标识，锁定会话时再次检查。撤销提交后通知 F，迟到通知由每帧鉴权兜底。

主要 Java 位置为 identity/Access、SessionGuard、Sessions、SessionService、Registration。由 deploy 的 006 控制器管理独立制品和验证角色。发布失败停止该实例，保留提交记录，换回上一份兼容包后逐项复验。
