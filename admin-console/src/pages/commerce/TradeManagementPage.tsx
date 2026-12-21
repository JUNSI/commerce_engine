import { useMemo } from 'react'
import { useTranslation } from 'react-i18next'
import { useSearchParams } from 'react-router-dom'
import { Plus } from 'lucide-react'
import PageHeader from '@/components/PageHeader'
import Tabs from '@/components/ui/Tabs'
import Button from '@/components/ui/Button'
import PermissionGuard from '@/components/PermissionGuard'
import { usePermission } from '@/hooks/usePermission'
import { useRoles } from '@/hooks/useRoles'
import SalesWorkspacePage from './SalesWorkspacePage'
import OrderTab from '@/pages/oc/OrderTab'
import PaymentTab from '@/pages/oc/PaymentTab'
import RiskReviewTab from '@/pages/oc/RiskReviewTab'
import AfterSalesTab from '@/pages/oc/AfterSalesTab'
import ReturnRefundTab from '@/pages/oc/ReturnRefundTab'

type TradeTab = 'sales' | 'orders' | 'payments' | 'aftersales' | 'risk-review'

const VALID_TABS: TradeTab[] = ['sales', 'orders', 'payments', 'aftersales', 'risk-review']

function AfterSalesPanel() {
  const { t } = useTranslation()
  const [searchParams, setSearchParams] = useSearchParams()
  const subTab = searchParams.get('sub') === 'returns' ? 'returns' : 'tickets'
  const setSubTab = (key: 'tickets' | 'returns') => {
    const next = new URLSearchParams(searchParams)
    if (key === 'tickets') next.delete('sub')
    else next.set('sub', key)
    setSearchParams(next, { replace: true })
  }
  const tabs = [
    { key: 'tickets' as const, label: t('oc.tabAfterSalesTickets') },
    { key: 'returns' as const, label: t('oc.tabReturnRefund') },
  ]
  return (
    <div className="space-y-4">
      <Tabs items={tabs} value={subTab} onChange={setSubTab} ariaLabel={t('oc.title')} idPrefix="trade-aftersales" controlsPrefix="trade-aftersales-panel" />
      <div role="tabpanel" id={`trade-aftersales-panel-${subTab}`} aria-labelledby={`trade-aftersales-${subTab}`}>
        {subTab === 'tickets' && <AfterSalesTab />}
        {subTab === 'returns' && <ReturnRefundTab />}
      </div>
    </div>
  )
}

export default function TradeManagementPage() {
  const { t } = useTranslation()
  const [searchParams, setSearchParams] = useSearchParams()
  const roles = useRoles()
  const isSa = roles.includes('sa')
  const canOrderView = usePermission('oc:order:view')
  const canPaymentView = usePermission('oc:payment:view')
  const canCareView = usePermission('oc:care:view')

  const rawTab = searchParams.get('tab')
  const activeTab: TradeTab = VALID_TABS.includes(rawTab as TradeTab) ? (rawTab as TradeTab) : 'sales'

  const tabs = useMemo(() => {
    const items: Array<{ key: TradeTab; label: string; permission: string }> = [
      { key: 'sales', label: t('menu.tradeSales'), permission: 'oc:order:view' },
      { key: 'orders', label: t('menu.tradeOrders'), permission: 'oc:order:view' },
    ]
    if (!isSa) {
      if (canPaymentView) items.push({ key: 'payments', label: t('menu.paymentMgmt'), permission: 'oc:payment:view' })
      if (canCareView) items.push({ key: 'aftersales', label: t('menu.afterSalesMgmt'), permission: 'oc:care:view' })
      if (canOrderView) items.push({ key: 'risk-review', label: t('menu.riskReview'), permission: 'oc:order:view' })
    }
    return items
  }, [canCareView, canOrderView, canPaymentView, isSa, t])

  const changeTab = (key: TradeTab) => {
    const next = new URLSearchParams()
    next.set('tab', key)
    setSearchParams(next, { replace: true })
  }

  const tabMeta: Record<TradeTab, { title: string; permission: string }> = {
    sales: { title: t('menu.tradeSales'), permission: 'oc:order:view' },
    orders: { title: t('menu.tradeOrders'), permission: 'oc:order:view' },
    payments: { title: t('menu.paymentMgmt'), permission: 'oc:payment:view' },
    aftersales: { title: t('menu.afterSalesMgmt'), permission: 'oc:care:view' },
    'risk-review': { title: t('menu.riskReview'), permission: 'oc:order:view' },
  }
  const currentMeta = tabMeta[activeTab]

  return (
    <div className="space-y-4">
      <PageHeader
        eyebrow={t('menu.tradeManagement')}
        title={currentMeta.title}
        actions={activeTab !== 'sales' ? (
          <Button size="md" variant="primary" onClick={() => changeTab('sales')}>
            <Plus className="h-4 w-4" aria-hidden="true" />
            {t('oc.goCreateOrder')}
          </Button>
        ) : undefined}
      />
      <Tabs
        items={tabs.map((item) => ({ key: item.key, label: item.label }))}
        value={activeTab}
        onChange={changeTab}
        ariaLabel={t('menu.tradeManagement')}
        idPrefix="trade-tab"
        controlsPrefix="trade-panel"
      />
      <div
        role="tabpanel"
        id={`trade-panel-${activeTab}`}
        aria-labelledby={`trade-tab-${activeTab}`}
      >
        <PermissionGuard permission={currentMeta.permission}>
          {activeTab === 'sales' && <SalesWorkspacePage embedded />}
          {activeTab === 'orders' && <OrderTab />}
          {activeTab === 'payments' && <PaymentTab />}
          {activeTab === 'aftersales' && <AfterSalesPanel />}
          {activeTab === 'risk-review' && <RiskReviewTab />}
        </PermissionGuard>
      </div>
    </div>
  )
}
