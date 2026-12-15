# VS-03 · Admin 身份与授权检查点

2026-12-15 · CE-Governance · [#2](https://github.com/JUNSI/commerce_engine/issues/2) · 基线 `a550e9511c2a55903fb5344da0550c4c5c76d042` · `governance/vs03-main-scope`

## 提取边界

[原 PR #6](https://github.com/JUNSI/commerce_engine/pull/6) 的 `30d4eb71` 是 `daf57079` 的祖先。相对 `bb6e356c` 的 5 个文件与其后 7 次提交的 20 个 Admin 文件没有同路径重叠。后续路径在运行时依赖前一组的权限和范围校验。旧 PR 保留历史。本分支按文件提取，未合入旧分支。

| 来源 | 本次处理 | 尚需验证或交付 |
|---|---|---|
| 30d4eb71 | DataPermissionService、PermissionInterceptor、ReviewModeController 及两套测试。补充空主体、重复身份头、冲突响应、跨用户状态查询、异步清理和同线程回到 A | 6 个名单过滤调用点仅比较渠道或门店。相同范围内跨租户同号仍需持久归属 |
| #6 之前的身份依赖，取自 30d4eb71 和 daf57079 | 替换请求头身份，复用限长 HTTP 客户端、HTTPS 信任检查、JWT 验签、在线撤销及身份转发。复核 main 无 JwtUtils.extractSubject 调用 | 实际 IdP、Management、Commerce、Payment 装配及服务和 Guest 约束 |
| 09ff275a、3dd31034、e43e6f20 | 未移植。搜索限量前过滤、下单与批量权限、审计、Saga 关联及操作 | 需先取得明确的租户与 Maison 关联，逐项保留 main 的当前行为 |
| e5e399ff、b1b0570e | 未移植。导出归属及 Redis 租约 | 核对租户、工作空间、操作人、异步重验、缓存键和真实产物 |
| 3fd6803f、daf57079 | 未移植。适配器分发、同步、对账 | 核对归属后再分发、分页和统计。CRM 同步与 CallLog 另验 |
| [#5 日志交接](https://github.com/JUNSI/commerce_engine/issues/5#issuecomment-7725251602) | 原机 6 个文件无远端提交，未计入 | 旧数据缺可信归属时隔离。新日志禁正文、自由路径及请求 ID，检查审计和同步失败信息 |

## Platform 对接 · [#1](https://github.com/JUNSI/commerce_engine/issues/1)

- Admin 只向显式配置的 `ce.identity.admin-verifier-url` 发送单一 Bearer 凭据。未配置或验证服务异常返回 503，无身份或无效凭据返回 401，缺权限声明或授权不足返回 403。非隔离测试要求 HTTPS。请确认 `keycloak.jwks.url`、`keycloak.expected.issuer`、`keycloak.expected.audience` 的非生产绑定和签发格式。当前身份转发要求签名载荷 `typ=Bearer`，默认要求 `acr=mfa`，并按 jti 查撤销状态。
- 当前 /auth/verify 返回 sub、可选 username、roles、store_scope、channel_scope、brand_scope。不能由品牌数组推断 tenant。建议按服务端授权的完整 (tenantId, maisonId, marketId, sellingEntityId) 元组选择工作空间，拒绝缺项或跨元组拼接。保留 main 的 TransactionScope getter 与 builder，旧候选 record 会使 AsyncOwnershipRecorder 的 getTenantId 失效。共享商户或法律实体不授予访问权。交易固定销售主体、原商户和发布版本，行固定货权、节点及预留引用。
- 请 Platform 确认迁移编号、交易归属来源、事件 ID 与聚合版本。重投保留事件 ID，按消费者独立去重。游标按租户、Maison、聚合类型和标识隔离，低版本及另一同版本不得覆盖已生效事实。政策结果需含版本、原因和允许动作，无可信快照时拒绝。公共契约由 Platform 落文件。

## Frontend 对接 · [#3](https://github.com/JUNSI/commerce_engine/issues/3)

- 合成样例为 T1/M1 和 T2/M2 均有 WEB、订单 1001。仅授权 T1/M1 时只能读取第一笔。切到有权访问的 T2/M2 后清空旧视图并丢弃迟到的 T1 响应。角色、工作空间与动作均需服务端复核。旧开发登录签发的无签名令牌无法使用，需测试 IdP。审批提交人不得自批，草稿比较不执行交易。以上为联调目标，尚未交付完整接口。
- 请 Frontend 独占 InboxAtomicityMySqlTest 的 AC1/2 补测，现有三项仅断言容器运行。核对 InboxProcessorTest 已有断言后覆盖并发、不同消费者、回滚重试、v12 → v11 → 另一 v12 → v13 的业务值和游标。Governance 负责生产逻辑、AC3 搜索恢复和汇总。P0-09 仍为前置。

## 验证边界

JDK 17.0.21.1 独立 javac 与 JUnit Platform，7 套 33 项通过，失败、错误、跳过均为 0。覆盖 JwtUtilsTest、TokenValidatorTest、AuthControllerTest、IdentityVerificationHttpClientTest、VerifiedAdminRequestTest、DataPermissionServiceTest、UserContextTest。使用一次性签名密钥、回环 HTTP、MockMvc 和模拟 Redis。CRM webhook 断言真实控制器映射、403 以及同步仓库零调用。线程复用断言操作人和门店 A → B → 匿名 401 → A，每次清理。此处无运行时跨租户、真实 Redis 或覆盖率结论。

根 clean compile 和 Admin -am verify 均在四个 runtime 父 POM 解析处退出，未运行 Maven 测试。请 Platform 在 #1 修复后重跑。未获得独立复核、Core 终审及合入后复验。禁止以旧分支结果放行。回退时撤回对应变更，保持未验证入口关闭。
