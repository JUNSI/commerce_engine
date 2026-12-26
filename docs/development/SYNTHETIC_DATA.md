# VS-05 · Active-runtime synthetic data initializer/verifier

## Purpose

Provide a repeatable, non-production synthetic-data check for the local/unified Commerce Engine candidate. It uses only the public dev-login and Management/Commerce/Integration HTTP APIs; it never inserts SQL, real customer data, or production credentials.

This supersedes the unhardened raw-SQL candidate in #34, which Core rejected for missing Admin BFF tables, field mismatches, auto-increment ID linkage, and cross-scope cleanup risk. That SQL must not be executed against any database before security remediation.

## Prerequisite

Start the candidate stack with its synthetic initializer enabled (`CE_SYNTHETIC_ENABLED=true` for the local H2 stack). The verifier fails closed when any workspace or reference record is not marked synthetic, when an active policy release or connector landscape is missing, or when the price book lacks an explicit synthetic source/version.

## Usage

```bash
# Default local endpoints (ports 8104/8113/8110/8112)
python3 scripts/synthetic-seed.py

# Run verification twice against the same process and require identical summaries
python3 scripts/synthetic-seed.py --check-idempotent

# Optional local-only reset when scripts/run-local-h2-verify.sh exists
python3 scripts/synthetic-seed.py --reset --check-idempotent
```

Environment overrides:

- `CE_ENV`: must be one of `local`, `dev`, `test`, `ci`, `sit`, `staging`, `nonprod`, `non-production`; default `local`. `prod`/`production` and unknown values are rejected.
- `CE_ADMIN_URL` (8104), `CE_MANAGEMENT_URL` (8113), `CE_COMMERCE_URL` (8110), `CE_INTEGRATION_URL` (8112)
- `CE_SEED_USER` / `CE_SEED_PASSWORD`: local dev credentials only; defaults are local synthetic values, never production credentials.
- `CE_SEED_TENANT`: optional fallback tenant for workspace discovery when the dev JWT carries no tenant claim.

The script prints a JSON summary and a short SHA-256 digest of the sorted summary; the `--check-idempotent` mode requires two consecutive summaries to be byte-for-byte equal. It does not log tokens or customer PII.

## Assertions

- Workspaces returned by `/api/v1/workspaces` are all `synthetic=true`; one Group and two Maison workspaces are expected.
- Each Maison session returns a scoped token whose `workspaceId`/tenant claims match the workspace; Group has no commercial brand portfolio.
- Each Maison covers three channels (`web`, `crc`, `retail`), has at least one synthetic Retail store, registered and VIC identities, a synthetic selling entity, simulated synthetic merchants, one of `oms-baison`/`oms-baozun`, and a synthetic product price source.
- Management returns an active policy release and effective configuration for each Maison; Integration returns a connector landscape; Group can read `/api/v1/synthetic/reference-data`.
- Reference data version is `synthetic-v1.1`, contains two Maisons, six stores (three per brand), two registered and two VIC identities, two selling entities, four simulated merchants, six products with `SYNTHETIC_PRICE_BOOK`, and two OMS bindings.
- Ownership facts are complete and marked synthetic.
- Commerce price book returns non-empty rows where every row has `source=SYNTHETIC_PRICE_BOOK` and a non-empty `priceVersion`.

## Local verification evidence (2026-12-26)

Against the local stack initialized with synthetic data (`CE_SYNTHETIC_ENABLED=true`), `python3 scripts/synthetic-seed.py --check-idempotent` returned exit 0 with identical summary digest `7fc289b7277b14ec` for both runs (`seedVersion=synthetic-v1.1`, 3 workspaces, 2 Maisons, 3 channels/Maison, 6 SKUs, 18 ownership facts, 2 OMS connectors, simulated PSP enabled).

## Scope and limitations

- No SQL seed is executed; actual initial seeding is owned by the runtime synthetic initializer in the unified candidate (Governance/Platform domain). On a candidate without that initializer, the verifier correctly fails closed.
- External OMS/PSP remain explicitly simulated; this verifier does not claim live external integration or production readiness.
- No production credentials, real customer PII, or cross-scope cleanup predicates are present.
