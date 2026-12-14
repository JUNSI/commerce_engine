# Commerce Engine execution rules

Read [TEAM](docs/development/TEAM.md) and your role handoff on dev-juli.
CE-Core keeps the existing coordinator Goal. Others use their own accounts,
threads and clones. Resume from the latest `docs/development/CHECKPOINT.md`,
your Issue/PR and `docs/development/EXECUTION.md`. Deliver Version S first. Read the selected
package in `docs/development/VERSION-S.md`, its P0 entries and relevant code.
Keep all 32 original tasks, their acceptance criteria and dependencies.
Defer M-only work. For UI use
`admin-console/UX.md` and respect `docs/development/COLLEAGUE-HANDOFF.md`.

- Implement CE only. OMS owns inventory allocation/reservation/fulfilment;
  SAP owns enterprise records. No local fake success for external operations.
- Follow D-01/02/03/07 and D-09–14 in EXECUTION.md. Tenant, Maison, legal entity, payment
  merchant and inventory ownership are separate. Keep transaction snapshots.
- Preserve frontend inputs and allow approved safe continuation on dependency
  failure. UNKNOWN is not success. Risky fallback policies remain disabled
  until approved. Never invent prices, stock, credentials or business consent.
- Use disjoint scopes and push only your own development branches. In
  `JUNSI/commerce_engine` the three agents may open Issues/PRs, comment, reply,
  request reviews and review each other. Check role messages at checkpoints.
  Only Core integrates into `codex/ce-integration`, updates CHECKPOINT and
  fast-forwards `origin/dev-juli`. No force pushes, main/master pushes or merges,
  deployments, production access, real customer data, shared credentials or unapproved external uploads.
- No new major dependencies, architecture changes, requirements or public
  contract changes outside the agreed plan. Record a decision blocker instead.
- `tasks.json` is the only P0 status ledger. Only Core writes it. Reviewers
  comment without editing the author’s branch. One writer per shared resource.
- A ready task has integrated prerequisites and available verification tools.
  Partial groundwork is allowed but cannot close the task or satisfy dependencies.
- Follow implement -> scoped checks -> risk-based review -> fix -> commit ->
  integration checks -> checkpoint. High-risk work requires independent review
  of the exact candidate revision and meaningful fault/concurrency/security tests.
- No skipped checks disguised as passes, weakened assertions, `|| true`,
  `--passWithNoTests`, or blanket suppression of pre-existing failures.
- Verify test discovery and nonzero executed tests, not just process exit codes.
  H2/create-drop tests do not establish MySQL/Flyway correctness; mocked UI tests
  do not establish backend security. Follow the gate matrix in EXECUTION.md.
- Persist commit, commands/results, acceptance evidence, review and next action
  at each meaningful checkpoint. Never mark incomplete work verified/integrated.
- On resume compare saved revisions with Git and dirty files before editing.
  Preserve unrelated changes. Re-run checks only after changes or invalid evidence.
- After two attempts with the same failure and no new evidence, change diagnostic
  approach or escalate model/reviewer; do not loop. Continue independent tasks.
- Use native Goals, worktrees and short-lived subagents; no custom scheduling,
  usage monitoring, auto-resume service, or background polling framework.

Harness: `make harness-check`; capabilities: `make harness-doctor`.
Task context: `python3 scripts/ce_harness.py show P0-06`.
Git and actual test evidence remain authoritative; the checker is not a security
boundary and cannot prove that an agent's recorded evidence is truthful.
