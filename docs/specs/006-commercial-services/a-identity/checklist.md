# 006A 账号与设备验收

2026-12-13 · 按授权自审通过。执行[任务](task.md)，保留脱敏运行批次和结果。

| 编号 | 动作与预期 | 运行结果 |
|---|---|---|
| AC-01 | 同时注册同一千言号仅一人成功。旧账号能登录，撤销一处登录后其他登录继续有效 | 通过 · [RegistrationTest、SessionAccessTest 及全量 A-04、sessions](../evidence.md) |
| AC-02 | 在旧连接仍在线时撤销设备，隔离身份核验，再恢复。核对旧请求均被拒、连接被关闭且无新提示，新登录能恢复原有会话 | 通过 · [专项 authorization、denied 及 SubscriptionRevocationTest](../evidence.md) |
