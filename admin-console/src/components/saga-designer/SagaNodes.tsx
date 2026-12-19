import { memo } from 'react'
import { useTranslation } from 'react-i18next'
import { Handle, Position, type Node, type NodeProps, type NodeTypes } from '@xyflow/react'
import { Play, CheckCircle, Zap, Clock, GitBranch, AlertCircle } from 'lucide-react'
import type { SagaFlowNodeData, SagaStep } from '@/types/saga'

export type SagaRfNode = Node<SagaFlowNodeData, 'sagaStart' | 'sagaEnd' | 'sagaSync' | 'sagaAsync' | 'sagaBranch'>

const baseNodeClass =
  'relative rounded-xl border-2 shadow-sm px-4 py-3 w-[220px] transition-all cursor-pointer select-none text-left'

const serviceStripeColors: Record<string, string> = {
  'order-service': 'bg-status-success',
  'payment-service': 'bg-status-info',
  'inventory-service': 'bg-primary-500',
  'logistics-service': 'bg-status-warning',
  'compliance-service': 'bg-status-error',
  'detection-service': 'bg-status-warning',
  'oms-service': 'bg-status-info',
  'care-service': 'bg-status-info',
  'subscription-service': 'bg-primary-600',
  'adapter-service': 'bg-primary-400',
  'notification-service': 'bg-primary-400',
  'catalog-service': 'bg-primary-500',
  'campaign-service': 'bg-primary-500',
  'fapiao-service': 'bg-status-warning',
}

interface NodeContentProps {
  step: SagaStep
  pseudo?: 'start' | 'end'
  issueCount?: number
  icon: typeof Play
  iconColor: string
  borderColor: string
  bgColor: string
  selected?: boolean
  showTargetHandle?: boolean
  showSourceHandle?: boolean
}

function NodeContent({
  step,
  pseudo,
  issueCount = 0,
  icon: Icon,
  iconColor,
  borderColor,
  bgColor,
  selected,
  showTargetHandle = true,
  showSourceHandle = true,
}: NodeContentProps) {
  const { t } = useTranslation()
  const displayName =
    pseudo === 'start'
      ? t('sd.startNode', { defaultValue: 'Start' })
      : pseudo === 'end'
        ? t('sd.endNode', { defaultValue: 'End' })
        : step.name || t('sd.unnamedStep', { defaultValue: 'Unnamed step' })
  const description =
    pseudo === 'start'
      ? t('sd.startNodeDesc', { defaultValue: 'Saga entry point' })
      : pseudo === 'end'
        ? t('sd.endNodeDesc', { defaultValue: 'Saga completion' })
        : step.description
  const routingEntries = !pseudo && step.onResult ? Object.entries(step.onResult) : []

  return (
    <div
      title={description || displayName}
      className={`${baseNodeClass} ${borderColor} ${bgColor} ${
        selected ? 'ring-2 ring-offset-1 ring-primary-400 shadow-md ring-offset-surface-card' : 'hover:shadow-md'
      }`}
    >
      {step.service && (
        <div
          className={`absolute left-0 top-2.5 bottom-2.5 w-1 rounded-r ${
            serviceStripeColors[step.service] || 'bg-surface-border-strong'
          }`}
        />
      )}
      {showTargetHandle && <Handle type="target" position={Position.Top} className="!w-2.5 !h-2.5 !bg-surface-muted" />}
      <div className="flex items-center gap-2.5">
        <div className={`w-8 h-8 rounded-lg flex items-center justify-center shrink-0 ${iconColor}`}>
          <Icon className="w-4 h-4 text-white" aria-hidden="true" />
        </div>
        <div className="flex-1 min-w-0">
          <div className="flex items-center gap-1.5">
            <div className="text-sm font-semibold text-surface-ink truncate flex-1">{displayName}</div>
            {issueCount > 0 && (
              <span
                className="inline-flex items-center gap-0.5 text-status-error shrink-0"
                title={t('sd.issueCount', { count: issueCount, defaultValue: '{{count}} issue(s)' })}
              >
                <AlertCircle className="w-3.5 h-3.5" aria-hidden="true" />
                <span className="text-[10px] font-medium">{issueCount}</span>
              </span>
            )}
          </div>
          {step.service && <div className="text-[10px] text-surface-muted truncate">{step.service}</div>}
        </div>
      </div>
      {description && (
        <div className="mt-1.5 text-[10px] text-surface-muted line-clamp-2">{description}</div>
      )}
      {step.action && (
        <div className="mt-1.5 text-[10px] text-surface-secondary truncate">
          <span className="font-mono bg-surface-subtle px-1 rounded">{step.action}</span>
        </div>
      )}
      {routingEntries.length > 0 && (
        <div className="mt-1.5 flex flex-wrap gap-1">
          {routingEntries.slice(0, 3).map(([key, value]) => (
            <span
              key={key}
              className="inline-flex max-w-full items-center gap-1 rounded bg-status-info-bg px-1.5 py-0.5 text-[10px] text-status-info"
            >
              <span className="font-medium">{key}</span>
              <span aria-hidden="true">→</span>
              <span className="truncate">{value}</span>
            </span>
          ))}
          {routingEntries.length > 3 && (
            <span className="text-[10px] text-surface-muted">+{routingEntries.length - 3}</span>
          )}
        </div>
      )}
      {step.compensation && (
        <div className="mt-1.5 text-[10px] text-status-error truncate">
          ↶ {step.compensation}
        </div>
      )}
      {(step.timeout || step.retry !== undefined) && (
        <div className="mt-1 flex items-center gap-2 text-[10px] text-surface-muted">
          {step.timeout && <span>⏱ {step.timeout}</span>}
          {step.retry !== undefined && (
            <span>{t('sd.retryCount', { count: step.retry, defaultValue: 'retry {{count}}' })}</span>
          )}
        </div>
      )}
      {showSourceHandle && <Handle type="source" position={Position.Bottom} className="!w-2.5 !h-2.5 !bg-surface-muted" />}
    </div>
  )
}

export const SagaStartNode = memo(function SagaStartNode(props: NodeProps<SagaRfNode>) {
  const data = props.data
  return (
    <NodeContent
      step={data.step}
      pseudo="start"
      issueCount={data.issueCount}
      icon={Play}
      iconColor="bg-status-success"
      borderColor="border-status-success-border"
      bgColor="bg-status-success-bg"
      selected={props.selected}
      showTargetHandle={false}
    />
  )
})

export const SagaEndNode = memo(function SagaEndNode(props: NodeProps<SagaRfNode>) {
  const data = props.data
  return (
    <NodeContent
      step={data.step}
      pseudo="end"
      issueCount={data.issueCount}
      icon={CheckCircle}
      iconColor="bg-surface-muted"
      borderColor="border-surface-border-strong"
      bgColor="bg-surface-subtle"
      selected={props.selected}
      showSourceHandle={false}
    />
  )
})

export const SagaSyncNode = memo(function SagaSyncNode(props: NodeProps<SagaRfNode>) {
  const data = props.data
  return (
    <NodeContent
      step={data.step}
      issueCount={data.issueCount}
      icon={Zap}
      iconColor="bg-status-info"
      borderColor="border-status-info-border"
      bgColor="bg-status-info-bg"
      selected={props.selected}
    />
  )
})

export const SagaAsyncNode = memo(function SagaAsyncNode(props: NodeProps<SagaRfNode>) {
  const data = props.data
  return (
    <NodeContent
      step={data.step}
      issueCount={data.issueCount}
      icon={Clock}
      iconColor="bg-primary-500"
      borderColor="border-primary-300"
      bgColor="bg-primary-50"
      selected={props.selected}
    />
  )
})

export const SagaBranchNode = memo(function SagaBranchNode(props: NodeProps<SagaRfNode>) {
  const data = props.data
  return (
    <NodeContent
      step={data.step}
      issueCount={data.issueCount}
      icon={GitBranch}
      iconColor="bg-status-warning"
      borderColor="border-status-warning-border"
      bgColor="bg-status-warning-bg"
      selected={props.selected}
    />
  )
})

export const nodeTypes: NodeTypes = {
  sagaStart: SagaStartNode,
  sagaEnd: SagaEndNode,
  sagaSync: SagaSyncNode,
  sagaAsync: SagaAsyncNode,
  sagaBranch: SagaBranchNode,
}
