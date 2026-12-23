import { useTranslation } from 'react-i18next'
import { ShieldAlert, ShieldCheck, ShieldOff } from 'lucide-react'
import Card from '@/components/ui/Card'
import Badge, { type BadgeTone } from '@/components/ui/Badge'
import { LabNotice, SampleDataBadge } from './SampleData'
import { serviceDomainLabel } from '@/utils/serviceLabel'

interface DegradationRule {
  id: string
  nameKey: string
  nameFallback: string
  scope: string
  trigger: string
  action: string
  enabled: boolean
  severity: 'critical' | 'warning' | 'info'
}

// Frontend-only illustrative templates; never connected to backend circuit breakers.
const MOCK_RULES: DegradationRule[] = [
  { id: 'DG-001', nameKey: 'av.labData.deg001', nameFallback: 'Disable non-essential queries', scope: 'catalog-service', trigger: 'p99 > 500ms', action: 'limit_complex_queries', enabled: true, severity: 'warning' },
  { id: 'DG-002', nameKey: 'av.labData.deg002', nameFallback: 'Circuit break OMS adapter', scope: 'oms-baison-adapter', trigger: 'error_rate > 10%', action: 'open_circuit', enabled: true, severity: 'critical' },
  { id: 'DG-003', nameKey: 'av.labData.deg003', nameFallback: 'Rate limit guest checkouts', scope: 'commerce-runtime', trigger: 'rps > 1000', action: 'throttle_guest', enabled: false, severity: 'info' },
  { id: 'DG-004', nameKey: 'av.labData.deg004', nameFallback: 'Fallback to local inventory', scope: 'inventory-service', trigger: 'sap_timeout > 3', action: 'use_local_cache', enabled: true, severity: 'critical' },
]

const severityConfig: Record<DegradationRule['severity'], { icon: typeof ShieldAlert; tone: BadgeTone; labelKey: string; fallback: string }> = {
  critical: { icon: ShieldAlert, tone: 'danger', labelKey: 'av.lab.severityCritical', fallback: 'Critical' },
  warning: { icon: ShieldOff, tone: 'warning', labelKey: 'av.lab.severityWarning', fallback: 'Warning' },
  info: { icon: ShieldCheck, tone: 'success', labelKey: 'av.lab.severityInfo', fallback: 'Info' },
}

export default function DegradationMatrixView() {
  const { t } = useTranslation()

  return (
    <div className="space-y-4 sm:space-y-6 min-w-0">
      <LabNotice
        description={t('av.lab.degradationNotice', {
          defaultValue: 'Degradation rules below are illustrative templates only. Toggles are disabled because nothing is saved or applied to Sentinel/Resilience4j; backend integration is planned.',
        })}
      />

      <Card
        title={t('av.degradationTitle', { defaultValue: 'Degradation Matrix' })}
        extra={<SampleDataBadge />}
      >
        <div className="overflow-x-auto max-w-full">
          <table className="w-full min-w-[760px] text-sm">
            <caption className="sr-only">
              {t('av.degradationTitle', { defaultValue: 'Degradation Matrix' })}
            </caption>
            <thead className="bg-surface-subtle text-surface-secondary">
              <tr>
                <th scope="col" className="px-3 py-2 text-left font-medium">{t('common.id', { defaultValue: 'ID' })}</th>
                <th scope="col" className="px-3 py-2 text-left font-medium">{t('av.lab.name', { defaultValue: 'Name' })}</th>
                <th scope="col" className="px-3 py-2 text-left font-medium">{t('av.lab.scope', { defaultValue: 'Scope' })}</th>
                <th scope="col" className="px-3 py-2 text-left font-medium">{t('av.lab.trigger', { defaultValue: 'Trigger' })}</th>
                <th scope="col" className="px-3 py-2 text-left font-medium">{t('av.lab.action', { defaultValue: 'Action' })}</th>
                <th scope="col" className="px-3 py-2 text-left font-medium">{t('av.lab.severity', { defaultValue: 'Severity' })}</th>
                <th scope="col" className="px-3 py-2 text-left font-medium">{t('av.lab.state', { defaultValue: 'State (sample)' })}</th>
              </tr>
            </thead>
            <tbody className="divide-y divide-surface-border">
              {MOCK_RULES.map((rule) => {
                const cfg = severityConfig[rule.severity]
                const Icon = cfg.icon
                return (
                  <tr key={rule.id} className="hover:bg-surface-subtle transition-colors">
                    <td className="px-3 py-3 font-mono text-xs text-surface-ink">{rule.id}</td>
                    <td className="px-3 py-3">
                      <div className="text-surface-ink break-words">
                        {t(rule.nameKey, { defaultValue: rule.nameFallback })}
                      </div>
                      <div className="mt-1">
                        <SampleDataBadge />
                      </div>
                    </td>
                    <td className="px-3 py-3 text-xs text-surface-secondary break-all" title={rule.scope}>{serviceDomainLabel(rule.scope, t)}</td>
                    <td className="px-3 py-3 text-surface-secondary break-all">{rule.trigger}</td>
                    <td className="px-3 py-3 font-mono text-xs text-surface-secondary break-all">{rule.action}</td>
                    <td className="px-3 py-3">
                      <Badge tone={cfg.tone}>
                        <Icon className="w-3.5 h-3.5" aria-hidden="true" />
                        {t(cfg.labelKey, { defaultValue: cfg.fallback })}
                      </Badge>
                    </td>
                    <td className="px-3 py-3">
                      <Badge tone={rule.enabled ? 'info' : 'default'}>
                        {rule.enabled
                          ? t('av.lab.sampleEnabled', { defaultValue: 'Sample: enabled' })
                          : t('av.lab.sampleDisabled', { defaultValue: 'Sample: disabled' })}
                      </Badge>
                    </td>
                  </tr>
                )
              })}
            </tbody>
          </table>
        </div>
      </Card>
    </div>
  )
}
