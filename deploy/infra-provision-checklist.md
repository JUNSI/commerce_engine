# 中间件供给确认清单（R1-218）

> 本文档记录 Commerce Engine 所需中间件在 dev / sit 环境的连接配置与可用性确认项。  
> 每项状态应为：**待运维确认** / **已确认** / **N/A**

---

## 1. MongoDB

| 确认项 | dev 值 / 状态 | sit 值 / 状态 |
|---|---|---|
| 地址 | `localhost:27017` | `mongodb-sit.deepcommerce.local:27017` |
| 端口 | `27017` | `27017` |
| 版本 | `6.0.x` | `6.0.x` |
| 副本集/集群模式 | `rs0` (单节点副本集) | `rs-sit` (3 节点副本集) |
| 凭据来源 (Vault KV) | `secret/data/commerce/mongodb/dev` | `secret/data/commerce/mongodb/sit` |
| 连接字符串确认 | 待运维确认 | 待运维确认 |
| mongosh 工具链可用 | 待运维确认 | 待运维确认 |
| 副本集初始化完成 | 待运维确认 | 待运维确认 |
| 用户/角色创建完成 | 待运维确认 | 待运维确认 |

---

## 2. Elasticsearch

| 确认项 | dev 值 / 状态 | sit 值 / 状态 |
|---|---|---|
| 地址 | `localhost:9200` | `es-sit.deepcommerce.local:9200` |
| 端口 | `9200` | `9200` |
| 版本 | `8.x` | `8.x` |
| 集群模式 | 单节点 (discovery.type=single-node) | 3 节点集群 |
| 凭据来源 (Vault KV) | `secret/data/commerce/elasticsearch/dev` | `secret/data/commerce/elasticsearch/sit` |
| 集群健康状态 green | N/A | 待运维确认 |
| 索引模板/ILM 策略初始化 | 待运维确认 | 待运维确认 |
| 工具链 (curl / kibana dev-tools) 可用 | 待运维确认 | 待运维确认 |

---

## 3. Redis

| 确认项 | dev 值 / 状态 | sit 值 / 状态 |
|---|---|---|
| 地址 | `localhost:6379` | `redis-sit.deepcommerce.local:6379` |
| 端口 | `6379` | `6379` |
| 版本 | `7.x` | `7.x` |
| 部署模式 | 单节点 + AOF | Redis Sentinel (1 主 2 从 3 哨兵) |
| 凭据来源 (Vault KV) | `secret/data/commerce/redis/dev` | `secret/data/commerce/redis/sit` |
| 连接测试 (redis-cli ping) | 待运维确认 | 待运维确认 |
| 持久化策略确认 (RDB/AOF) | 待运维确认 | 待运维确认 |
| 内存上限与逐出策略配置 | 待运维确认 | 待运维确认 |

---

## 4. RabbitMQ

| 确认项 | dev 值 / 状态 | sit 值 / 状态 |
|---|---|---|
| AMQP 地址 | `localhost:5672` | `rabbitmq-sit.deepcommerce.local:5672` |
| Management UI 端口 | `15672` | `15672` |
| 版本 | `3.12.x` | `3.12.x` |
| 部署模式 | 单节点 | 3 节点镜像队列集群 |
| 凭据来源 (Vault KV) | `secret/data/commerce/rabbitmq/dev` | `secret/data/commerce/rabbitmq/sit` |
| Virtual Host 创建完成 | `/commerce` | `/commerce` |
| 队列/Exchange 策略初始化 | 待运维确认 | 待运维确认 |
| Shovel/Federation 插件 (如需跨区) | N/A | 待运维确认 |
| 工具链 (rabbitmqadmin / mgmt UI) 可用 | 待运维确认 | 待运维确认 |

---

## 5. 通用工具链确认

| 工具 | 用途 | dev 状态 | sit 状态 |
|---|---|---|---|
| Flyway CLI | 关系型数据库 (PostgreSQL/MySQL) 迁移 | 待运维确认 | 待运维确认 |
| mongosh | MongoDB 交互式 shell / 脚本执行 | 待运维确认 | 待运维确认 |
| redis-cli | Redis 连接与调试 | 待运维确认 | 待运维确认 |
| curl / HTTPie | Elasticsearch / HTTP 健康检查 | 待运维确认 | 待运维确认 |
| Vault CLI | 密钥读取、transit 加解密验证 | 待运维确认 | 待运维确认 |
| Keycloak Admin CLI | Realm / Client / 用户初始化 | 待运维确认 | 待运维确认 |

---

## 6. 网络与 DNS 确认

| 确认项 | dev 状态 | sit 状态 |
|---|---|---|
| 各中间件域名解析正确 | 待运维确认 | 待运维确认 |
| 防火墙/安全组端口开放 | N/A | 待运维确认 |
| TLS 证书有效性 (sit) | N/A | 待运维确认 |
| 跨服务网络连通性 (Pod ↔ Middleware) | N/A | 待运维确认 |

---

## 签字确认

| 环境 | 确认人 | 确认日期 | 备注 |
|---|---|---|---|
| dev | | | |
| sit | | | |
