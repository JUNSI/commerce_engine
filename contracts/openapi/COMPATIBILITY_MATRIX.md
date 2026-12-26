# Runtime API Contract Compatibility Matrix

- **Manifest**: `contracts/openapi/contracts-manifest.yaml`
- **Shared envelopes**: `_common.yaml` (`Result`, `Error`, `FieldError`)
- **Policy**: additive changes are allowed within a major contract version. Removing/renaming a path, method, required request field, or response field requires a new major version or a new versioned path. Deprecated fields remain documented for at least **2 minor releases** before removal.
- **Error model**: every non-2xx response uses HTTP status semantics plus `{ code, message, traceId?, timestamp, data?, errors? }` matching `GlobalExceptionHandler` / `Result.error(...)`. `code` is the stable machine-readable error code; `message` is human-readable; `traceId` is propagated from `TraceContext`.

| Contract | Lifecycle | Owner Runtime | Consumer(s) | Major | Compatibility gate |
|---|---|---|---|---|---|
| `active/admin-bff.yaml` | active | admin-bff | Admin Console, gateway | 0.1 / x-ce 1.0 | S0 OpenAPI coverage + Playwright mock/API contract tests |
| `active/configuration.yaml` | active | management-runtime | Admin Console, commerce-runtime (policy snapshot) | 1.0 | OpenAPI coverage + Management Runtime tests |
| `active/inventory.yaml` | active | integration-runtime | Admin Console, commerce-runtime | x-ce 1.0 | OpenAPI coverage + Integration Runtime tests |
| `active/order.yaml` | active | commerce-runtime | Admin BFF, commerce flows | x-ce 1.0 | OpenAPI coverage + Commerce Runtime tests |
| `active/cart.yaml` | active | commerce-runtime | Admin BFF, commerce flows | x-ce 1.0 | OpenAPI coverage + Commerce Runtime tests |
| `active/payment.yaml` | active | payment-runtime | Admin BFF, Payment Runtime flows | x-ce 1.0 | OpenAPI coverage + Payment Runtime tests |
| `active/runtime-s0.yaml` | active | commerce-runtime (joint payment intents) | Admin Console S0 transaction/continuity flows | x-ce 1.0 | OpenAPI coverage + full S0 tests |
| `active/transformation-gap-closure.yaml` | active | management-runtime (cross-runtime gap closure) | Admin Console, runtime clients, mock contract tests | x-ce 1.0 | OpenAPI coverage + compatibility baseline + SDK generation |
| `legacy/*.yaml` | legacy / retired | archived services | historical reference only | 0.1 | Not used for new clients; hidden by Admin Console module gates |

## Typed Clients

- **TypeScript (Admin Console)**: `npm run generate` (`admin-console/scripts/generate-api-client.js`) reads only `contracts/openapi/active/*.yaml` plus the manifest and writes `admin-console/src/generated/runtimeContracts.ts` (operation registry, typed result/error envelopes, generic transport contract). `npm run verify` runs `--check` to reject stale generated clients.
- **Java (Runtime-to-Runtime / BFF)**: `platform/common-web/.../client/RuntimeContractClient` wraps `InternalHttpClient` with typed JSON envelope/error decoding, timeout/circuit mapping, trace propagation and typed exceptions (`RuntimeContractException`). New BFF/Runtime clients should use this instead of raw `Map`/`WebClient` calls.
