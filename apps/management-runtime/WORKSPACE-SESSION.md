# Admin 工作区会话

仅 management-api 且未启用 management-worker 时提供。部署须显式开启
`ce.management.operator-assignments.workspaces.enabled=true`，配置完整的
`ce.management.operator-assignments.workspaces.grants` 和受信的
`ce.identity.admin-verifier-url`。每条授权包含 subject、workspace-id、tenant、maison、market、seller。
测试以外必须使用 HTTPS。两个接口均要求单一 Authorization Bearer 凭据，响应禁止缓存。

## 新会话

1. 清除旧选择，使用当前凭据调用 `GET /admin/api/v1/auth/workspaces`。不带查询参数或 X-Workspace-Id。主体、角色及租户提示头不能授权。服务端在线验证并只返回当前主体与当前交易四元组的已部署授权，按 workspaceId 排序。
2. 从响应中选择一个完整对象，不能将不同来源的字段拼接。即使只有一个选项也要再次校验。切换到其他交易范围须先从身份服务取得该范围的可信会话，再重新发现。
3. 调用 `GET /admin/api/v1/auth/validate?workspaceId=w1&tenant=T1&maison=M1&market=CN&seller=S1`。五个查询参数必须各出现一次，使用 URL 编码。可选的单个 X-Workspace-Id 必须与查询值完全相同。
4. 要求 valid 为布尔 true，userId 和五个目标字段完整、精确匹配且仍属于发起请求的会话。之后才挂载受保护页面。此结果不授予业务操作权限。

发现响应示例

```json
{"userId":"alice","workspaces":[{"workspaceId":"w1","tenant":"T1","maison":"M1","market":"CN","seller":"S1"}]}
```

校验响应示例

```json
{"valid":true,"userId":"alice","workspaceId":"w1","tenant":"T1","maison":"M1","market":"CN","seller":"S1"}
```

## 切换和错误

登录、退出、换凭据、变更主体或任一范围字段时，先同步使旧会话代次失效，再取消请求、卸载旧页面和清理缓存。即使 A→B→A 的标识相同，首次 A 的结果也已过期。旧请求的成功及失败均不得更新状态、清凭据或跳转。

| 当前请求结果 | 行为 |
| --- | --- |
| 401 | 缺少、重复或失效的认证凭据。清理当前会话并重新认证 |
| 403 | 无可用范围或授权、目标不匹配或选择参数不合法。移除受保护内容，重新发现或切换身份 |
| 503 | 认证依赖或授权快照不可用。保持拒绝，允许重查 |
| 路由未启用、网络失败、响应不完整 | 保持拒绝，不用缓存或本地角色补齐 |
