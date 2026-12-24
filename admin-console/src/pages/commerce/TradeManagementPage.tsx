import { Navigate, useSearchParams } from 'react-router-dom'
import { useTranslation } from 'react-i18next'
import PageHeader from '@/components/PageHeader'
import PermissionGuard from '@/components/PermissionGuard'
import { useRoles } from '@/hooks/useRoles'
import SalesWorkspacePage from './SalesWorkspacePage'
import OrderTab from '@/pages/oc/OrderTab'
import PaymentTab from '@/pages/oc/PaymentTab'
import RiskReviewTab from '@/pages/oc/RiskReviewTab'
import AfterSalesTab from '@/pages/oc/AfterSalesTab'
import ReturnRefundTab from '@/pages/oc/ReturnRefundTab'
import PendingRequestsTab from '@/pages/oc/PendingRequestsTab'
import FapiaoTab from '@/pages/oc/FapiaoTab'

type TradeTab = 'sales' | 'orders' | 'payments' | 'fapiao' | 'aftersales' | 'risk-review' | 'continuity'

const VALID_TABS: TradeTab[] = ['sales', 'orders', 'payments', 'fapiao', 'aftersales', 'risk-review', 'continuity']

function AfterSalesPanel() {
  const [searchParams] = useSearchParams()
  const subTab = searchParams.get('sub') === 'returns' ? 'returns' : 'tickets'
  return subTab === 'returns' ? <ReturnRefundTab /> : <AfterSalesTab />
}

export default function TradeManagementPage() {
  const { t } = useTranslation()
  const [searchParams] = useSearchParams()
  const roles = useRoles()
  const isSa = roles.includes('sa')

  const rawTab = searchParams.get('tab')
  const activeTab: TradeTab = VALID_TABS.includes(rawTab as TradeTab) ? (rawTab as TradeTab) : 'sales'

  const tabMeta: Record<TradeTab, { title: string; permission: string }> = {
    sales: { title: t('menu.tradeSales'), permission: 'oc:order:view' },
    orders: { title: t('menu.tradeOrders'), permission: 'oc:order:view' },
    payments: { title: t('menu.paymentMgmt'), permission: 'oc:payment:view' },
    fapiao: { title: t('menu.fapiaoQuery'), permission: 'oc:order:view' },
    aftersales: { title: t('menu.afterSalesMgmt'), permission: 'oc:care:view' },
    'risk-review': { title: t('menu.riskReview'), permission: 'oc:order:view' },
    continuity: { title: t('menu.pendingRequests'), permission: 'oc:order:view' },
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
      />
      <div>
        <PermissionGuard permission={currentMeta.permission}>
          {activeTab === 'sales' && <SalesWorkspacePage embedded />}
          {activeTab === 'orders' && <OrderTab />}
          {activeTab === 'payments' && <PaymentTab />}
          {activeTab === 'fapiao' && <FapiaoTab />}
          {activeTab === 'aftersales' && <AfterSalesPanel />}
          {activeTab === 'risk-review' && <RiskReviewTab />}
          {activeTab === 'continuity' && <PendingRequestsTab />}
        </PermissionGuard>
      </div>
    </div>
  )
}
