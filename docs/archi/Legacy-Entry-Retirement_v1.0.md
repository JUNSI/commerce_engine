# 旧入口退役清单 v1.0

- **日期**：2026-12-21
- **基线**：`v20261221-pre-backend-arch-fix-p2` 之后的后端收敛
- **目标架构**：4 个 Runtime（commerce/payment/integration/management，API + worker）+ admin-bff + admin-console
- **原则**：旧服务、旧 gRPC 与旧队列默认禁用，不再作为默认部署与镜像构建目标；保留的最小兼容入口仅用于过渡。

## 1. HTTP / 部署入口

| 旧入口 | 目标替代 | 当前状态 |
|---|---|---|
| `order-service`、`payment-service`、`inventory-service`、`cart-service`、`catalog-service`、`customer-service`、`campaign-service`、`store-service`、`compliance-service`、`detection-service`、`care-service`、`fapiao-service`、`notification-service`、`delivery-service`、`address-service`、`subscription-service`、`referential-service`、`retail-document-service`、`configuration-service`、`import-export-service`、`scheduler-service`、`saga-orchestrator-service`、`auth-forwarder-service`、`cdc-relay-service` | `commerce-runtime` / `payment-runtime` / `integration-runtime` / `management-runtime` | compose 归入 `profiles: [legacy]` 默认不启动；Helm `enabled: false`；CI 默认 Docker 矩阵不再构建旧服务镜像 |
| `adapters/*` 独立 Adapter 服务（21 个） | `integration-runtime` 内嵌已批准 OMS 适配库；Payment Runtime 独占 PSP | compose legacy profile；Helm 不部署；CI 不再构建独立 Adapter 镜像 |
| `bff/bff-web|wechat|tmall|pos|crc` | 无（非当前 Admin Console 目标） | compose legacy profile；Helm 不部署；CI 不再构建 |
| `admin-domain-service` | `management-runtime` / 后续 Runtime API | compose legacy profile；Helm 不部署；CI 不再构建 |
| `admin-bff` 旧领域只写端点（库存预留/释放/确认、对账确认/调整/关闭、退货单本地写） | 对应 Runtime 领域 API 或后续 M 阶段流程 | 默认返回 `410 Gone`（`ce.admin.legacy-local-domain-writes.enabled=false`）；不再生成合成对账数据 |
| Kong 路由 | Runtime + admin-bff | 仅保留 Runtime/admin-bff 路由；移除对 `X-CE-*` 租户头的剥离（由 Runtime JWT claim 绑定校验防伪造） |

## 2. gRPC 入口

| 旧 gRPC 服务 | 替代 / 状态 |
|---|---|
| `OrderAdminService`、`OrderService` | 默认旧服务未部署；Admin BFF 订单查询/操作已改走 commerce-runtime HTTP API |
| `PaymentAdminService`、`PaymentService` | 默认旧服务未部署；Admin BFF 支付状态改走 payment-runtime HTTP API |
| `ConfigEntryAdminService`、`FeatureFlagAdminService` | `configuration-service` 旧 gRPC 默认仅在 `legacy-config` profile 可用；Management Runtime 不加载 |
| `Approval/WorkItem/Reconciliation/AuditAdmin*` | `admin-domain-service` 默认禁用；相关管理端旧页面保留只读/过渡入口，待 M 阶段收敛 |
| `CareTicket/Customer/Product/Store/Campaign/Inventory/Saga` 等 Admin BFF gRPC Client | 旧服务未部署时调用失败并显式返回空/降级，不伪造成功；对应新 Runtime API 逐步接管 |

> 说明：`admin-bff` 代码中仍保留部分旧 gRPC Client 与本地只读仓库类型以兼容未迁移的旧管理页面；默认部署下这些下游旧服务不可达，写入端点已禁用/退役，不再形成第二商业写入源。

## 3. MQ / 事件入口

| 旧队列 / 事件入口 | 替代 | 状态 |
|---|---|---|
| 旧服务 `@RabbitListener`（`order.payment.completed`、`order.oms.allocated`、`order.logistics.delivered`、`saga.*`） | Runtime Outbox → `domain.events` → Inbox | 仅 `legacy` legacy 服务进程内存在，默认不启动 |
| 旧服务直接 `OutboxEvent` 写入 | 共享 `DomainOutboxPublisher` → `OutboxWriter` | 已统一；保留兼容事件类型与 destination 路由键 |
| Runtime Outbox | `OutboxRelayPoller`（只运行于 `commerce-worker`/`payment-worker`）+ `OutboxLeaseService` | 已启用；routing key 优先使用 `eventType` |
| Runtime Inbox | `InboxRabbitListener` + `InboxProcessor` + `InboxEventHandler` | commerce-runtime 已实现 `payment.settlement.recorded.v1` → 交易 Trace 消费链（`CE_INBOX_ENABLED=true` 开启；队列 `commerce.inbox`） |

## 4. 仍需外部环境 / 后续收敛

- 真实 MySQL/RabbitMQ/ES/Keycloak/Vault/K8s 联调及最终 main SHA 三轮 S-AC01–12。
- `admin-bff` 旧管理页面依赖的部分本地只读表及旧 gRPC 适配器，后续按页面迁移删除；当前默认部署已禁用其写入口与默认 seed。
