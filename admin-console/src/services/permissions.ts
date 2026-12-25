/**
 * Frontend permission model aligned with backend Role enum.
 * Keep keys in sync with platform/common-security/.../Role.java.
 */

export type RoleKey =
  | 'ops'
  | 'ops_lead'
  | 'cs'
  | 'cs_ext'
  | 'fin'
  | 'ecom_mgr'
  | 'risk_rev'
  | 'integrator'
  | 'sys_admin'
  | 'security'
  | 'auditor'
  | 'store_manager'
  | 'fraud_analyst'
  | 'sa'
  | 'viewer'

const POLICY_READ = [
  'policy:release:read',
  'policy:release:verify',
]

const POLICY_AUTHOR = [
  'policy:release:create',
  'policy:release:validate',
]

const POLICY_APPROVER = [
  'policy:release:approve',
]

const POLICY_RELEASER = [
  'policy:release:prepare',
  'policy:release:activate',
  'policy:release:revoke',
  'policy:release:rollback',
]

const APPROVAL_VIEW = ['sc:approval:view']
const APPROVAL_HANDLE = ['sc:approval:handle']

export const ROLE_PERMISSIONS: Record<RoleKey, string[]> = {
  ops: [
    'oc:order:view', 'oc:order:handle', 'oc:order:edit', 'oc:order:export', 'oc:order:bulk',
    'oc:payment:view', 'oc:payment:handle', 'oc:inventory:view', 'oc:care:view', 'oc:customer:view', 'oc:customer:mask', 'av:view',
  ],
  ops_lead: [
    'oc:order:view', 'oc:order:handle', 'oc:order:edit', 'oc:order:intercept',
    'oc:order:export', 'oc:order:bulk', 'oc:payment:view', 'oc:payment:handle', 'oc:payment:refund',
    'oc:risk:handle', 'oc:inventory:view', 'oc:inventory:adjust', 'oc:care:view', 'oc:care:handle',
    'oc:customer:view', 'oc:customer:mask', 'oc:customer:edit',
    'dc:dashboard:view', 'dc:infra:view', 'dc:report:view', 'dc:report:export', 'av:view', 'ic:rec:view',
    'ic:adapter:operate',
    ...POLICY_READ, ...POLICY_AUTHOR, ...POLICY_APPROVER, ...POLICY_RELEASER,
    ...APPROVAL_VIEW, ...APPROVAL_HANDLE,
  ],
  cs: ['oc:order:view', 'oc:care:view', 'oc:care:handle', 'oc:customer:view', 'oc:customer:mask'],
  cs_ext: ['oc:order:view', 'oc:care:view', 'oc:customer:view'],
  fin: [
    'oc:order:view', 'oc:payment:view', 'oc:customer:view',
    'dc:report:view', 'dc:infra:view', 'dc:report:export', 'ic:rec:handle', 'ic:rec:view', 'oc:order:intercept', 'av:view',
    ...POLICY_READ, ...POLICY_APPROVER, ...APPROVAL_VIEW, ...APPROVAL_HANDLE,
  ],
  ecom_mgr: [
    'oc:order:view', 'oc:order:handle', 'oc:order:edit',
    'oc:payment:view', 'oc:payment:handle', 'oc:inventory:view', 'oc:customer:view', 'oc:customer:mask',
    'dc:dashboard:view', 'dc:infra:view', 'dc:report:view', 'dc:report:export', 'ic:adapter:operate',
    ...POLICY_READ, ...POLICY_AUTHOR, ...POLICY_RELEASER,
  ],
  risk_rev: ['oc:order:view', 'oc:risk:handle', 'oc:customer:view', 'oc:customer:mask'],
  integrator: [
    'oc:inventory:view', 'ic:adapter:view', 'ic:adapter:config', 'ic:adapter:operate',
    'ic:adapter:lifecycle', 'ic:adapter:switch',
    'ic:adapter:probe', 'ic:adapter:availability',
    'ic:mapping:view', 'ic:mapping:edit', 'ic:dlq:view', 'ic:dlq:retry',
    'ic:cert:manage', 'ic:webhook:manage', 'ic:rec:handle', 'ic:rec:view', 'sc:config:view', 'sc:config:edit', 'sc:config:approve', 'av:view',
    'sc:saga:view', 'sc:saga:edit', 'sc:saga:approve', 'sc:saga:activate',
    'dp:api:view', 'dp:api:playground', 'dc:infra:view',
  ],
  sys_admin: ['*'],
  security: [
    'sc:user:view', 'sc:role:view', 'sc:audit:view', 'sc:audit:export',
    'sc:review:activate', 'ic:cert:manage', ...APPROVAL_VIEW, 'av:view',
  ],
  auditor: [
    'oc:order:view', 'oc:payment:view', 'oc:inventory:view', 'oc:care:view', 'oc:customer:view',
    'ic:adapter:view', 'ic:mapping:view', 'ic:dlq:view', 'av:view', 'ic:rec:view',
    'sc:user:view', 'sc:role:view', 'sc:config:view', 'sc:saga:view', 'sc:audit:view', 'sc:audit:export',
    ...APPROVAL_VIEW, ...POLICY_READ,
    'dc:dashboard:view', 'dc:infra:view', 'dc:report:view', 'dc:report:export',
  ],
  store_manager: [
    'oc:order:view', 'oc:inventory:view', 'oc:store:view', 'oc:store:edit',
    'oc:customer:view', 'oc:customer:mask', 'dc:dashboard:view', 'dc:infra:view',
  ],
  fraud_analyst: [
    'oc:order:view', 'oc:customer:view', 'oc:customer:mask', 'oc:risk:handle',
    'dc:dashboard:view', 'dc:infra:view', 'dc:report:view',
  ],
  sa: [
    'oc:order:view', 'oc:order:handle', 'oc:order:edit', 'oc:customer:view', 'oc:customer:mask',
    'oc:payment:view', 'oc:payment:handle', 'oc:inventory:view',
  ],
  viewer: [
    'oc:order:view', 'oc:payment:view', 'oc:care:view', 'oc:customer:view',
    'ic:adapter:view', 'ic:mapping:view', 'av:view', 'ic:rec:view', 'dp:api:view',
    'sc:config:view', 'sc:saga:view', 'sc:audit:view', ...APPROVAL_VIEW, ...POLICY_READ,
    'dc:dashboard:view', 'dc:infra:view', 'dc:report:view',
  ],
}

export function hasPermission(roles: string[], permission: string): boolean {
  return roles.some((r) => {
    const perms = ROLE_PERMISSIONS[r.toLowerCase() as RoleKey] || []
    return perms.includes('*') || perms.includes(permission)
  })
}

export function hasAnyPermission(roles: string[], permissions: string[]): boolean {
  return permissions.some((p) => hasPermission(roles, p))
}

export function getUserRoles(): string[] {
  try {
    const stored = localStorage.getItem('user_roles')
    return stored ? JSON.parse(stored) : []
  } catch {
    return []
  }
}
