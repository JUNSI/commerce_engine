# Runtime 架构生产化改造清单 v2.0

- **日期**：2026-12-22
- **基线提交**：`f7347489 feat(platform): harden runtime HA deployment and service lifecycle governance`
- **改造前回滚 tag**：`v20261222-pre-runtime-remediation`（P0）；本轮 P1 可回滚到 `f7347489` 或按 D-104 逐项回退
- **架构定位**：4 个领域 Runtime（Modular Monolith / Runtime-per-Domain）+ Admin BFF + Admin Console，不继续拆分为 40+ 细粒度微服务。
- **依据**：`docs/development/RUNTIME_ARCHITECTURE_REMEDIATION_CHECKLIST_v1.0.md`、`docs/development/DECISIONS.md` D-99~D-104、`docs/archi/*`。
- **说明**：按仓库约束不修改只读计划 v1.0，本文件为 v2.0 状态记录与后续跟踪。

## 0. 目标与原则

1. 先补齐生产级部署/升级/HA 基础，不增加业务微服务数量；
2. 高风险变更默认关闭（feature flag / 显式配置），数据库迁移保持增量幂等；
3. 不删除现有可回滚能力；默认部署不暴露会 503 的 legacy 页面入口；
4. 保留本地 H2 零依赖验证链路与现有 API/权限/租户边界；
5. 每项改造必须有可验证配置/测试/验收标准，UI 保持 quiet-luxury 设计系统、中英 parity、响应式与可访问性。

## 1. P0 — 生产级部署、升级与高可用（已完成，见 v1.0 / D-102）

- [x] **P0-1 Worker 高可用**：4 Runtime Worker replicas=2、心跳文件 + exec probes、Worker HPA。
- [x] **P0-2 API 探针与优雅发布**：startupProbe/preStop/terminationGracePeriodSeconds/graceful shutdown/RollingUpdate。
- [x] **P0-3 PDB 与拓扑分布**：多副本 PDB + topologySpreadConstraints。
- [x] **P0-4 密钥外部化**：`existingSecret`/`sensitiveEnv` secretKeyRef，MySQL existingSecret，admin-bff port 8104 修复。
- [x] **P0-5 独立数据库迁移 Job**：`MigrationOnlyRunner` + `ce.db.migration.enabled` + Helm pre-install/pre-upgrade Jobs。
- [x] **P0-6 定时任务分布式锁**：Integration Runtime ShedLock + `V11__shedlock.sql`。
- [x] **P0-7 镜像版本固定**：默认 `0.1.0-SNAPSHOT`，CI SHA + version tags。
- [x] **P0-8 健康探测降噪与生命周期**：active/embedded/conditional/legacy-retired 目录、默认只探测 active Runtime、前端 lifecycle badge。

## 2. P1 — 维护边界与治理收敛（本轮完成）

- [x] **P1-1/P1-2**：legacy 健康探测降噪与生命周期目录（并入 P0-8）。
- [x] **P1-3 清理 admin-bff 旧 gRPC Client 与未迁移页面依赖**
  - `GET /admin/api/v1/platform/module-availability` 暴露 `approvals/compliance/referentials/saga` 模块开关（默认 `false`，可通过 `CE_ADMIN_MODULES_*` 显式开启）。
  - Admin Console 新增 `useModuleAvailability` + `ModuleGate`：默认从 SideNav、Portal Home 快捷入口/主题/任务、`/sc` 根重定向中隐藏未迁移模块；直接访问 `/sc/approvals`、`/sc/compliance`、`/sc/referentials`、`/sc/saga-management`、`/sc/saga-designer` 显示统一的“当前部署未启用该治理模块”状态（锁定样式、说明部署开关、无 503 页面/合成数据）。
  - Portal Home 的审批摘要查询按模块开关禁用；默认部署不再发起 legacy approval 请求。
  - 旧 gRPC 客户端保留为条件治理回滚路径（默认不触达页面）；默认 `management.health.grpcChannel.enabled=false` 避免 legacy gRPC 通道导致整体健康状态 OUT_OF_SERVICE（liveness/readiness 探针仍正常）。
  - 修复 Admin BFF `WebClient.Builder` 单例并发 `baseUrl` 串用问题（改用 prototype scope），避免跨服务请求错误落到其他 Runtime。
- [x] **P1-4 Runtime 内部模块边界门禁**
  - 4 个 Runtime 引入 ArchUnit 测试：禁止依赖其他业务域/Runtime 包及 legacy 制品，禁止直接引用外部 domain entity/repository；保留 POM legacy artifact 扫描。
  - `CommonBoundaryArchitectureTest` + `PlatformDependencyDirectionTest` 固定 `platform/common-*` 依赖方向（不依赖 services/apps/adapters/BFF）。
- [x] **P1-5 去除 Integration Runtime → Admin BFF 的反向审计依赖**
  - 新增幂等迁移 `V12__integration_audit_events.sql` 与本地 append-only 审计表；`IntegrationAuditBridge` 只写本地库，不再 HTTP 调用 Admin BFF。
  - Integration Runtime 提供内部 token 保护的 `GET /internal/integrations/audit-events`（无用户 JWT、恒定时间比较 token、不在 `/api/v1` 暴露）。
  - Admin BFF `IntegrationAuditPullService` 拉取并按 `entityType+entityId+action+traceId+tenantId` 去重写入统一 `admin_audit_logs`；Audit List/Export 前触发 pull。
  - 移除 `CE_INTEGRATION_AUDIT_ADMIN_URL` / `ce.integration.audit.admin-bff-url` 配置（Helm/compose/local script/.env）。
- [x] **P1-6 类型化 Runtime 间客户端与契约分区**
  - OpenAPI 契约分区：`contracts/openapi/active/`（7 个 active，Admin BFF + 4 Runtime 相关）与 `contracts/openapi/legacy/`（26 个历史/条件服务），`_common.yaml` 作为共享信封保留根目录；每个 spec 打 `x-ce-lifecycle` / `x-ce-owner-runtime` / `x-ce-contract-version` 标签。
  - `contracts-manifest.yaml` 作为单一事实来源；`COMPATIBILITY_MATRIX.md` 定义版本兼容/弃用窗口矩阵；`README.md` 说明规则。
  - 统一错误模型：`_common.yaml` 的 `Result`/`Error`/`FieldError` 对齐 `GlobalExceptionHandler`（`code/message/traceId/timestamp/data/errors`）。
  - `scripts/check_openapi_coverage.py` 升级：校验分区完整、manifest 与文件系统一致、标签/版本、共享模型字段、相对 `$ref` 解析、退役端点、74 个 active S0 路径覆盖、兼容矩阵。
  - 类型化客户端：`platform/common-web/.../RuntimeContractClient`（typed envelope/error decode、timeout/circuit 映射、`RuntimeContractException`、trace/重试语义）及测试；`IntegrationAuditPullService` 已迁移为 typed `IntegrationAuditEvent`。
  - Admin Console 生成客户端：`npm run generate` 从 active OpenAPI + manifest 生成 `admin-console/src/generated/runtimeContracts.ts`（7 契约 / 187 操作 registry、typed envelope/error/transport、强类型 operation id）；`npm run check:contracts` 接入 `npm run verify`，CI OpenAPI job 更新。
- [x] **P1-7 可观测性 SLO**
  - `platform/common-web` 引入 Actuator + Prometheus registry；5 个 API 服务（4 Runtime + Admin BFF）统一暴露 `/actuator/health/liveness|readiness`、`/actuator/prometheus`，启用 health probes、`http.server.requests` histogram/SLO buckets（100ms–5s）。
  - `PlatformMessagingMetrics`（common-event）注册 `ce_outbox_pending_events`、`ce_outbox_oldest_pending_age_seconds`、`ce_dlq_unresolved_events`、`ce_inbox_pending_events`、`ce_inbox_oldest_pending_age_seconds` 强引用 Gauge（异常隔离、不让 scrape 失败）；`RabbitQueueMetrics`（Admin BFF）注册 `ce_rabbitmq_queue_messages`/`ce_rabbitmq_queue_consumers`/`ce_rabbitmq_dlq_messages`（scrape 时 10s 缓存探测）。
  - `deploy/prometheus/prometheus.yml` 切换为 active Runtime scrape job + local targets并加载 rule_files；`deploy/prometheus/alerts/commerce-engine-slo.rules.yml` 共 18 条告警（API P95/5xx、Outbox 积压/最老年龄、DLQ、Inbox/队列延迟、Rabbit 队列/DLQ、Hikari 连接池、target down），阈值 warning/critical 明确。
  - Grafana 新增 provisioning + `commerce-engine-runtime-slo.json` 11 面板看板；docker-compose infra 挂载 alerts/dashboards；`docs/operations/RUNTIME_SLO_OBSERVABILITY.md` 记录 SLI/SLO、PromQL、指标名、验证步骤与 triage。
  - 文档：Helm README 增加 Observability/SLO 章节。

## 3. P2 — 微服务治理增强（本轮交付可落地资产；真实集群演练仍需环境）

- [x] **P2-1 GitOps + canary/blue-green 发布（配置与模板就绪）**
  - `deploy/gitops/argocd/` Argo CD Application（dev/staging 自动同步，prod 手动同步）+ AppProject + `deploy/gitops/values/{dev,staging,prod}.yaml` 环境覆盖（existingSecret、副本、资源、KEDA/canary 开关）。
  - Helm 增加 opt-in `templates/istio-canary.yaml`（默认 `istio.canary.enabled=false`），按 `x-canary` header / stable-canary 权重路由；`deploy/istio/canary-commerce-runtime.yaml` 参考资源；`deploy/gitops/README.md` 说明 canary/blue-green/回滚流程。
- [x] **P2-2 基于队列/Outbox 深度的 KEDA 扩缩容（模板就绪，默认关闭）**
  - Helm 增加 `keda` values + `templates/keda-scaledobject.yaml`（Prometheus trigger：`ce_outbox_pending_events` 阈值 100，目标 commerce/payment/integration worker，min 2 / max 10；默认 `keda.enabled=false`）。
- [x] **P2-3 MySQL/RabbitMQ/Redis HA 与备份恢复（脚本 + Runbook 就绪）**
  - `deploy/scripts/backup-runtime-data.sh`（单事务 mysqldump 5 个 DB + 可选 RabbitMQ definitions/Redis SAVE + SHA256）、`restore-runtime-db.sh`（显式 `--confirm`，禁止回滚迁移）、`docs/operations/HA_AND_BACKUP_RESTORE_RUNBOOK.md`（HA 拓扑、RPO/RTO、恢复演练步骤）；实际演练需 staging/prod 基础设施。
- [x] **P2-4 混沌演练（Chaos Mesh 清单 + Runbook 就绪）**
  - `deploy/chaos/`：Pod kill Commerce API、Admin BFF pod-failure、Integration→Payment 网络延迟；`docs/operations/CHAOS_DRILLS.md` 覆盖 Pod kill、下游超时、重复消费、DLQ 重放、DB failover 与记录模板；本地仅静态校验，真实演练需 staging 集群。
- [x] **P2-5 多集群容灾与密钥轮换（Runbook 就绪）**
  - `docs/operations/MULTI_CLUSTER_DR_AND_SECRET_ROTATION.md`：active-passive 拓扑、promotion runbook、RPO/RTO 目标、密钥双接受窗口/滚动重启/吊销/回滚。
- [ ] **P2-6 旧服务代码归档/彻底移除（策略就绪，代码暂保留）**
  - `docs/operations/LEGACY_SERVICE_ARCHIVAL_PLAN.md` 定义归档条件与规则；因 legacy 模块仍作为条件治理/回滚路径保留（默认关闭），实际移入 archive 分支需后续两轮发布观察与架构审批后再执行，避免破坏回滚能力。

## 4. 本轮新增验证资产

- `scripts/check_runtime_governance_assets.py`（已加入 `make harness-check`）：校验 SLO 规则/看板/provisioning、5 个服务 actuator 配置、模块开关默认 false、审计反向依赖移除、GitOps/KEDA/canary/chaos/runbook 资产。
- 后端新增测试：ArchUnit 边界（4 Runtime + common）、`PlatformDependencyDirectionTest`、`OpenApiContractPartitionTest`、`RuntimeContractClientTest`、`PlatformMessagingMetricsTest`、`RabbitQueueMetricsTest`、`IntegrationAuditPullServiceTest`（真实 HTTP 拉取/去重）、Integration 本地审计事件内部 token 测试、AdminController 模块开关默认 false 测试。
- 前端新增：`ModuleGate` + `useModuleAvailability` + E2E “disabled optional module hidden + polished unavailable state”；生成契约客户端及 `check:contracts`。
- 验证结果见 D-105。

## 5. 验证计划 / 实际结果

1. `./mvnw clean package -Dmaven.test.skip=true -Djacoco.skip=true`：PASS（见 D-105）。
2. 定向后端测试（platform/common-*、admin-bff、4 Runtime 边界/启动/迁移/治理）：PASS；`InboxAtomicityMySqlTest` 依赖 Docker，当前工作站无 Docker 环境未运行。
3. `make harness-check`：PASS（含新增 governance assets 校验）。
4. `cd admin-console && npm run verify`：PASS（i18n parity、hygiene、contracts freshness、tsc、Vitest 33、build:prod）。
5. 全量 Playwright：PASS **214 tests**（含新增 disabled module 测试）。
6. 本地 H2 `run-ui-smoke.mjs`：PASS 12 项（无 503 console error；仅权限测试预期 403）。
7. 实测 actuator：5 个 API `/actuator/health/liveness|readiness` 200；Prometheus metrics 出现自定义 Outbox/DLQ/Inbox/Rabbit 指标且为 0.0（非 NaN）；Admin BFF `/actuator/health` 200。
8. Helm：工作站无 helm CLI，模板/值通过 YAML 静态校验与 governance assets 脚本；CI/有 Helm 环境需补 `helm template` 渲染验证。

## 6. 回滚方案

- **代码**：`git revert` 本轮提交或切回 `f7347489`（P0 后基线）；P0 总回滚 tag：`v20261222-pre-runtime-remediation`。
- **模块开关**：`CE_ADMIN_MODULES_{APPROVALS,COMPLIANCE,REFERENTIALS,SAGA}_ENABLED=false`（默认）= 隐藏未迁移治理模块；需要回滚到旧页面时显式设为 true 并部署对应服务。
- **审计通道**：Admin BFF `CE_ADMIN_INTEGRATION_AUDIT_PULL_ENABLED=false` 可暂停拉取；Integration Runtime 本地审计表/端点无副作用；V12 为 `CREATE TABLE IF NOT EXISTS`。
- **可观测性**：Actuator/指标/告警默认只读；可回退 Prometheus/Grafana 配置文件，不影响业务请求。
- **P2**：KEDA、istio canary 默认关闭（`keda.enabled=false`、`istio.canary.enabled=false`）；GitOps/chaos/备份脚本为独立资产，不随应用默认启用。
