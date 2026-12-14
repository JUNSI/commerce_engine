import { useState } from 'react'
import { useTranslation } from 'react-i18next'
import IntegrationLandscape from '@/components/business/integration/IntegrationLandscape'
import type { IntegrationCardProps } from '@/components/business/integration/IntegrationCard'

const demoIntegrations: IntegrationCardProps[] = [
  { id: 'oms-1', name: 'OMS-Baison', type: 'oms', status: 'healthy', version: '2.1.0', lastOperation: { action: 'sync', timestamp: '2026-12-14 10:23', success: true } },
  { id: 'oms-2', name: 'OMS-WDT', type: 'oms', status: 'degraded', version: '1.8.3', lastOperation: { action: 'handoff', timestamp: '2026-12-14 09:45', success: false } },
  { id: 'pay-1', name: 'Alipay', type: 'payment', status: 'healthy', version: '3.0.1' },
  { id: 'pay-2', name: 'WeChat Pay', type: 'payment', status: 'healthy', version: '2.5.0' },
  { id: 'logi-1', name: 'SF Express', type: 'logistics', status: 'healthy', version: '1.2.0' },
  { id: 'logi-2', name: 'XForce', type: 'logistics', status: 'unhealthy', version: '0.9.5', lastOperation: { action: 'tracking', timestamp: '2026-12-14 08:12', success: false } },
  { id: 'sap-1', name: 'SAP-PO', type: 'sap', status: 'healthy', version: '4.0.0' },
  { id: 'crm-1', name: 'Webpower', type: 'crm', status: 'disabled', version: '1.0.0' },
  { id: 'ch-1', name: 'Tmall', type: 'channel', status: 'healthy', version: '2.0.0' },
]

export default function IntegrationLandscapePage() {
  const { t } = useTranslation()
  const [integrations] = useState<IntegrationCardProps[]>(demoIntegrations)

  return (
    <div className="space-y-6">
      <div>
        <h1 className="text-xl font-bold text-slate-800 dark:text-slate-100">
          {t('integration.title')}
        </h1>
        <p className="text-sm text-slate-500 mt-1">
          {t('menu.integrationCenter')}
        </p>
      </div>

      <IntegrationLandscape
        integrations={integrations}
        onSwitchOver={(fromId, toId) => {
          console.log('Switch over:', fromId, '->', toId)
        }}
      />
    </div>
  )
}
