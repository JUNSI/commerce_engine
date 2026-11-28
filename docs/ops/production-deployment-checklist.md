# Commerce Engine 生产部署检查清单

## 一、部署前检查

### 1.1 镜像与版本
- [ ] 所有服务镜像已构建并推送到镜像仓库
- [ ] 镜像标签使用语义化版本（如 `0.1.0` 而非 `latest`）
- [ ] 已验证镜像的 SHA256 摘要

### 1.2 数据库
- [ ] Flyway 迁移脚本已在预发环境执行并通过
- [ ] 数据库备份策略已配置
- [ ] 数据库连接池参数已调优（HikariCP max=20, min-idle=5）

### 1.3 中间件
- [ ] RabbitMQ 集群健康（磁盘节点 >= 2）
- [ ] Redis 集群健康（主从复制正常）
- [ ] Elasticsearch 集群健康（status=green）
- [ ] MySQL 主从复制延迟 < 1s

### 1.4 配置
- [ ] `SPRING_PROFILES_ACTIVE=prod`
- [ ] `SPRING_JPA_HIBERNATE_DDL_AUTO=validate`
- [ ] 敏感配置已注入（K8s Secret / Vault）
- [ ] Feature Flag 默认状态已确认

## 二、部署执行

### 2.1 灰度发布
```bash
# 1. 部署 10% 流量
docker-compose -f docker-compose.apps.yml -f docker-compose.prod.yml up -d --scale order-service=1

# 2. 观察 5 分钟，检查错误率 < 0.1%

# 3. 全量部署
docker-compose -f docker-compose.apps.yml -f docker-compose.prod.yml up -d
```

### 2.2 健康检查
- [ ] 所有服务 actuator/health 返回 `UP`
- [ ] 关键接口 P95 延迟 < 500ms
- [ ] CPU 使用率 < 70%
- [ ] 内存使用率 < 80%

## 三、部署后验证

### 3.1 功能验证
- [ ] 下单流程端到端通过
- [ ] 支付回调正常处理
- [ ] 库存预留/释放正常
- [ ] Admin Console 登录和关键页面加载正常

### 3.2 监控告警
- [ ] Prometheus 抓取正常
- [ ] Grafana  dashboard 数据正常
- [ ] 告警规则已启用（错误率、延迟、内存）

### 3.3 回滚准备
- [ ] 上一版本镜像已保留
- [ ] 数据库回滚脚本已准备（如需）
- [ ] 回滚命令已验证：
  ```bash
  docker-compose pull order-service:PREV_TAG
  docker-compose up -d order-service
  ```

## 四、RTO / RPO

| 指标 | 目标值 | 说明 |
|------|--------|------|
| RTO | < 30min | 服务恢复时间 |
| RPO | < 5min | 数据丢失窗口 |
| 数据库备份 | 每日全量 + 实时 Binlog | MySQL |
| 配置备份 | 每次变更后自动 | GitOps |
