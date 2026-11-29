# Commerce Engine 生产验收 Checklist

## 前置条件
- [ ] 所有服务通过 `./mvnw clean verify -DskipTests=false`（包含覆盖率门禁）
- [ ] Docker 镜像构建成功（`make build-all`）
- [ ] 数据库 Flyway 迁移已执行
- [ ] 基础设施服务全部健康（MySQL/Redis/RabbitMQ/ES/Vault/Keycloak）

## 功能验收
- [ ] **订单链路**：创建订单 → 支付 → 库存预留 → 发货 → 完成
- [ ] **售后链路**：退货申请 → 审批 → 退款 → 库存释放
- [ ] **购物车**：添加商品 → 结账 → 生成订单
- [ ] **客户域**：注册 → 登录 → 绑定社交账号 → 更新档案
- [ ] **商品目录**：SKU 查询 → SPU 变体 → ES 搜索
- [ ] **适配器**：OMS/Pay/Logi 各至少一个适配器 health=UP
- [ ] **Saga**：place-order Saga 完整执行无异常
- [ ] **对账**：创建对账任务 → 执行 → 差异解决

## 性能基线
- [ ] 订单创建 API P99 < 500ms
- [ ] 库存查询 API P99 < 100ms（Redis）
- [ ] 支付回调处理 < 200ms
- [ ] 商品搜索 < 300ms（ES）
- [ ] 数据库连接池使用率 < 80%
- [ ] JVM 堆内存使用率 < 70%

## 安全验收
- [ ] PII 数据已加密存储
- [ ] 管理端点需要认证
- [ ] Idempotency-Key 生效
- [ ] Vault 密钥已注入

## 监控验收
- [ ] Prometheus 采集所有服务指标
- [ ] Grafana 看板可正常访问
- [ ] 健康检查端点返回 UP
- [ ] 关键告警规则已配置

## 灰度/回滚
- [ ] FeatureFlag 灰度规则生效
- [ ] Istio 金丝雀路由正常
- [ ] 回滚脚本可执行（`./rollback.sh <service> <tag>`）
- [ ] 数据库回滚方案已确认

## 最终签字
| 角色 | 签字 | 日期 |
|------|------|------|
| 技术负责人 | | |
| 测试负责人 | | |
| 运维负责人 | | |
| 产品负责人 | | |
