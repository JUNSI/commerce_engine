import { useTranslation } from 'react-i18next'
import Drawer from '@/components/ui/Drawer'
import type { IntegrationCardProps } from './IntegrationCard'

interface IntegrationDetailDrawerProps {
  integration: IntegrationCardProps | null
  open: boolean
  onClose: () => void
}

export default function IntegrationDetailDrawer({
  integration,
  open,
  onClose,
}: IntegrationDetailDrawerProps) {
  const { t } = useTranslation()

  if (!integration) return null

  return (
    <Drawer open={open} onClose={onClose} title={integration.name}>
      <div className="space-y-6">
        {/* Basic Info */}
        <section>
          <h4 className="text-xs font-semibold text-slate-500 uppercase tracking-wider mb-3">
            {t('integration.detail')}
          </h4>
          <div className="space-y-2 text-sm">
            <div className="flex justify-between">
              <span className="text-slate-500">{t('integration.version')}</span>
              <span className="font-medium">{integration.version}</span>
            </div>
            <div className="flex justify-between">
              <span className="text-slate-500">{t('integration.healthStatus')}</span>
              <span className="font-medium capitalize">{t(`integration.${integration.status}`)}</span>
            </div>
          </div>
        </section>

        {/* Connection Config */}
        <section>
          <h4 className="text-xs font-semibold text-slate-500 uppercase tracking-wider mb-3">
            {t('integration.connection')}
          </h4>
          <div className="space-y-2 text-sm">
            <div className="flex justify-between">
              <span className="text-slate-500">Endpoint</span>
              <span className="font-mono text-xs">https://api.***.com/v1</span>
            </div>
            <div className="flex justify-between">
              <span className="text-slate-500">Timeout</span>
              <span className="font-medium">30s</span>
            </div>
            <div className="flex justify-between">
              <span className="text-slate-500">Retry</span>
              <span className="font-medium">3x exponential</span>
            </div>
          </div>
        </section>

        {/* Operation Logs */}
        {integration.lastOperation && (
          <section>
            <h4 className="text-xs font-semibold text-slate-500 uppercase tracking-wider mb-3">
              {t('integration.operationLogs')}
            </h4>
            <div className="space-y-2">
              <div className="flex items-center justify-between p-2 rounded-lg bg-slate-50 dark:bg-slate-800 text-sm">
                <span>{integration.lastOperation.action}</span>
                <span className="text-xs text-slate-400">{integration.lastOperation.timestamp}</span>
              </div>
            </div>
          </section>
        )}
      </div>
    </Drawer>
  )
}
