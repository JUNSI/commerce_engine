# Commerce Engine 生产加固指南

## 1. 监控与告警

### 1.1 Prometheus + Grafana
- Prometheus 端口: `9090`
- Grafana 端口: `3000` (默认账号 admin/admin)
- 所有服务暴露 `/actuator/prometheus` 端点
- 关键指标: JVM内存、HTTP请求延迟、数据库连接池、消息队列堆积

### 1.2 健康检查
- 服务健康端点: `/actuator/health`
- 适配器健康端点: `/api/v1/adapters/{type}/{vendor}/health`

## 2. 熔断降级

### 2.1 Resilience4j 配置
- CircuitBreaker: 失败率阈值 50%，慢调用阈值 80%
- RateLimiter: 每秒 100 请求，超时 500ms
- Retry: 最大 3 次重试，间隔 500ms

### 2.2 降级策略
- 数据库超时: 降级到缓存读取
- 外部服务不可用: 返回 mock fallback（需显式开启）
- 消息队列阻塞: 写入本地文件队列

## 3. 安全加固

### 3.1 密钥管理
- Vault 端口: `8200` (开发模式 token: `commerce-vault-token`)
- 生产环境需启用 Vault TLS 和自动解封

### 3.2 数据脱敏
- PII 字段（手机号/邮箱/姓名）使用 AES 加密存储
- 日志中自动脱敏敏感字段

### 3.3 访问控制
- Keycloak 端口: `18123`
- 所有管理端点需认证

## 4. 性能优化

### 4.1 数据库
- MySQL 最大连接数: 500
- 连接池 HikariCP: maxPoolSize=20
- 慢查询阈值: 2s

### 4.2 缓存
- Redis 端口: `6382`
- 库存查询优先走 Redis Lua 脚本
- 商品搜索走 Elasticsearch

### 4.3 JVM
- 堆内存: 建议 2G~4G
- G1GC 垃圾回收器
- 启用 `-XX:+UseStringDeduplication`

## 5. 灾难恢复

### 5.1 RTO / RPO
- RTO: 4 小时
- RPO: 15 分钟

### 5.2 备份策略
- MySQL: 每日全量 + binlog 增量
- MongoDB: 每日全量备份
- Redis: AOF + RDB 双持久化

### 5.3 演练剧本
1. 模拟单服务宕机 -> 验证熔断降级
2. 模拟数据库主从切换 -> 验证读写分离
3. 模拟网络分区 -> 验证最终一致性
