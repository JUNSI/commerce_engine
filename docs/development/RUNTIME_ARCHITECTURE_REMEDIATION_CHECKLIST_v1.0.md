# Runtime 架构生产化改造清单 v1.0

- **日期**：2026-12-22
- **基线提交**：`7f94a1ac feat(ic): split integration navigation into four submenus`
- **改造前回滚 tag**：`v20261222-pre-runtime-remediation`
- **架构定位**：4 个领域 Runtime（Modular Monolith / Runtime-per-Domain）+ Admin BFF + Admin Console，不继续拆分为 40+ 细粒度微服务。
- **依据**：`docs/development/DECISIONS.md` D-99/D-100/D-101、`docs/archi/Backend-Architecture-Review_v1.0.md`、`docs/archi/Legacy-Entry-Retirement_v1.0.md`。

## 0. 目标与原则

1. **先补齐生产级部署/升级/HA 基础**，不增加业务微服务数量；
2. 所有高风险变更使用默认关闭的 feature flag 或 Kubernetes 级显式配置；
3. 不删除现有可回滚能力；迁移保持增量、幂等；
4. 保留本地 H2 零依赖验证链路与现有 API/权限/租户边界；
5. 每项改造必须有可验证的配置/测试/验收标准。

## 1. P0 — 生产级部署、升级与高可用（本轮实施）

- [x] **P0-1 Worker 高可用**
  - Helm 中 4 个 Runtime Worker 默认副本数提升到 2；
  - Worker 增加应用级心跳文件 + exec liveness/readiness/startupProbe；
  - Worker 纳入 HPA（副本数 > 1 时生成 HPA）。
  - 验收：`helm template` 渲染出 Worker replicas=2、探针、心跳 env；本地 Worker profile 仍可启动；后端单测通过。

- [x] **P0-2 API 探针与优雅发布**
  - API 增加 `startupProbe`，保留并完善 liveness/readiness（timeoutSeconds）；
  - 增加 `terminationGracePeriodSeconds`、lifecycle preStop；
  - 默认启用 `SERVER_SHUTDOWN=graceful` 与 `SPRING_LIFECYCLE_TIMEOUT_PER_SHUTDOWN_PHASE=20s`。
  - 验收：渲染清单包含 startupProbe/preStop/graceful env；现有 API 测试通过。

- [x] **P0-3 PDB 与拓扑分布**
  - 为多副本启用服务生成 `PodDisruptionBudget`；
  - Deployment 增加 `topologySpreadConstraints`（hostname，ScheduleAnyway），API 与 Worker 尽量跨节点分布。
  - 验收：每个多副本服务均渲染 PDB 与 topologySpread。

- [x] **P0-4 密钥外部化与配置漂移修复**
  - Helm 支持 `global.existingSecret` + `global.sensitiveEnv` 映射，统一将 HMAC、内部 token、回调 secret、签名私钥、RabbitMQ 密码等替换为 Secret key 引用；
  - MySQL 默认走 `existingSecret`；保留本地占位说明，生产必须覆盖；
  - 修复 `admin-bff-service` Helm port 8101 → 8104 与应用端口/Audit URL 不一致问题；
  - 修复旧配置中 `ADAPTER_ADMIN_BFF_BASE_URL` 端口。
  - 验收：渲染结果中敏感环境变量不再出现明文 `local-dev-*`/`commerce_pass`，均使用 secretKeyRef；admin-bff 服务端口与容器端口一致。

- [x] **P0-5 独立数据库迁移 Job**
  - 增加 `MigrationOnlyRunner`（`CE_DB_MIGRATION_ONLY=true` 时执行所属数据库 Flyway 迁移并退出，不启动 Web/Worker 上下文）；
  - Runtime 支持 `ce.db.migration.enabled=false` 跳过启动时迁移；
  - Helm 增加 pre-install/pre-upgrade Hook Job，按 commerce/payment/integration/management 独立执行迁移；
  - Runtime Deployment/Worker 默认关闭启动迁移（Helm values 显式 `CE_DB_MIGRATION_ENABLED=false`），本地 H2/单测默认开启。
  - 验收：本地 Runtime 启动测试通过；渲染清单包含 4 个 migration Job 且带失败中止策略；Runtime 部署不再重复执行迁移。

- [x] **P0-6 定时任务分布式锁**
  - Integration Runtime 引入 ShedLock（`shedlock` 表迁移 V11）并给健康探测定时任务加锁；
  - 保证 API 多副本下探测任务单实例执行。
  - 验收：Integration Runtime 测试通过；迁移校验通过；scheduledProbe 带 `@SchedulerLock`。

- [x] **P0-7 镜像版本固定**
  - Helm values 默认 tag 从 `latest` 改为 `0.1.0-SNAPSHOT`（生产必须通过 values 覆盖为 semver/digest）；
  - CI Docker 构建改为不可变 SHA tag + 版本 tag，不再只产 `latest`。
  - 验收：全仓 Helm values 无默认 `latest`；CI workflow 构建 SHA tag。

- [x] **P0-8 服务健康探测降噪与生命周期标注**
  - `InfrastructureHealthService` 默认只探测当前有效 Runtime/本地基础设施；legacy 服务探测通过 `ce.admin.health.probe-legacy-services=false` 默认关闭；
  - `contracts/dependencies.yaml` 增加 `lifecycle`（active / embedded / conditional / legacy-retired）及 `runtime` / `embeddedIn` 标注，并补充 4 个活跃 Runtime 元数据；
  - 服务列表/详情 API 返回 lifecycle 字段，前端服务注册页展示生命周期标记，默认提示 legacy 为历史目录。
  - 验收：默认健康探测不再产生大量 legacy PROBE_FAILED；服务注册校验通过；前端测试通过。

## 2. P1 — 维护边界与治理收敛（部分本轮实施）

- [x] **P1-1 legacy 健康探测开关降噪**（并入 P0-8）
- [x] **P1-2 服务元数据生命周期目录**（并入 P0-8）
- [ ] **P1-3 清理 admin-bff 旧 gRPC Client 与未迁移页面依赖**
  - 目标：saga-orchestrator / admin-domain / compliance / referential 页面迁移或明确隐藏/下线；默认部署不再出现 503 页面入口。
  - 计划：先评估未迁移页面清单，按页面拆分迁移至 runtime 或前端 feature flag 下线。
- [ ] **P1-4 Runtime 内部模块边界门禁**
  - 目标：为 4 个 Runtime 增加 ArchUnit/Spring Modulith 测试，禁止跨模块实体/Repository 直接引用，固定 `common-*` 依赖方向。
- [ ] **P1-5 去除 Integration Runtime → Admin BFF 的反向审计依赖**
  - 现状：保留兼容 flag `ce.integration.audit.admin-bff-url`（本地 H2 指向 BFF），已有 800ms 超时 + 失败不回滚主事务；后续改为 Outbox/统一审计通道后移除 HTTP 反向依赖。
- [ ] **P1-6 类型化 Runtime 间客户端与契约分区**
  - 目标：active 契约与 legacy 契约分目录/标签；OpenAPI 生成客户端；统一错误模型和版本兼容矩阵。
- [ ] **P1-7 可观测性 SLO**
  - 目标：API P95、5xx、Outbox 积压、DLQ、队列延迟、DB 连接池告警看板与阈值。

## 3. P2 — 微服务治理增强（后续迭代）

- [ ] P2-1 GitOps + canary/blue-green 发布；
- [ ] P2-2 基于 RabbitMQ/Outbox 队列深度的 KEDA/HPA；
- [ ] P2-3 MySQL/RabbitMQ/Redis 生产 HA 拓扑、备份恢复演练；
- [ ] P2-4 混沌演练（Pod kill、DB 切换、下游超时、重复消费、DLQ 重放）；
- [ ] P2-5 多集群容灾与密钥轮换；
- [ ] P2-6 旧服务代码归档/彻底移除（保留内嵌库与历史 tag）。

## 3.1 本轮实施记录

- 基线 tag：`v20261222-pre-runtime-remediation`
- 主要改动文件：
  - `deploy/helm/commerce-engine/templates/{deployment,poddisruptionbudget,migration-job}.yaml`
  - `deploy/helm/commerce-engine/values.yaml`、`deploy/helm/commerce-engine/README.md`
  - `platform/common-web/.../runtime/WorkerHeartbeat.java`
  - `platform/common-persistence/.../flyway/MigrationOnlyRunner.java`
  - `platform/common-persistence/.../integration/V11__shedlock.sql`
  - `apps/{commerce,payment,integration,management}-runtime` 主类/配置
  - `apps/integration-runtime/.../IntegrationSchedulingConfig.java`
  - `services/admin-bff-service/.../InfrastructureHealthService.java`、`AdminController.java`
  - `contracts/dependencies.yaml`
  - `admin-console/src/pages/sc/service-registry/*`
  - `.github/workflows/ci.yml`
- P0 全部完成；P1-1/P1-2 完成；P1-3~P1-7 与 P2 进入下一批。

## 4. 验证计划

1. `./mvnw clean compile -Dmaven.test.skip=true`（或 `clean package -Dmaven.test.skip=true`）；
2. 定向测试：common-web、integration-runtime、admin-bff（含新增 heartbeat / migration / health probe lifecycle 测试）；
3. `make harness-check`；
4. `npm run verify`；
5. 全量 Playwright；
6. 本地 H2 `run-ui-smoke.mjs`；
7. Helm 模板静态校验（若环境有 helm；否则使用 YAML/模板结构检查脚本）；
8. 真实 API 检查：`/admin/api/v1/services/summary`、`/api/v1/integrations/capabilities` 等关键路径。

## 5. 回滚方案

- 代码：`git revert` 本轮提交或切回 `v20261222-pre-runtime-remediation`；
- 功能开关：
  - `CE_DB_MIGRATION_ENABLED=true` 恢复 Runtime 启动迁移；
  - `ce.admin.health.probe-legacy-services=false` 保持降噪；
  - Worker heartbeat 无副作用，可通过 `CE_WORKER_HEARTBEAT_FILE` 为空关闭；
- Helm：旧 values 覆盖可降级 Worker 副本数/探针/PDB；
- 数据库：V11 shedlock 为 `CREATE TABLE IF NOT EXISTS`，保留表结构不影响旧代码。
