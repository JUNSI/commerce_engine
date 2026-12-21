import { Navigate, useNavigate, useSearchParams } from 'react-router-dom'
import { useTranslation } from 'react-i18next'
import { Plus } from 'lucide-react'
import PageHeader from '@/components/PageHeader'
import Button from '@/components/ui/Button'
import PermissionGuard from '@/components/PermissionGuard'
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
  const [searchParams] = useSearchParams()
  const subTab = searchParams.get('sub') === 'returns' ? 'returns' : 'tickets'
  return subTab === 'returns' ? <ReturnRefundTab /> : <AfterSalesTab />
}

export default function TradeManagementPage() {
  const { t } = useTranslation()
  const navigate = useNavigate()
  const [searchParams] = useSearchParams()
  const roles = useRoles()
  const isSa = roles.includes('sa')

  const rawTab = searchParams.get('tab')
  const activeTab: TradeTab = VALID_TABS.includes(rawTab as TradeTab) ? (rawTab as TradeTab) : 'sales'

  const tabMeta: Record<TradeTab, { title: string; permission: string }> = {
    sales: { title: t('menu.tradeSales'), permission: 'oc:order:view' },
    orders: { title: t('menu.tradeOrders'), permission: 'oc:order:view' },
    payments: { title: t('menu.paymentMgmt'), permission: 'oc:payment:view' },
    aftersales: { title: t('menu.afterSalesMgmt'), permission: 'oc:care:view' },
    'risk-review': { title: t('menu.riskReview'), permission: 'oc:order:view' },
  }
  const currentMeta = tabMeta[activeTab]
  if (isSa && activeTab !== 'sales' && activeTab !== 'orders') {
    return <Navigate to="/commerce?tab=sales" replace />
  }
  const pageTitle = activeTab === 'aftersales' && searchParams.get('sub') === 'returns'
    ? t('menu.returnRefund')
    : currentMeta.title

  return (
    <div className="space-y-4">
      <PageHeader
        eyebrow={t('menu.tradeManagement')}
        title={pageTitle}
        actions={activeTab !== 'sales' ? (
          <Button size="md" variant="primary" onClick={() => navigate('/commerce?tab=sales')}>
            <Plus className="h-4 w-4" aria-hidden="true" />
            {t('oc.goCreateOrder')}
          </Button>
        ) : undefined}
      />
      <div>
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
