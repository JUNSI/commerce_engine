# Commerce Engine Architecture Decisions

## D-04: Compatible Coexistence
- **Status**: Confirmed
- **Date**: 2026-12-10
- **Decision**: New runtime applications and legacy independent services must coexist for at least 6 months.
- **Rationale**: Avoid big-bang migration risk; allow gradual traffic shifting.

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

## D-VS10 — Approval review and release share the workspace lock
- **Status**: Proposed
- **Date**: 2026-12-21
- **Decision**: Management derives the workspace from the authorized draft after locking it. The review source reads the active version through ReleaseActivationService.lockReviewBaseline in the same writable transaction as the approval write. Only a provisioned workspace with a null head and no prior activation can use the initial baseline.
- **Rationale**: Holding the release head through the decision keeps a concurrent activation from changing the baseline during validation. The same receipt checks apply at review and publication. This internal operation grants no permission and exposes no HTTP route.
