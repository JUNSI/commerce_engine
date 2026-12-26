# Synthetic Data Seed v1.1 (VS-05)

## Purpose and scope
Non-production, deterministic synthetic data for local/dev testing only. It contains no real customer data, no production credentials and never runs in production (`CE_ENV=prod` is rejected).

## Authoritative seed entry
1. Start the local H2 stack with synthetic seeding enabled (`scripts/run-local-h2-verify.sh start` sets `CE_SYNTHETIC_ENABLED=true`).
2. Verify/repeat with:
   ```bash
   python3 scripts/synthetic-seed.py --check-idempotent
   ```
   Output includes stable `summaryHash`, `seedVersion=synthetic-v1.1`, `referenceData` counts and `priceSource` provenance.
3. Reference catalog endpoint (requires authenticated workspace token, synthetic enabled):
   `GET http://127.0.0.1:8113/api/v1/synthetic/reference-data`

## Seeded resources
- 2 Maisons: `maison-a` (Cartier brand `cartier`) and `maison-b` (Van Cleef brand `van-cleef`) plus Group workspace `group-richemont` with governance-only capabilities.
- 3 channels per Maison: `web`, `crc`, `retail`.
- 3 stores per brand (retail, web, crc), each with `sellingEntityId` and `synthetic=true`.
- Registered and VIC identities per Maison (`SYN-CUST-REG-*`, `SYN-CUST-VIC-*`).
- Selling entities (`SE-CARTIER-CN`, `SE-VCA-CN`), simulated merchants (`MERCH-CARTIER-*`, `MERCH-VCA-*`), products with explicit `SYNTHETIC_PRICE_BOOK` / `synthetic-v1` price source, OMS A (`oms-baison`) for `maison-a` and OMS B (`oms-baozun`) for `maison-b`, and ownership facts for each resource.
- Commerce price book seeded by `CommerceSyntheticDataInitializer` with the same explicit source/version.

## Cleanup / reset
- Local in-memory H2 databases are discarded by:
  ```bash
  rm -f services/auth-forwarder-service/dump.rdb
  scripts/run-local-h2-verify.sh stop
  scripts/run-local-h2-verify.sh start
  python3 scripts/synthetic-seed.py --check-idempotent
  ```
- Legacy Admin BFF `DataSeeder` is disabled in the local H2 stack (`ADMIN_BFF_LEGACY_SEED_ENABLED=false`) so it cannot mix legacy demo orders/payments/customers with the authoritative synthetic seed.
- Persistent environments must be torn down/re-provisioned as a non-production environment; synthetic records are marked `synthetic=true` and must never be mixed with real customer data.

## Provenance
- `seedVersion`: `synthetic-v1.1`
- `source`: `SYNTHETIC_SEED`
- price source: `SYNTHETIC_PRICE_BOOK`, version `synthetic-v1`
