# Commerce Engine Architecture Decisions

## D-04: Compatible Coexistence
- **Status**: Confirmed
- **Date**: 2026-12-10
- **Decision**: New runtime applications and legacy independent services must coexist for at least 6 months.
- **Rationale**: Avoid big-bang migration risk; allow gradual traffic shifting.

## D-VS10 — Recheck the approved publication inside Management
- **Status**: Proposed
- **Date**: 2026-12-26
- **Decision**: With the Management API draft, approval and release switches enabled, pass the verified credential and exact publication candidate to the unique proxied ApprovalService. The mandatory transaction retains the approval locks through the release write. Worker and mixed profiles do not register this adapter.
- **Rationale**: A previous approval receipt cannot authorize a different revision or publisher. Propagate rejection and transaction failures unchanged. Disable ce.management.release.enabled to withdraw the adapter without changing stored decisions.

## D-05: Gradual Ownership Enforcement
- **Status**: Confirmed
- **Date**: 2026-12-10
- **Decision**: Ownership isolation starts with sidecar recording, then AOP interception, then query rewriting.
- **Rationale**: Minimize disruption to existing queries; collect data before enforcement.

## D-06: Data-Driven Deprecation
- **Status**: Confirmed
- **Date**: 2026-12-10
- **Decision**: Deprecated behaviors (fallback, old proto packages) go through 4 stages: log → alert → block → delete.
- **Rationale**: Prevent production incidents from premature removal.
