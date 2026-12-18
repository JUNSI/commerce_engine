# CRM 同步记录和人工重试

管理端保留原有四条路径。请求必须携带单一 Bearer 凭据。服务端从在线验证结果获取操作人、当前 tenant、Maison、市场、销售法律实体及渠道范围。请求头和正文不能补充授权。查询要求 `ic:adp:view`，重试要求 `ic:adp:edit`。

| 相对于 `/admin/api/v1/crm` 的请求 | 操作 | 成功响应的 `data` |
| --- | --- | --- |
| GET /{vendor}/sync-records?page=0&size=10 | LIST | data、total、page、size、hasNext。页码从 0 开始，每页 1 到 100 条 |
| GET /{vendor}/sync-records/product/{sku} | PRODUCT_HISTORY | 对应 SKU 的 PRODUCT_SYNC 记录数组 |
| GET /sync-summary/{vendor} | SUMMARY | pending、syncing、failed、success、retrying、cancelled 和 total |
| POST /{vendor}/sync-retry/{id} | RETRY | 已接受重试的记录。请求无需载荷，状态只能为 RETRYING |

记录包含 id、customerId、sku、vendor、syncType、direction、status、retryCount、createdAt、updatedAt、errorMessage。失败原因仅返回 ADAPTER_CALL_FAILED。原命令标识、请求和外部响应正文不下发。工作区或身份改变后，清空记录与总数，丢弃旧请求的迟到响应。

| HTTP | 客户端处理 |
| --- | --- |
| 400 | 检查供应商、SKU、页码、页大小或记录标识 |
| 401 | 清除登录会话 |
| 403 | 清空受限数据，重新核对工作区和授权 |
| 404 | 记录不存在或当前范围不可见，不展示旧值 |
| 409 | 当前记录不可重试，重新查询状态 |
| 503 | 依赖未装配、校验不可用或回执不可信。重试命令可能已入队，先重查，禁止自动重复提交 |

## Integration 接线和验收

当前未注册生产 CrmSyncGateway，四条路径在权限通过后返回 503。禁止从旧 crm_sync_records 推断归属或重放 payload。没有后台模拟投递，首次 CRM 请求与其他适配器接口仍需各自验证。

1. 唯一网关从可信服务身份建立连接。Integration 独立校验主体、操作、四元组、渠道和供应商。按精确标识匹配，在查询、排序、分页和计数前限制范围。列表与总数使用同一快照。按 SKU 查询也须满足全部范围。
2. 人工重试仅处理出站 FAILED 记录。命令所有者在同一事务内复核授权、原命令、记录标识、归属、当前状态与版本。按原命令与版本去重，持久化入队事实后返回原请求和同一绑定的新版本，重试次数增加一次。最终送达依赖渠道确认。
3. 联验同号跨租户、跨 Maison、大小写与重音差异，授权撤销、并发点击、提交后断连、事务回滚和重复投递。需要真实数据源与消息回执，BFF 的模拟网关测试仅证明请求和回执校验。
