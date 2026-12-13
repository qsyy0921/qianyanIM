# 006 实施顺序

2026-12-13 · 按授权完成自审，通过。T1 至 T4 已完成，见[实测记录](evidence.md)。按[方案](plan.md)执行。激活项目环境后从根目录执行。

1. T1，AC-01、05、06、10。deploy/contracts.sql 与 deploy/services.py 建立 006 隔离库及服务身份，安装授权契约。python deploy/services.py prepare 后检查各身份只能使用契约和自己的表。重跑迁移与并发用例。
2. T2，依赖 T1，AC-01 至 06、10、11。按 A、B、C、D、E、F 分项修改后端、部署打包和 Web 路由。执行 python -X utf8 deploy/verify-backend.py clean verify，数据库零跳过。python deploy/build_services.py 输出六个独立包，核对入口。
3. T3，依赖 T2，AC-02 至 08、10、11。tests/e2e 接入分服务控制器与专项故障。按根目录约定重装前端依赖、四组测试及构建，执行 npm.cmd --prefix web run test:e2e。核对三机真实提示、补拉、权限与恢复。
4. T4，依赖 T2，AC-07、08、09、12。backend 对照测试、deploy 复验工具在相同预算测量 005 与六服务。演练角色回退、恢复新写入与全版本回退，复查服务指纹和配额。更新证据与 docs 索引。
