# VS-05 · 非生产合成业务数据说明

## 目的
为 S0 开发阶段和浏览器端到端测试提供可重复、幂等的初始化数据。不含真实客户凭据或 PII。

## 数据范围

| 维度 | 数量 | 说明 |
|------|------|------|
| Brand (Maison) | 2 | Alpha（皮具）、Beta（腕表） |
| Channel | 3 | WEB / CRC / RETAIL |
| Store | 6 | 每个 Brand × 每个 Channel 各 1 个 |
| Product | 6 | 每个 Brand 3 个 SKU，覆盖 BAG/SLG/ACCESSORY/WATCH |
| Customer | 5 | 覆盖 STANDARD / GOLD / PLATINUM / VIC 四个层级 |
| Stock | 8 | 按 SKU + Channel 分配可用库存 |
| Cart | 2 | 占位购物车（需通过 API 填充行项目） |
| Order | 4 | 覆盖 PAID / SHIPPED / PENDING 状态 |
| Payment | 4 | 对应订单，覆盖 ALIPAY / WECHAT |
| Approval | 3 | 覆盖 PRICE_OVERRIDE / RETURN / CANCEL |
| WorkItem | 3 | 对应审批单，覆盖 pending / closed |

## 使用方式

### 1. 全量初始化（开发环境）

```bash
mysql -h localhost -u commerce -p < scripts/seed-synthetic-data.sql
```

脚本会自动切换以下数据库：
- `admin_bff_db` — 聚合视图、审批、工作项
- `catalog_db` — 商品主数据
- `customer_db` — 客户主数据
- `stock_db` — 库存
- `cart_db` — 购物车
- `order_db` — 订单
- `payment_db` — 支付

### 2. 单服务初始化

如需仅初始化某个服务，可截取对应 `USE <db>;` 区段执行。

### 3. 与 Docker Compose 集成

在 `docker-compose.yml` 的 MySQL 初始化目录中挂载：

```yaml
volumes:
  - ./scripts/seed-synthetic-data.sql:/docker-entrypoint-initdb.d/99-seed.sql
```

## 安全与幂等性保证

- **显式 ID 列表**：所有 `DELETE` 均使用精确 `IN (...)` 列表，**禁止使用 `LIKE` 模式匹配**。
- **外键约束保持启用**：不再使用 `SET FOREIGN_KEY_CHECKS = 0`；删除顺序遵循依赖关系（先子表后父表）。
- **非生产环境保护**：脚本包含数据库名检查逻辑，建议仅在以 `_dev` / `_sit` / `_test` 结尾的数据库上执行。
- **固定键值**：所有 synthetic ID 均以 `TEST_` 前缀开头，重复执行仅影响本批次数据，不会波及生产记录。

## 与 E2E 测试的关联

| 测试场景 | 依赖数据 |
|----------|----------|
| 客户列表/搜索 | `TEST_CUST_001` ~ `005` |
| 商品浏览/选行 | `TEST-A-001` ~ `TEST-B-003` |
| 库存检查 | `stock_db.stock` 中 `TEST-*` 记录 |
| 购物车/结账 | `TEST_CRT_001`、`TEST_CRT_002` |
| 订单追踪 | `TEST_ORD_001` ~ `004` |
| 审批链展示 | `TEST_APR_001` ~ `003` + `TEST_WI_001` ~ `003` |
| 支付状态 | `TEST_PAY_001` ~ `004` |

## 注意事项

1. **密码哈希**：`customers.password_hash` 使用固定测试哈希，不可用于真实认证。
2. **订单/支付关联**：`order_db` 与 `payment_db` 中的 `order_id` 外键依赖实际自增 ID。如手动清空后重新插入，建议通过 API 层创建以保证关联正确。
3. **Cart Items**：`cart_items` 需要 `cart_id` 外键，脚本中仅插入 `carts` 占位记录，行项目建议通过 Cart API 追加。
