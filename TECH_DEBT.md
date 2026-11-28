# 技术债台账

> 规则：禁止隐性技术债；所有已知债务须登记在此，含引入版本、消除计划、当前状态。

| 编号 | 内容 | 引入 | 消除条件 | 状态 |
|------|------|------|----------|------|
| TD-01 | `ddl-auto=update` 运行 | 现状 | R0/R1-217：全部切换为 `validate` | ✅ 已消除 |
| TD-02 | ~~saga→compliance/detection HTTP 过渡~~ | — | v1.2 已消灭：门禁最小集前置 R2-1126/1127 | ✅ 已消除 |
| TD-03 | customer 明文列双写共存（R1-208 expand-contract 过渡） | R1-208 | R4-1505：Vault Transit 生产切换 + 明文列 contract 删除 | ⬜ 待开始 |
| TD-04 | address/fapiao mock 适配器（两段式：mock 先行，R4 真实对接） | R3-1109/1110 | R4-1307/1306：真实厂商联调通过 | ⬜ 待开始 |
| TD-05 | inventory V2 冗余 reservations 表 | 现状 | R1-205 后续 contract 脚本删除 | ⬜ 待开始 |
| TD-06 | admin-console mock fallback（api.ts + 页面） | 现状 | R0-016：VITE_USE_MOCKS 开关化 + prod 构建禁用 + DegradedBanner | ✅ 已消除 |
| TD-07 | 23 个服务 `spring.application.name` 为绝对路径 | 现状 | R0-003：已修复为服务短名 | ✅ 已消除 |
| TD-08 | Dockerfile.service 参数名 CI 与文件不一致（SERVICE vs MODULE） | 现状 | R0-002：CI 改传 `--build-arg MODULE=services/...` | ✅ 已消除 |
| TD-09 | inventory-service dev profile DB 名 `inventory_db` 与 `stock_db` 不一致 | 现状 | R0-004：已统一为 `stock_db` | ✅ 已消除 |
| TD-10 | JDK 环境漂移 | 现状 | R0-001：.sdkmanrc + Makefile 绑定项目内 JDK17 | ✅ 已消除 |

## 漂移守护

- CI job：`entity-migration-diff`（待实现）
- 触发：每次 PR 修改 entity 或 migration 时
- 行为：对比实体字段 vs migration 列 vs DA-01 文档，不一致则阻断 PR
