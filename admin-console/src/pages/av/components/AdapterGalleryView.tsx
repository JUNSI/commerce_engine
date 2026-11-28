import { useState } from 'react'
import { useTranslation } from 'react-i18next'
import { Activity, AlertTriangle, CheckCircle2, ArrowUpRight } from 'lucide-react'
import Card from '@/components/ui/Card'
import Badge from '@/components/ui/Badge'
import Input from '@/components/ui/Input'

const adapters = [
  { id: 'oms-baozun', name: 'OMS Baozun', version: 'v2.1.0', mapping: 'v1.3.2', health: true, successRate: 99.8, p99: 120, weight: 40, region: 'CN' },
  { id: 'oms-swse', name: 'OMS SWSE', version: 'v1.5.0', mapping: 'v1.2.0', health: true, successRate: 99.5, p99: 180, weight: 30, region: 'CN' },
  { id: 'oms-tmall', name: 'OMS Tmall', version: 'v3.0.0', mapping: 'v2.0.1', health: true, successRate: 99.9, p99: 90, weight: 20, region: 'CN' },
  { id: 'oms-sf', name: 'OMS SF Express', version: 'v1.0.0', mapping: 'v1.0.0', health: false, successRate: 87.2, p99: 3200, weight: 10, region: 'CN' },
  { id: 'pay-alipay', name: 'Payment Alipay', version: 'v2.0.0', mapping: 'v1.5.0', health: true, successRate: 99.99, p99: 45, weight: 60, region: 'CN' },
  { id: 'pay-wechat', name: 'Payment WeChat', version: 'v2.1.0', mapping: 'v1.6.0', health: true, successRate: 99.95, p99: 55, weight: 30, region: 'CN' },
  { id: 'pay-union', name: 'Payment UnionPay', version: 'v1.8.0', mapping: 'v1.4.0', health: true, successRate: 99.7, p99: 150, weight: 10, region: 'CN' },
  { id: 'yext-store', name: 'YEXT Store', version: 'v1.2.0', mapping: 'v1.1.0', health: true, successRate: 99.6, p99: 200, weight: 100, region: 'Global' },
  { id: 'ocp-catalog', name: 'OCP Catalog', version: 'v2.3.0', mapping: 'v2.0.0', health: true, successRate: 99.4, p99: 250, weight: 100, region: 'Global' },
  { id: 'dms-catalog', name: 'DMS Catalog', version: 'v1.1.0', mapping: 'v1.0.0', health: false, successRate: 94.5, p99: 800, weight: 0, region: 'Global' },
  { id: 'cdc-mysql', name: 'CDC MySQL', version: 'v1.0.0', mapping: 'n/a', health: true, successRate: 99.9, p99: 50, weight: 100, region: 'CN' },
  { id: 'cdc-mongo', name: 'CDC MongoDB', version: 'v1.0.0', mapping: 'n/a', health: true, successRate: 99.8, p99: 80, weight: 100, region: 'CN' },
]

export default function AdapterGalleryView() {
  const { t } = useTranslation()
  const [filter, setFilter] = useState('')
  const filtered = adapters.filter(a =>
    a.name.toLowerCase().includes(filter.toLowerCase()) ||
    a.id.toLowerCase().includes(filter.toLowerCase())
  )
  const healthy = filtered.filter(a => a.health).length
  const unhealthy = filtered.filter(a => !a.health).length

  return (
    <div className="space-y-6">
      <div className="flex items-center gap-3">
        <Input
          placeholder={t('common.searchAdapter')}
          value={filter}
          onChange={e => setFilter(e.target.value)}
          className="w-72"
        />
        <div className="flex gap-2 text-xs">
          <Badge tone="success">{healthy} healthy</Badge>
          <Badge tone={unhealthy > 0 ? 'danger' : 'default'}>{unhealthy} alerting</Badge>
        </div>
      </div>

      <div className="grid grid-cols-1 md:grid-cols-2 lg:grid-cols-3 gap-4">
        {filtered.map(a => (
          <Card key={a.id} className={`relative overflow-hidden ${!a.health ? 'border-red-200' : ''}`}>
            {!a.health && <div className="absolute top-0 right-0 w-16 h-16 bg-red-50 -mr-8 -mt-8 rotate-45" />}
            <div className="flex items-start justify-between mb-3">
              <div>
                <div className="flex items-center gap-2">
                  <h3 className="text-sm font-semibold text-slate-800">{a.name}</h3>
                  {a.health ? <CheckCircle2 className="w-4 h-4 text-emerald-500" /> : <AlertTriangle className="w-4 h-4 text-red-500" />}
                </div>
                <p className="text-xs text-slate-400">{a.id} · {a.region}</p>
              </div>
              <Badge tone={a.health ? 'success' : 'danger'}>{a.successRate}%</Badge>
            </div>

            <div className="grid grid-cols-3 gap-2 mb-3">
              <div className="bg-slate-50 rounded p-2 text-center">
                <div className="text-xs font-semibold text-slate-700">{a.version}</div>
                <div className="text-[10px] text-slate-400">Contract</div>
              </div>
              <div className="bg-slate-50 rounded p-2 text-center">
                <div className="text-xs font-semibold text-slate-700">{a.mapping}</div>
                <div className="text-[10px] text-slate-400">Mapping</div>
              </div>
              <div className="bg-slate-50 rounded p-2 text-center">
                <div className="text-xs font-semibold text-slate-700">{a.weight}%</div>
                <div className="text-[10px] text-slate-400">Weight</div>
              </div>
            </div>

            <div className="flex items-center justify-between text-xs">
              <span className="flex items-center gap-1 text-slate-500">
                <Activity className="w-3 h-3" />
                P99 {a.p99}ms
              </span>
              <a href={`/ic/adapters/${a.id}`} className="text-primary-600 hover:text-primary-700 font-medium flex items-center gap-0.5">
                Runbook <ArrowUpRight className="w-3 h-3" />
              </a>
            </div>
          </Card>
        ))}
      </div>
    </div>
  )
}
