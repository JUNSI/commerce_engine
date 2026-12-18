# CRM 同步、标签查询和人工重试

请求必须携带单一 Bearer 凭据。服务端从在线验证结果获取操作人、当前 tenant、Maison、市场、销售法律实体及渠道范围。请求头和正文不能补充授权。查询要求 `ic:adp:view`，首次提交和重试要求 `ic:adp:edit`。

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

当前未注册生产 CrmSyncGateway，下列及上述路径的合法请求在权限通过后返回 503。禁止从旧 crm_sync_records 推断归属或重放 payload。没有后台模拟投递。

1. 唯一网关从可信服务身份建立连接。Integration 独立校验主体、操作、四元组、渠道和供应商。按精确标识匹配，在查询、排序、分页和计数前限制范围。列表与总数使用同一快照。按 SKU 查询也须满足全部范围。
2. 人工重试仅处理出站 FAILED 记录。命令所有者在同一事务内复核授权、原命令、记录标识、归属、当前状态与版本。按原命令与版本去重，持久化入队事实后返回原请求和同一绑定的新版本，重试次数增加一次。最终送达依赖渠道确认。
3. 联验同号跨租户、跨 Maison、大小写与重音差异，授权撤销、并发点击、提交后断连、事务回滚和重复投递。需要真实数据源与消息回执，BFF 的模拟网关测试仅证明请求和回执校验。

## 首次同步与标签查询

路径均相对于 `/admin/api/v1/crm/{vendor}`。标识按原文精确匹配。列表要求 1 至 100 个不重复的有效标识。以下写操作只返回 `data.syncRecordId` 和 `data.status=PENDING`。客户端需从同步记录查询最终状态，超时或 503 后先对账。

| 方法及路径 | 请求正文 | 操作 |
| --- | --- | --- |
| POST /sync-contact | customerId | CONTACT |
| POST /contacts/{customerId}/tags | tags 数组 | ADD_TAGS |
| POST /contacts/{customerId}/tags/remove | tags 数组 | REMOVE_TAGS |
| GET /contacts/{customerId}/tags | 无，返回 customerId 和 tags 数组 | READ_TAGS |
| POST /campaigns/{campaignId}/send | customerIds 数组 | CAMPAIGN |
| POST /track-event | customerId、eventType | EVENT |
| POST /sync-product | sku | PRODUCT |

仅兼容旧商品页的 name、price、category、status 展示字段，服务端忽略这些值。profile、content、properties、自报范围和其他扩展字段返回 400。

Integration 的生产网关须默认关闭。开启前由 Integration 从可信来源解析唯一命令，验证供应商绑定、四元组、渠道、目标、操作和授权。活动须验证获批内容和每位收件人的同意，事件须定位唯一原始事件。不得仅凭客户与事件类型构造事件。缺失、歧义或部分不可见时拒绝整批，不读标签、不入队。

计划绑定原请求、唯一渠道、所有者命令 ID 和来源版本。读取标签前复核授权和快照。写入时在同一事务内复核全部条件，按原命令和版本去重，持久化入队事实后才返回回执。来源版本与新同步记录自身的版本独立。回执校验无法撤回已提交的投递。启用前需实测撤权、同号跨域、并发重复请求、事务回滚、提交后断连和投递对账。

## 分群定义

管理端仅保存本地定义。criteria 是不执行的文本，active 仅表示定义状态。没有可信的成员计数或外部激活回执时，界面应显示未知。禁止用分群定义直接推断营销同意或投递资格。

开关 `ce.management.crm-segments.enabled` 默认关闭。通过认证与权限检查的合法请求在未启用时返回 503。Platform 需先纳入 Management 统一迁移，参见 [候选结构](src/test/resources/management_crm_segments.sql)。默认空授权表，运行时账号只读 grants，授权写入、撤销由受控管理流程完成。旧 crm_segments 无工作区归属，不复制、不回退。停用时关闭开关，保留数据。

以 `/admin/api/v1/crm/{vendor}/segments` 为根路径。服务端按已验证主体、tenant、Maison、市场、销售实体、供应商与允许渠道精确匹配一条授权。多渠道歧义、没有授权或写入时缺少 can_edit 均返回 403。授权表不能替代 ic:adp:view 或 ic:adp:edit。写事务锁定授权行并校验目标归属和版本。

| 请求 | 约束 |
| --- | --- |
| GET ?page=0&size=10 | 每页 1 至 100 条，返回 data、total、page、size、hasNext。记录携带 id、vendor、revision、createdAt、updatedAt 及定义字段 |
| POST | 必填 segmentId、name。可选 description、criteria、segmentType（TAG、SEGMENT、LIST、GROUP，默认 TAG）、active（默认 true）。返回 revision=1 的记录 |
| PUT /{id}?revision={revision} | 完整替换定义，正文仅含上述定义字段，成功返回新版本 |
| DELETE /{id}?revision={revision} | 仅删除本范围的指定版本 |

表单不得回传 vendor、memberCount、id、时间戳、revision 或授权字段。缺少版本和非法输入返回 400，目标不可见返回 404，同范围重复 segmentId 或版本过期返回 409。冲突后重新加载，禁止以新版本自动覆盖。身份、工作区或渠道变化时清空表单和缓存，忽略旧请求返回值。
