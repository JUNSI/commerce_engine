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

## D-VS10 — Durable application delivery evidence
- **Status**: Proposed
- **Date**: 2026-12-21
- **Decision**: Management binds the verified workload principal and its assignment ID to one application per workspace. Platform provisions a new, never-reused assignment ID for every rotation. Report bodies carry no authenticated identity. Delivery writes take the workspace head lock, then lock the binding and append evidence. Activation checks the current binding and installed digests under the same locks. Conflicting reports at one sequence block activation. Revocation is terminal for the release and assignment, including delayed revocation.
- **Rationale**: Restart, redelivery, and rotation must preserve the three independent readiness decisions. A receipt cannot change the active pointer or revoke a previously issued runtime snapshot. The proposed Management V9 follows V8 and requires migration review and trusted workload integration before enablement.

## D-VS10 — Management activation wiring
- **Status**: Proposed
- **Date**: 2026-12-26
- **Decision**: The Management API registers the JDBC delivery authority and one shared review baseline and activation service only with ce.configuration-drafts.http.enabled, ce.configuration-drafts.approvals.enabled and ce.management.release.enabled all true. The Worker profile excludes this configuration. Require one upstream release authorization source, one authenticated workload source, one publication check and one local JDBC and transaction manager pair. Exclude the delivery authority itself from upstream authorization selection.
- **Rationale**: Approval and activation must lock the same workspace head. Missing or ambiguous trust sources must prevent startup when explicitly enabled. Keep the release flag off pending Management V8/V9, trusted evidence, workload identity and operational approval. Disabling it removes the internal wiring without modifying release history.
