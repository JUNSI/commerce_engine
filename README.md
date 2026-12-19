# Commerce Engine

**[开发总入口 · Version S](docs/development/README.md)** · [交付与验收](docs/development/VERSION-S.md) · [32 项 P0](docs/development/version-s/CORE.md#逐项核对表) · [开发准则与 Goal](docs/development/EXECUTION.md) · [集成进度 #5](https://github.com/JUNSI/commerce_engine/issues/5)

DEEP Commerce 生产级电商中台骨架，基于 D-00 v2.6.2 及实施行动指南构建。

## 技术栈

- Java 17 + Spring Boot 3.2 + Spring Cloud
- gRPC (内部通信) + OpenAPI REST (外部 API)
- RabbitMQ + CloudEvents
- MySQL 8 + MongoDB 6 + Redis 7 + Elasticsearch 8
- React 18 + Ant Design 5 (管理端)

## 项目结构

```
commerce_engine/
├── contracts/          # OpenAPI / Proto / Events / Sagas / Integrations
├── platform/           # common-core / common-event / common-security / common-persistence / common-test
├── services/           # 24 领域服务（六边形架构）
├── adapters/           # 20 适配器（OMS / Pay / Logi / 其他边界）
├── bff/                # 5 BFF (web / wechat / tmall / pos / crc)
├── admin-console/      # React 管理端前端
├── deploy/             # Docker Compose / Helm / DB Migrations
└── e2e-tests/          # 端到端测试
```

## 快速开始

### 1. 启动基础设施

```bash
make start-infra
# 或
docker-compose -f deploy/docker-compose.infra.yml up -d
```

启动的中间件：
- MySQL 8 (3306)
- MongoDB 6 (27017)
- Redis 7 (6379)
- RabbitMQ 3.12 (5672 / 15672)
- Elasticsearch 8 (9200)
- Keycloak 23 (8080)
- Vault (8200)
- MinIO (9000)

### 2. 编译所有服务

```bash
make build-all
# 或
./mvnw clean package -DskipTests
```

### 3. 运行测试

```bash
make test-all
# 或
./mvnw test
```

### 4. 启动单个服务

```bash
java -jar services/order-service/target/order-service-0.1.0-SNAPSHOT.jar
```

### 5. 启动管理端

```bash
cd admin-console
npm install
npm run dev
```

## 服务端口

| 服务 | HTTP | gRPC |
|------|------|------|
| order-service | 8081 | 80811 |
| payment-service | 8082 | 80821 |
| inventory-service | 8083 | 80831 |
| cart-service | 8084 | 80841 |
| catalog-service | 8085 | 80851 |
| customer-service | 8086 | 80861 |
| saga-orchestrator-service | 8102 | 81021 |
| auth-forwarder-service | 8103 | - |
| admin-bff-service | 8104 | - |

## 数据库

每个服务独立数据库（DB-per-Service），由 Docker Compose 初始化：
- `order_db`, `payment_db`, `stock_db`, `cart_db`, `catalog_db`, `customer_db` ...

Flyway 迁移脚本位于 `deploy/db-migrations/{service}/`

## 事件总线

RabbitMQ 预置 exchange：
- `order.events`, `payment.events`, `inventory.events`, `cart.events`, `catalog.events`, `customer.events`
- DLQ: `dlx.{service}`
- Saga 内部: `saga.internal` vhost

## 测试

- **单元测试**: JUnit 5 + Mockito，每服务 `src/test/java`
- **集成测试**: Testcontainers (MySQL / MongoDB / RabbitMQ)
- **E2E**: `e2e-tests/` 模块

## 文档

- [当前执行依据、四人计划和历史版本](docs/development/README.md)
- [工程与运维文档目录](docs/)
- 早期《生产级深化设计方案》《实施行动指南》为仓库外参考资料。
- [API 契约](contracts/openapi/)
