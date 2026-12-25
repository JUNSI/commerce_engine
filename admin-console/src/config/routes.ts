export type WorkspaceType = 'group' | 'maison'

export interface RouteMeta {
  path: string
  titleKey: string
  breadcrumbKey?: string
  permissions?: string[]
  workspaceTypes?: WorkspaceType[]
}

/**
 * Route metadata drives TopBar breadcrumbs, menu highlighting and permission tests.
 * Keep paths aligned with App.tsx and PortalNav.tsx.
 */
export const ROUTE_META: RouteMeta[] = [
  { path: '/dashboard', titleKey: 'menu.dashboard', workspaceTypes: ['group', 'maison'] },
  { path: '/maisons', titleKey: 'menu.maisons', breadcrumbKey: 'menu.maisons', permissions: ['dc:dashboard:view'], workspaceTypes: ['group'] },
  { path: '/capabilities', titleKey: 'menu.platformCapabilities', breadcrumbKey: 'menu.platformCapabilities', permissions: ['dc:dashboard:view'], workspaceTypes: ['group'] },
  { path: '/commerce', titleKey: 'menu.tradeManagement', breadcrumbKey: 'menu.tradeManagement', permissions: ['oc:order:view'], workspaceTypes: ['maison'] },
  { path: '/oc/orders', titleKey: 'menu.orderMgmt', breadcrumbKey: 'menu.tradeManagement', permissions: ['oc:order:view'], workspaceTypes: ['maison'] },
  { path: '/oc/products', titleKey: 'menu.productMgmt', breadcrumbKey: 'menu.commerce', permissions: ['oc:order:view'], workspaceTypes: ['maison'] },
  { path: '/oc/customers', titleKey: 'menu.customerMgmt', breadcrumbKey: 'menu.commerce', permissions: ['oc:customer:view'], workspaceTypes: ['maison'] },
  { path: '/oc/campaigns', titleKey: 'menu.campaignMgmt', breadcrumbKey: 'menu.commerce', permissions: ['oc:order:view'], workspaceTypes: ['maison'] },
  { path: '/oc/aftersales', titleKey: 'menu.afterSalesMgmt', breadcrumbKey: 'menu.tradeManagement', permissions: ['oc:care:view'], workspaceTypes: ['maison'] },
  { path: '/oc/stores', titleKey: 'menu.storeMgmt', breadcrumbKey: 'menu.commerce', permissions: ['oc:order:view'], workspaceTypes: ['maison'] },
  { path: '/oc/payments', titleKey: 'menu.paymentMgmt', breadcrumbKey: 'menu.tradeManagement', permissions: ['oc:payment:view'], workspaceTypes: ['maison'] },
  { path: '/oc/risk-review', titleKey: 'menu.riskReview', breadcrumbKey: 'menu.tradeManagement', permissions: ['oc:order:view'], workspaceTypes: ['maison'] },
  { path: '/policy', titleKey: 'policy.title', breadcrumbKey: 'menu.businessPolicies', permissions: ['dc:dashboard:view'], workspaceTypes: ['maison'] },
  { path: '/ic/landscape', titleKey: 'integration.title', breadcrumbKey: 'menu.integrationLandscape', permissions: ['ic:adapter:view'], workspaceTypes: ['group', 'maison'] },
  { path: '/trace', titleKey: 'trace.title', breadcrumbKey: 'menu.trace', permissions: ['av:view'], workspaceTypes: ['maison'] },
  { path: '/av/waterfall', titleKey: 'av.waterfallTitle', breadcrumbKey: 'menu.avWaterfall', permissions: ['av:view'], workspaceTypes: ['maison'] },
  { path: '/av/replay', titleKey: 'av.replayTitle', breadcrumbKey: 'menu.avReplay', permissions: ['av:view'], workspaceTypes: ['maison'] },
  { path: '/av/reconciliation', titleKey: 'av.reconciliationTitle', breadcrumbKey: 'menu.avReconciliation', permissions: ['av:view'], workspaceTypes: ['maison'] },
  { path: '/av/graph', titleKey: 'av.graphTitle', breadcrumbKey: 'menu.avGraph', permissions: ['av:view'], workspaceTypes: ['maison'] },
  { path: '/av/mttr', titleKey: 'av.mttrTitle', breadcrumbKey: 'menu.avMttr', permissions: ['av:view'], workspaceTypes: ['maison'] },
  { path: '/av/adapters', titleKey: 'menu.integrationRuntime', breadcrumbKey: 'menu.integration', permissions: ['av:view'], workspaceTypes: ['maison'] },
  { path: '/av/degradation', titleKey: 'av.degradationTitle', breadcrumbKey: 'menu.avDegradation', permissions: ['av:view'], workspaceTypes: ['maison'] },
  { path: '/av/chaos', titleKey: 'av.chaosTitle', breadcrumbKey: 'menu.avChaos', permissions: ['av:view'], workspaceTypes: ['maison'] },
  { path: '/av/saga', titleKey: 'av.sagaTitle', breadcrumbKey: 'menu.avSaga', permissions: ['av:view'], workspaceTypes: ['maison'] },
  { path: '/av/scripts', titleKey: 'av.scriptsTitle', breadcrumbKey: 'menu.avScripts', permissions: ['av:view'], workspaceTypes: ['maison'] },
  { path: '/av/theater', titleKey: 'av.theaterTitle', breadcrumbKey: 'menu.avTheater', permissions: ['av:view'], workspaceTypes: ['maison'] },
  { path: '/av/*', titleKey: 'menu.avCenter', breadcrumbKey: 'menu.avCenter', permissions: ['av:view'], workspaceTypes: ['maison'] },
  { path: '/sc/services', titleKey: 'menu.serviceRegistry', breadcrumbKey: 'menu.serviceRegistry', permissions: ['sc:config:view'], workspaceTypes: ['group'] },
  { path: '/sc/configmgmt', titleKey: 'menu.configMgmt', breadcrumbKey: 'menu.configMgmt', permissions: ['sc:config:view'], workspaceTypes: ['group', 'maison'] },
  { path: '/sc/compliance', titleKey: 'menu.complianceRules', breadcrumbKey: 'menu.complianceRules', permissions: ['sc:config:view'], workspaceTypes: ['group'] },
  { path: '/sc/referentials', titleKey: 'menu.referentialMgmt', breadcrumbKey: 'menu.referentialMgmt', permissions: ['sc:config:view'], workspaceTypes: ['group', 'maison'] },
  { path: '/sc/audit', titleKey: 'menu.auditLogs', breadcrumbKey: 'menu.auditLogs', permissions: ['sc:audit:view'], workspaceTypes: ['group', 'maison'] },
  { path: '/sc/approvals', titleKey: 'menu.approvalMgmt', breadcrumbKey: 'menu.approvalMgmt', permissions: ['sc:approval:view'], workspaceTypes: ['group', 'maison'] },
  { path: '/sc/permissions', titleKey: 'menu.permissionMgmt', breadcrumbKey: 'menu.permissionMgmt', permissions: ['sc:role:view'], workspaceTypes: ['group'] },
  { path: '/sc/exceptions', titleKey: 'menu.exceptionCenter', breadcrumbKey: 'menu.administration', permissions: ['ic:dlq:view', 'ic:rec:view', 'ic:adapter:view', 'dc:dashboard:view'], workspaceTypes: ['group', 'maison'] },
  { path: '/sc/access', titleKey: 'menu.accessGovernance', breadcrumbKey: 'menu.administration', permissions: ['sc:role:view', 'sc:role:edit'], workspaceTypes: ['group', 'maison'] },
  { path: '/sc/privacy', titleKey: 'menu.privacyConsent', breadcrumbKey: 'menu.administration', permissions: ['sc:config:view', 'sc:audit:view', 'oc:customer:view'], workspaceTypes: ['group', 'maison'] },
  { path: '/sc/channel-identity', titleKey: 'menu.channelIdentity', breadcrumbKey: 'menu.administration', permissions: ['sc:config:view', 'sc:config:edit'], workspaceTypes: ['group', 'maison'] },
  { path: '/sc/high-risk-approvals', titleKey: 'menu.highRiskApprovals', breadcrumbKey: 'menu.administration', permissions: ['sc:approval:view', 'sc:approval:handle'], workspaceTypes: ['group', 'maison'] },
  { path: '/sc/saga-management', titleKey: 'menu.sagaManagement', breadcrumbKey: 'menu.sagaManagement', permissions: ['sc:saga:view'], workspaceTypes: ['group'] },
  { path: '/sc/saga-designer', titleKey: 'menu.sagaManagement', breadcrumbKey: 'menu.sagaManagement', permissions: ['sc:saga:edit'], workspaceTypes: ['group'] },
  { path: '/dc/infra', titleKey: 'menu.infrastructure', breadcrumbKey: 'menu.infrastructure', permissions: ['dc:infra:view'], workspaceTypes: ['group'] },
  { path: '/dc/services', titleKey: 'menu.businessServices', breadcrumbKey: 'menu.businessServices', permissions: ['dc:infra:view'], workspaceTypes: ['group'] },
  { path: '/dc/readiness', titleKey: 'menu.platformReadiness', breadcrumbKey: 'menu.platformOperations', permissions: ['dc:infra:view', 'ic:adapter:view', 'sc:config:view'], workspaceTypes: ['group', 'maison'] },
  { path: '/dc/overview', titleKey: 'menu.overview', breadcrumbKey: 'menu.platformOperations', permissions: ['dc:dashboard:view'], workspaceTypes: ['group'] },
  { path: '/dc/realtime', titleKey: 'menu.realtime', breadcrumbKey: 'menu.platformOperations', permissions: ['dc:report:view'], workspaceTypes: ['group'] },
  { path: '/devportal/apis', titleKey: 'devportal.title', breadcrumbKey: 'menu.apiCatalog', permissions: ['dp:api:view'], workspaceTypes: ['group', 'maison'] },
  { path: '/devportal/playground', titleKey: 'devportal.playgroundTitle', breadcrumbKey: 'menu.playground', permissions: ['dp:api:playground'], workspaceTypes: ['group', 'maison'] },
  { path: '/devportal/events', titleKey: 'devportal.eventsTitle', breadcrumbKey: 'menu.events', permissions: ['dp:api:view'], workspaceTypes: ['group', 'maison'] },
  { path: '/devportal/grpc', titleKey: 'devportal.grpcTitle', breadcrumbKey: 'menu.grpc', permissions: ['dp:api:view'], workspaceTypes: ['group', 'maison'] },
  { path: '/', titleKey: 'menu.dashboard', workspaceTypes: ['group', 'maison'] },
]

export function matchRouteMeta(pathname: string): RouteMeta | undefined {
  if (pathname === '/' || pathname === '/dashboard') return ROUTE_META[0]
  let best: RouteMeta | undefined
  for (const meta of ROUTE_META) {
    if (meta.path.includes('*')) continue
    if (pathname === meta.path || pathname.startsWith(meta.path + '/')) {
      if (!best || meta.path.length > best.path.length) best = meta
    }
  }
  if (best) return best
  if (pathname.startsWith('/av/')) return ROUTE_META.find((r) => r.path === '/av/*')
  if (pathname.startsWith('/oc/')) return ROUTE_META.find((r) => r.path === '/oc/orders')
  if (pathname.startsWith('/ic/')) return ROUTE_META.find((r) => r.path === '/ic/landscape')
  if (pathname.startsWith('/sc/')) return ROUTE_META.find((r) => r.path === '/sc/services')
  if (pathname.startsWith('/dc/')) return ROUTE_META.find((r) => r.path === '/dc/infra')
  if (pathname.startsWith('/devportal/')) return ROUTE_META.find((r) => r.path === '/devportal/apis')
  return undefined
}
