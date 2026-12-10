# Commerce Engine Agent Workflow

## Core Rules

1. **Never modify plan files** — Read-only reference; create new versions instead.
2. **Save code version before major changes** — `git tag v<date>-pre-<feature>`.
3. **Compile before commit** — `./mvnw clean compile -Dmaven.test.skip=true` must pass.
4. **Run harness before merge** — `make harness-check` must pass.
5. **Feature toggle for risky changes** — Use `@ConditionalOnProperty` with default `false`.
6. **Database migrations must be idempotent** — Use `IF NOT EXISTS` / `DROP IF EXISTS`.
7. **Preserve existing tests** — Do not delete working tests; add new ones.
8. **Document decisions** — Add entries to `docs/development/DECISIONS.md`.
9. **Progressive exposure** — Default new features off; enable after validation.
10. **Rollback ready** — Every change must be reversible via feature flag or git revert.

## Development Flow

```
Plan -> Version Save -> Implement -> Compile -> Test -> Harness -> Web E2E -> Commit
```

## Decision Log Format

```markdown
## D-XX: Title
- **Status**: Proposed / Confirmed / Deprecated
- **Date**: YYYY-MM-DD
- **Decision**: What was decided
- **Rationale**: Why
```
