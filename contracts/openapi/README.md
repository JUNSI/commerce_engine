# OpenAPI Contracts

OpenAPI specs are partitioned by lifecycle:

- **`active/`** — contracts owned by the default-runtime architecture (Admin BFF + 4 Runtime domains). These are lit by CI, covered by `scripts/check_openapi_coverage.py`, and used to generate typed clients.
- **`legacy/`** — historical service contracts retained for reference/rollback only. They are not consumed by default deployments; related Admin Console modules are gated behind `CE_ADMIN_MODULES_*` flags (default `false`).
- **`_common.yaml`** — shared envelopes (`Result`, `Error`, `FieldError`), parameters and responses. Moved specs reference it via `../_common.yaml#/...`.

## Rules

1. Add new runtime endpoints under `active/` and document `operationId`, summary, error responses (`400/401/403/404/409/429/503`) using `../_common.yaml`.
2. Do not add retired write endpoints (`/api/v1/configs`, `/api/v1/flags`) to active contracts.
3. Keep `contracts-manifest.yaml` in sync when adding/removing/demoting a spec; `python3 scripts/check_openapi_coverage.py` enforces classification, shared error-model presence, relative `$ref` resolution and compatibility matrix presence.
4. Regenerate typed Admin Console clients with `cd admin-console && npm run generate` after changing active specs. Stale generated output fails `npm run verify`.
5. Breaking changes require a new major version or a new versioned path; see `COMPATIBILITY_MATRIX.md`.
