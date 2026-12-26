import type { ReactNode } from 'react'
import { useTranslation } from 'react-i18next'
import { Info, Lock, ShieldCheck } from 'lucide-react'
import PageHeader from '@/components/PageHeader'
import PageState from '@/components/PageState'
import { useModuleAvailability, type ModuleKey } from '@/hooks/useModuleAvailability'

const FLAG_BY_MODULE: Record<ModuleKey, string> = {
  approvals: 'CE_ADMIN_MODULES_APPROVALS_ENABLED',
  compliance: 'CE_ADMIN_MODULES_COMPLIANCE_ENABLED',
  referentials: 'CE_ADMIN_MODULES_REFERENTIALS_ENABLED',
  saga: 'CE_ADMIN_MODULES_SAGA_ENABLED',
}

interface ModuleGateProps {
  module: ModuleKey
  titleKey: string
  breadcrumbKey?: string
  children: ReactNode
}

export default function ModuleGate({ module, titleKey, breadcrumbKey, children }: ModuleGateProps) {
  const { t } = useTranslation()
  const { isModuleEnabled, loading } = useModuleAvailability()

  if (loading) {
    return (
      <div className="space-y-4">
        <PageHeader title={t(titleKey, { defaultValue: module })} breadcrumb={breadcrumbKey ? t(breadcrumbKey) : undefined} />
        <div className="rounded-md border border-surface-border bg-surface-card p-6">
          <PageState state="loading" compact />
        </div>
      </div>
    )
  }
  if (isModuleEnabled(module)) return <>{children}</>
  const title = t(titleKey, { defaultValue: module })
  return (
    <div className="space-y-4">
      <PageHeader title={title} breadcrumb={breadcrumbKey ? t(breadcrumbKey) : undefined} />
      <section className="overflow-hidden rounded-md border border-surface-border bg-surface-card text-surface-ink">
        <div className="flex flex-col gap-4 p-5 sm:flex-row sm:items-start sm:justify-between sm:p-6">
          <div className="flex min-w-0 items-start gap-3">
            <div className="flex h-10 w-10 shrink-0 items-center justify-center rounded-md border border-surface-border bg-surface-subtle text-gold-700">
              <Lock className="h-5 w-5" aria-hidden="true" />
            </div>
            <div className="min-w-0">
              <p className="text-xs font-semibold uppercase tracking-wide text-surface-muted">
                {t('sc.moduleDisabled.eyebrow', { defaultValue: 'Optional governance module' })}
              </p>
              <h2 className="mt-1 text-base font-semibold text-surface-ink">
                {t('sc.moduleDisabled.title', { defaultValue: 'This governance module is not enabled in this deployment' })}
              </h2>
              <p className="mt-2 max-w-2xl text-sm leading-relaxed text-surface-secondary">
                {t('sc.moduleDisabled.description', {
                  defaultValue:
                    'The default Runtime architecture does not deploy the legacy service that backs this page. The entry is hidden from navigation instead of exposing a failing 503 page. Enable the module explicitly only when its service is deployed and operated.',
                })}
              </p>
            </div>
          </div>
          <div className="flex shrink-0 items-center gap-2 self-start rounded-md border border-surface-border bg-surface-page px-3 py-2 text-xs text-surface-secondary">
            <ShieldCheck className="h-4 w-4 text-status-info" aria-hidden="true" />
            <span>{t('sc.moduleDisabled.readOnlySafe', { defaultValue: 'Fail-closed · no synthetic data' })}</span>
          </div>
        </div>
        <div className="flex flex-col gap-2 border-t border-surface-border bg-surface-page px-5 py-4 text-xs text-surface-secondary sm:flex-row sm:items-center sm:justify-between sm:px-6">
          <span className="flex min-w-0 items-start gap-2">
            <Info className="mt-0.5 h-3.5 w-3.5 shrink-0 text-status-info" aria-hidden="true" />
            <span className="min-w-0 break-words">
              {t('sc.moduleDisabled.flagHint', {
                defaultValue: 'Deployment flag: {{flag}} (default false). See Runtime architecture remediation checklist P1-3.',
                flag: FLAG_BY_MODULE[module],
              })}
            </span>
          </span>
          <span className="shrink-0 font-mono text-surface-muted">/ic /sc /runtime</span>
        </div>
      </section>
    </div>
  )
}
