# P0-01 migration inventory

Groundwork against a1f5e4b, 2026-11-28. No migration has been rewritten, renumbered,
repaired, or applied to a customer database. P0-01 remains in progress.

## Current execution sources

CommonPersistenceAutoConfiguration loads FlywayConfig, which configures broad
classpath:db/migration plus a service subdirectory. Common-persistence packages
V2__outbox.sql; all 24 services package the same script, causing classpath overlap.
All 24 base service YAMLs enable baseline-on-migrate. Deploy service migrations
are not packaged. Infra Compose mounts only deploy/db-migrations/init, not each
service's SQL chain. Two families therefore cannot simply be run together.

23 of 24 V1 pairs are byte-identical; admin-bff differs in timestamp precision.
The filename checker identifies 9 duplicate version groups across 8 services.
Deploy-only V2 scripts create domain tables absent from resource chains. These
are not interchangeable schema histories.

## Concrete conflicts to test

- Resource order V3 renames legacy item columns already renamed in V1; V4 adds
  orders.version which V1 already creates.
- Resource inventory V3 references sku/available_qty/reserved_qty/locked_qty while
  V1 creates sku_id/quantity_available/quantity_reserved.
- Resource catalog V2 alters products created only in the deploy V2 family.
- Deploy payment V2 alters refunds without an earlier deploy create for refunds.
- Import-export and retail-document V1 use unquoted hyphenated table names.
- ADD COLUMN IF NOT EXISTS and DROP INDEX IF EXISTS syntax must be exercised on
  real MySQL8; filenames and H2 cannot establish supported syntax.

## Implementation direction within the approved task

Preserve legacy bytes and history. Introduce explicit application-owned canonical
locations with forward-only supported adoption and no automatic baselining of
unknown nonempty schemas. Before DDL, distinguish empty, known-supported legacy,
canonical and unknown/failed/checksum-mismatched histories and schema shapes.
Unknown cases stop. Existing legacy history must remain untouched.

Build schema from actual entity expectations and verify seeded IDs, amounts and
relations before/after representative legacy V1 adoption; prove clean init,
repeat execution and negative histories on disposable MySQL. Do not make admin
legacy order/payment tables establish management ownership of business writes.
P0-03 decides assembly within the already-approved four-application design.

No deployed-instance history export is available. Representative fixture upgrades
can be verified locally; they do not establish a real customer's upgrade safety.
This is a requirement of P0-01 acceptance, not a reason to silently repair history.
