# Commerce Engine 固定端口总览

所有服务端口已写死到 Docker Compose / Vite 配置中，不再随机变动。

## 前端 Admin Console

| 服务 | 宿主机端口 | 容器端口 | 说明 |
|------|----------|---------|------|
| admin-console | **5173** | 80 | Nginx 托管的 React SPA；开发时 `npm run dev` 也固定 5173 |

> vite.config.ts 已配置 `strictPort: true`，端口被占用时直接报错，不会自动漂移。

## 运行时聚合器 (docker-compose.apps.yml)

| 服务 | 宿主机端口 | 容器端口 | 类别 |
|------|----------|---------|------|
| commerce-runtime | 8110 | 8080 | Runtime |
| payment-runtime | 8111 | 8080 | Runtime |
| integration-runtime | 8112 | 8080 | Runtime |
| management-runtime | 8113 | 8080 | Runtime |

## 核心微服务 (docker-compose.apps.yml)

| 服务 | 宿主机端口 | 容器端口 | 类别 |
|------|----------|---------|------|
| order-service | 18081 | 8081 | Core |
| payment-service | 8082 | 8082 | Core |
| inventory-service | 8083 | 8083 | Core |
| cart-service | 8084 | 8084 | Core |
| catalog-service | 8085 | 8085 | Core |
| customer-service | 8086 | 8086 | Core |
| campaign-service | 8087 | 8087 | Core |
| store-service | 18088 | 8088 | Core |
| compliance-service | 8089 | 8089 | Governance |
| detection-service | 8090 | 8090 | Governance |
| care-service | 8091 | 8091 | Operations |
| fapiao-service | 8092 | 8092 | Operations |
| notification-service | 8093 | 8093 | Operations |
| delivery-service | 8094 | 8094 | Operations |
| address-service | 8095 | 8095 | Operations |
| subscription-service | 8096 | 8096 | Operations |
| referential-service | 8097 | 8097 | Governance |
| retail-document-service | 8098 | 8098 | Operations |
| configuration-service | 8099 | 8099 | Governance |
| import-export-service | 8100 | 8100 | Governance |
| scheduler-service | 8101 | 8101 | Operations |
| saga-orchestrator-service | 8102 | 8102 | Core |
| auth-forwarder-service | 8103 | 8103 | Core |
| admin-bff-service | 8104 | 8104 | BFF |
| bff-crc | 8305 | 8305 | BFF |
| bff-pos | 8304 | 8304 | BFF |
| bff-tmall | 8303 | 8303 | BFF |
| bff-web | 8301 | 8301 | BFF |
| bff-wechat | 8302 | 8302 | BFF |

## 适配器 (docker-compose.apps.yml)

| 服务 | 宿主机端口 | 容器端口 | 类别 |
|------|----------|---------|------|
| adapter-framework | 18200 | 8200 | Framework |
| oms-baison-adapter | 8201 | 8201 | OMS |
| oms-baozun-adapter | 8202 | 8202 | OMS |
| oms-sap-adapter | 8203 | 8203 | OMS |
| oms-custom-adapter | 8204 | 8204 | OMS |
| oms-wangdiantong-adapter | 8205 | 8205 | OMS |
| pay-alipay-adapter | 8206 | 8206 | Payment |
| pay-wechat-adapter | 8207 | 8207 | Payment |
| pay-unionpay-adapter | 8208 | 8208 | Payment |
| pay-unionpay-ums-adapter | 8209 | 8209 | Payment |
| pay-cod-adapter | 8210 | 8210 | Payment |
| logi-sf-adapter | 8211 | 8211 | Logistics |
| logi-xforce-adapter | 8212 | 8212 | Logistics |
| fapiao-xforce-adapter | 8213 | 8213 | Invoice |
| sap-po-adapter | 8214 | 8214 | SAP |
| tmall-adapter | 8215 | 8215 | Channel |
| rwf-adapter | 8216 | 8216 | Returns |
| swse-adapter | 8217 | 8217 | Warranty |
| addr-tencent-adapter | 8218 | 8218 | Address |
| map-matchbox-adapter | 8219 | 8219 | Map |
| crm-webpower-adapter | 8220 | 8220 | CRM |

## 基础设施 (docker-compose.infra.yml)

| 服务 | 宿主机端口 | 容器端口 | 说明 |
|------|----------|---------|------|
| MySQL | 3307 | 3306 | 数据持久化 |
| MongoDB | 27017 | 27017 | 文档存储 |
| Redis | 6382 | 6379 | 缓存 |
| RabbitMQ (AMQP) | 5672 | 5672 | 消息队列 |
| RabbitMQ (Mgmt) | 15672 | 15672 | 管理界面 |
| Elasticsearch | 9200 | 9200 | 搜索/日志 |
| Keycloak | 18123 | 8080 | SSO/认证 |
| Vault | 8200 | 8200 | 密钥管理 |
| MinIO (API) | 9002 | 9000 | 对象存储 |
| MinIO (Console) | 9003 | 9001 | 管理界面 |

## 常用命令

```bash
# 启动基础设施
make start-infra

# 启动所有微服务 + 前端
make start-apps

# 本地开发前端（固定 5173）
cd admin-console && npm run dev

# 构建前端镜像
cd admin-console && docker build -t deepcommerce/admin-console:0.1.0-SNAPSHOT .
```
