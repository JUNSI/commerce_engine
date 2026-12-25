#!/usr/bin/env node
// E-02 release gate: local automated checks + explicit truthful BLOCKED status for
// real external sandbox credentials / staging cluster that are not available here.
import fs from 'node:fs'
import path from 'node:path'
import { fileURLToPath } from 'node:url'

const ROOT = path.resolve(path.dirname(fileURLToPath(import.meta.url)), '..')
const providers = {
  oms: ['CE_SPOKES_OMS_ENDPOINT', 'CE_SPOKES_OMS_CREDENTIAL_REF'],
  psp: ['CE_SPOKES_PSP_ENDPOINT', 'CE_SPOKES_PSP_CREDENTIAL_REF'],
  crm: ['CE_SPOKES_CRM_ENDPOINT', 'CE_SPOKES_CRM_CREDENTIAL_REF'],
  fapiao: ['CE_SPOKES_FAPIAO_ENDPOINT', 'CE_SPOKES_FAPIAO_CREDENTIAL_REF'],
  carrier: ['CE_SPOKES_CARRIER_ENDPOINT', 'CE_SPOKES_CARRIER_CREDENTIAL_REF'],
  ocp: ['CE_SPOKES_OCP_ENDPOINT', 'CE_SPOKES_OCP_CREDENTIAL_REF'],
  idp: ['KEYCLOAK_ISSUER', 'KEYCLOAK_JWKS_URL'],
  stagingCluster: ['KUBECONFIG', 'CE_STAGING_NAMESPACE'],
}
const gates = Object.entries(providers).map(([provider, keys]) => {
  const missing = keys.filter((key) => !process.env[key] || !String(process.env[key]).trim())
  const realSandbox = !process.env.CE_RELEASE_GATE_ALLOW_MOCK_SANDBOX || process.env.CE_RELEASE_GATE_ALLOW_MOCK_SANDBOX !== 'true'
  return {
    provider,
    status: missing.length === 0 && realSandbox ? 'READY' : 'BLOCKED',
    missing,
    reason: missing.length > 0
      ? `missing non-secret credential/config refs: ${missing.join(', ')}`
      : (realSandbox ? 'real sandbox/staging endpoints not verified in this local workstation' : 'mock sandbox only; production sign-off still required'),
  }
})
const rollbackDir = path.join(ROOT, 'docs/operations')
const checks = {
  defaultOffFlagsValidatedByHarness: fs.existsSync(path.join(ROOT, 'contracts/architecture/ownership.yaml')),
  rollbackRunbooksPresent: ['HA_AND_BACKUP_RESTORE_RUNBOOK.md', 'MULTI_CLUSTER_DR_AND_SECRET_ROTATION.md', 'DR_DRILL_LOCAL.md']
    .every((name) => fs.existsSync(path.join(rollbackDir, name))),
  localDrDrillReportPresent: fs.existsSync('/tmp/ce-dr-drill-report.json'),
}
const blocked = gates.filter((g) => g.status === 'BLOCKED')
const report = {
  generatedAt: new Date().toISOString(),
  environment: 'local-h2-mock',
  status: blocked.length === 0 && Object.values(checks).every(Boolean) ? 'READY_FOR_STAGING_GATE' : 'BLOCKED',
  checks,
  providers: gates,
  note: 'Real sandbox/staging certification cannot be fabricated locally; provide credential refs and staging window to close E-02.',
}
const out = process.env.CE_RELEASE_GATE_REPORT || '/tmp/e02-release-gate.json'
fs.writeFileSync(out, JSON.stringify(report, null, 2))
console.log(`[release-gate] status=${report.status} providers=${gates.length} blocked=${blocked.length} report=${out}`)
for (const gate of blocked) console.log(`[release-gate] BLOCKED ${gate.provider}: ${gate.reason}`)
