# Version S v1 compatibility review

## Risk requests

POST /api/v1/detection/evaluate still accepts v1 numeric amounts. Only this legacy input defaults an absent currency to CNY. Explicit null, invalid ISO codes and amounts with more than two decimal places are errors. The preferred input supplies a decimal string and a currency explicitly. Both representations reach the same service as BigDecimal, without a floating-point decoding step.

| JSON amount and currency fields | Result |
| --- | --- |
| `"amount":100.20` | Legacy, CNY |
| `"amount":100.20,"currency":"CNY"` | Legacy, CNY |
| `"amount":"100.20","currency":"CNY"` | Preferred |
| `"amount":"100.20"` or `"amount":100.204` | HTTP 400 |

The numeric variant is deprecated for new consumers. No removal date is set. Preserve it through v1 unless a separate breaking change receives the required approvals and consumer migration plan. The gRPC adapter uses a separate request and does not send this HTTP money payload.

## JSON response inventory

Compared controller mappings, return types and repository Java, JS and TS callers at 45a93151. The Console generated API catalog is a documentation consumer. No direct execution client for these exact paths was identified outside tests in that scan. Dynamically constructed URLs, external clients and deployment-specific routing still require verification.

| Documented operations | Controller evidence and integration boundary |
| --- | --- |
| checkCompliance | ComplianceCheckController POST /api/v1/compliance/check returns Result of ComplianceCheck, including resultJson. |
| evaluateRisk | RiskCheckController POST /api/v1/detection/evaluate returns Result of RiskCheck, including triggeredRulesJson. MockMvc covers the envelope and v1 inputs. |
| dryRunSaga | SagaController POST /api/v1/sagas/dry-run returns Result of SagaDryRunResponse. |
| listAddresses, validateAddress | AddressController uses /api/v1/addresss and /{id}/verify. The documented /addresses paths have no confirmed equivalent. |
| verifyToken, refreshToken, mapChannelIdentity | AuthController uses /auth/verify with an Authorization header and top-level active. It does not implement /api/v1/auth/verify with data.valid. Never treat these responses as interchangeable, or use the catalog schema to grant access. No matching refresh or mapping handler was found. |
| loginWechat, createWechatUnifiedOrder | The WeChat aggregate controller exposes product and order reads. No matching login or unified order mapping was found. |
| getStandalonePrice | ProductController uses /api/v1/products. No matching standalone price mapping was found. |
| resolveConfig | ConfigurationController uses /api/v1/configuration. No matching /api/v1/configs/resolve mapping was found. |
| trackDelivery | DeliveryMethodController uses /api/v1/deliverys. No matching delivery tracking mapping was found. |

The ten unmatched operations describe target contracts only. Do not infer availability, change live routing, or switch existing clients to these envelopes on the basis of the catalog. Check producer and consumer payloads together before enabling them. The six file downloads keep their binary response bodies.
