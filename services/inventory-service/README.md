# 独立 Inventory 兼容范围

## 现有消费者

Admin BFF 的 [InventoryServiceClient](../admin-bff-service/src/main/java/com/deepcommerce/adminbff/infrastructure/client/InventoryServiceClient.java) 用 `GET /api/v1/inventorys?page=…&size=…` 读取分页库存。独立服务的 [StockController](src/main/java/com/deepcommerce/inventory/adapter/web/StockController.java) 在同一前缀下处理本地库存。路径拼写沿用现有实现。

| 独立服务请求 | 已有字段与结果 |
| --- | --- |
| `POST /api/v1/inventorys` | 输入 `sku`、`warehouseCode`、`availableQty`，响应 `data.skuId`、`data.warehouseCode`、`data.available`、`data.reserved`、`data.confirmed` |
| `POST /api/v1/inventorys/reserve` | 返回 `data.reservationNo`、`data.quantity`、`data.status=RESERVED` 和到期时间。转为已确认后，域内状态为 `CONFIRMED` |
| `GET /api/v1/inventorys/availability?skuIds=…` | 返回按 SKU 索引的本地数量。Redis 缺键时读取本地库存表 |

[InventoryIntegrationTest](src/test/java/com/deepcommerce/inventory/InventoryIntegrationTest.java) 在独立容器校验 HTTP、MySQL 预留和余量、Redis 数量以及 Outbox 关联。该用例不证明跨货权隔离、远端履约或实际投递。

## 正式交易边界

[Inventory OpenAPI](../../contracts/openapi/inventory.yaml) 使用单数前缀 `/api/v1/inventory`。其库存查询需要渠道和经核实的范围，预留输入为 `skuId` 和规定的来源，结果包含履约状态。现有独立服务未实现该契约，也没有 `/api/v1/inventory/stocks` 写入口。不得为获得成功响应把正式流量转到上述本地路线，或从本地数量推断 OMS 可售与预留成功。

P0-24 仍需验证不同主体、货权、节点和渠道的投影隔离，来源、版本、有效期，OMS 拒绝和依赖不可用。OMS 保留实际分配权。

## 独立数据库升级

独立 V4 原位改名 `quantity_available` 和 `quantity_reserved`，以匹配共享实体的 `available` 和 `reserved`。升级前保留原数据和 Flyway 历史。若旧 `reservation_log` 非空，先核对归属和订单引用。不要清空旧表、重写历史或将未知版本自动标为基线。Commerce 的迁移链独立维护。
