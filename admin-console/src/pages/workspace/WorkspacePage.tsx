import { useState } from 'react'
import { useTranslation } from 'react-i18next'
// Icons reserved for future brand detail views
import WorkspaceOverview from '@/components/business/workspace/WorkspaceOverview'
import BrandList from '@/components/business/workspace/BrandList'
import CapabilityMatrix from '@/components/business/capability/CapabilityMatrix'
import type { CapabilityRow } from '@/components/business/capability/CapabilityMatrix'
import type { Workspace } from '@/components/business/workspace/WorkspaceSelector'
import type { Brand } from '@/components/business/workspace/BrandList'
import { useConsole } from '@/contexts/ConsoleContext'

// Demo data
const demoWorkspaces: Workspace[] = [
  {
    id: 'group-1',
    name: 'Richemont Group',
    type: 'group',
    brands: [
      { id: 'cartier', name: 'Cartier' },
      { id: 'van-cleef', name: 'Van Cleef & Arpels' },
      { id: 'montblanc', name: 'Montblanc' },
    ],
  },
  {
    id: 'maison-1',
    name: 'Cartier Maison',
    type: 'maison',
    brands: [{ id: 'cartier', name: 'Cartier' }],
  },
  {
    id: 'maison-2',
    name: 'Van Cleef & Arpels',
    type: 'maison',
    brands: [{ id: 'van-cleef', name: 'Van Cleef & Arpels' }],
  },
]

const demoBrands: Record<string, Brand[]> = {
  'group-1': [
    {
      id: 'cartier',
      name: 'Cartier',
      channels: [
        { channel: 'web', status: 'active' },
        { channel: 'crc', status: 'active' },
        { channel: 'retail', status: 'restricted' },
      ],
      authorized: true,
    },
    {
      id: 'van-cleef',
      name: 'Van Cleef & Arpels',
      channels: [
        { channel: 'web', status: 'active' },
        { channel: 'crc', status: 'inactive' },
        { channel: 'retail', status: 'active' },
      ],
      authorized: true,
    },
    {
      id: 'montblanc',
      name: 'Montblanc',
      channels: [
        { channel: 'web', status: 'active' },
        { channel: 'crc', status: 'active' },
        { channel: 'retail', status: 'active' },
      ],
      authorized: false,
    },
  ],
  'maison-1': [
    {
      id: 'cartier',
      name: 'Cartier',
      channels: [
        { channel: 'web', status: 'active' },
        { channel: 'crc', status: 'active' },
        { channel: 'retail', status: 'restricted' },
      ],
      authorized: true,
    },
  ],
  'maison-2': [
    {
      id: 'van-cleef',
      name: 'Van Cleef & Arpels',
      channels: [
        { channel: 'web', status: 'active' },
        { channel: 'crc', status: 'inactive' },
        { channel: 'retail', status: 'active' },
      ],
      authorized: true,
    },
  ],
}

const demoCapabilities: CapabilityRow[] = [
  {
    feature: 'Order Creation',
    featureKey: 'order-create',
    channels: { web: 'enabled', crc: 'enabled', retail: 'restricted' },
  },
  {
    feature: 'Payment Processing',
    featureKey: 'payment',
    channels: { web: 'enabled', crc: 'enabled', retail: 'disabled' },
  },
  {
    feature: 'Inventory Query',
    featureKey: 'inventory',
    channels: { web: 'enabled', crc: 'inherited', retail: 'enabled' },
  },
  {
    feature: 'Return & Refund',
    featureKey: 'return',
    channels: { web: 'enabled', crc: 'restricted', retail: 'unavailable' },
  },
  {
    feature: 'Customer Profile',
    featureKey: 'customer',
    channels: { web: 'enabled', crc: 'enabled', retail: 'inherited' },
  },
  {
    feature: 'Campaign Discount',
    featureKey: 'campaign',
    channels: { web: 'enabled', crc: 'disabled', retail: 'unavailable' },
  },
]

const channels = ['web', 'crc', 'retail']

export default function WorkspacePage() {
  const { t } = useTranslation()
  const { state, setWorkspace } = useConsole()
  const [selectedBrandId, setSelectedBrandId] = useState<string | null>(null)

  const currentWorkspace = demoWorkspaces.find((w) => w.id === state.workspaceId)
  const brands = state.workspaceId ? demoBrands[state.workspaceId] || [] : []

  const handleSelectWorkspace = (id: string) => {
    setWorkspace(id)
    setSelectedBrandId(null)
  }

  const handleSelectBrand = (id: string) => {
    setSelectedBrandId(id)
  }

  return (
    <div className="space-y-6">
      {/* Header */}
      <div>
        <h1 className="text-xl font-semibold text-slate-800 dark:text-slate-100">
          {t('workspace.title')}
        </h1>
        <p className="text-sm text-slate-500 mt-1">
          {currentWorkspace
            ? `${currentWorkspace.name} — ${currentWorkspace.brands?.length || 0} ${t('workspace.brand')}`
            : t('workspace.selectWorkspace')}
        </p>
      </div>

      {/* Workspace Overview */}
      <section>
        <h2 className="text-sm font-medium text-slate-600 dark:text-slate-300 mb-3">
          {t('workspace.group')} / {t('workspace.maison')}
        </h2>
        <WorkspaceOverview
          workspaces={demoWorkspaces}
          onSelectWorkspace={handleSelectWorkspace}
        />
      </section>

      {/* Brand List */}
      {state.workspaceId && brands.length > 0 && (
        <section>
          <h2 className="text-sm font-medium text-slate-600 dark:text-slate-300 mb-3">
            {t('workspace.brand')} ({brands.length})
          </h2>
          <BrandList brands={brands} onSelectBrand={handleSelectBrand} />
        </section>
      )}

      {/* Capability Matrix */}
      {state.workspaceId && (
        <section>
          <h2 className="text-sm font-medium text-slate-600 dark:text-slate-300 mb-3">
            {t('workspace.channel')} {t('common.view')}
          </h2>
          <CapabilityMatrix rows={demoCapabilities} channels={channels} />
        </section>
      )}

      {/* Brand Detail Placeholder */}
      {selectedBrandId && (
        <section className="bg-primary-50 dark:bg-primary-900/20 border border-primary-200 dark:border-primary-800 rounded-xl p-4">
          <p className="text-sm text-primary-700 dark:text-primary-300">
            Brand selected: {selectedBrandId} — detail view will be implemented in Phase 2.
          </p>
        </section>
      )}
    </div>
  )
}
