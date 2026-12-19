/**
 * Frontend permission model aligned with backend Role enum.
 * Source: platform/common-security/src/main/java/.../Role.java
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

export const ROLE_PERMISSIONS: Record<RoleKey, string[]> = {
  ops: ['oc:order:view', 'oc:order:handle', 'oc:order:edit', 'oc:order:export', 'oc:order:bulk',
        'oc:payment:view', 'oc:inventory:view', 'oc:care:view', 'oc:customer:view', 'oc:customer:mask'],
  ops_lead: ['oc:order:view', 'oc:order:handle', 'oc:order:edit', 'oc:order:intercept',
             'oc:order:export', 'oc:order:bulk', 'oc:payment:view', 'oc:payment:refund',
             'oc:inventory:view', 'oc:inventory:adjust', 'oc:care:view', 'oc:care:handle',
             'oc:customer:view', 'oc:customer:mask', 'oc:customer:edit', 'dc:dashboard:view', 'dc:report:view', 'dc:report:export'],
  cs: ['oc:order:view', 'oc:care:view', 'oc:care:handle', 'oc:customer:view', 'oc:customer:mask'],
  cs_ext: ['oc:order:view', 'oc:care:view', 'oc:customer:view'],
  fin: ['oc:order:view', 'oc:payment:view', 'oc:customer:view',
        'dc:report:view', 'dc:report:export', 'ic:rec:handle', 'oc:order:intercept'],
  ecom_mgr: ['oc:order:view', 'oc:order:handle', 'oc:order:edit',
             'oc:payment:view', 'oc:inventory:view', 'oc:customer:view', 'oc:customer:mask',
             'dc:dashboard:view', 'dc:report:view', 'dc:report:export'],
  risk_rev: ['oc:order:view', 'oc:customer:view', 'oc:customer:mask'],
  integrator: ['oc:inventory:view', 'ic:adapter:view', 'ic:adapter:config',
               'ic:adapter:switch', 'ic:mapping:view', 'ic:mapping:edit', 'ic:dlq:view', 'ic:dlq:retry',
               'ic:cert:manage', 'ic:webhook:manage', 'ic:rec:handle', 'sc:config:view', 'sc:config:edit',
               'dp:api:view', 'dp:api:playground'],
  sys_admin: ['*'],
  security: ['sc:user:view', 'sc:role:view', 'sc:audit:view',
             'sc:review:activate', 'ic:cert:manage'],
  auditor: ['oc:order:view', 'oc:payment:view', 'oc:inventory:view',
            'oc:care:view', 'oc:customer:view', 'ic:adapter:view', 'ic:mapping:view', 'ic:dlq:view', 'av:view',
            'sc:user:view', 'sc:role:view', 'sc:config:view', 'sc:audit:view', 'sc:audit:export',
            'dc:dashboard:view', 'dc:report:view', 'dc:report:export'],
  store_manager: ['oc:order:view', 'oc:inventory:view', 'oc:store:view', 'oc:store:edit',
                  'oc:customer:view', 'oc:customer:mask', 'dc:dashboard:view'],
  fraud_analyst: ['oc:order:view', 'oc:customer:view', 'oc:customer:mask',
                  'dc:dashboard:view', 'dc:report:view'],
  sa: ['oc:order:view', 'oc:order:handle', 'oc:order:edit', 'oc:customer:view', 'oc:customer:mask',
       'oc:payment:view', 'oc:inventory:view'],
}

export function hasPermission(roles: string[], permission: string): boolean {
  return roles.some(r => {
    const perms = ROLE_PERMISSIONS[r.toLowerCase() as RoleKey] || []
    return perms.includes('*') || perms.includes(permission)
  })
}

export function getUserRoles(): string[] {
  try {
    const stored = localStorage.getItem('user_roles')
    return stored ? JSON.parse(stored) : []
  } catch {
    return []
  }
}
