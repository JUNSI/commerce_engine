// @ts-nocheck
import { memo } from 'react'
import { Handle, Position, type NodeProps } from '@xyflow/react'
import { Play, CheckCircle, Zap, Clock, GitBranch } from 'lucide-react'
import type { SagaStep } from '@/types/saga'

const baseNodeClass =
  'relative rounded-xl border-2 shadow-sm px-4 py-3 w-[220px] transition-all cursor-pointer select-none'

const serviceStripeColors: Record<string, string> = {
  'order-service': 'bg-emerald-400',
  'payment-service': 'bg-blue-400',
  'inventory-service': 'bg-violet-400',
  'logistics-service': 'bg-amber-400',
  'compliance-service': 'bg-rose-400',
  'detection-service': 'bg-orange-400',
  'oms-service': 'bg-cyan-400',
  'care-service': 'bg-pink-400',
  'subscription-service': 'bg-teal-400',
}

function NodeContent({
  step,
  icon: Icon,
  iconColor,
  borderColor,
  bgColor,
  selected,
}: {
  step: SagaStep
  icon: any
  iconColor: string
  borderColor: string
  bgColor: string
  selected?: boolean
}) {
  return (
    <div
      className={`${baseNodeClass} ${borderColor} ${bgColor} ${
        selected ? 'ring-2 ring-offset-1 ring-primary-400 shadow-md' : 'hover:shadow-md'
      }`}
    >
      {/* 服务色条 —— 垂直泳道标识 */}
      <div
        className={`absolute left-0 top-2.5 bottom-2.5 w-1 rounded-r ${
          serviceStripeColors[step.service || ''] || 'bg-slate-300'
        }`}
      />
      <Handle type="target" position={Position.Top} className="!w-2.5 !h-2.5 !bg-slate-400" />
      <div className="flex items-center gap-2.5">
        <div className={`w-8 h-8 rounded-lg flex items-center justify-center ${iconColor}`}>
          <Icon className="w-4 h-4 text-white" />
        </div>
        <div className="flex-1 min-w-0">
          <div className="text-sm font-semibold text-slate-800 truncate">{step.name}</div>
          {step.service && (
            <div className="text-[10px] text-slate-500 truncate">{step.service}</div>
          )}
        </div>
      </div>
      {step.action && (
        <div className="mt-1.5 text-[10px] text-slate-500 truncate">
          <span className="font-mono bg-slate-100 px-1 rounded">{step.action}</span>
        </div>
      )}
      {step.compensation && (
        <div className="mt-1 text-[10px] text-red-500 truncate">
          ↶ {step.compensation}
        </div>
      )}
      <Handle type="source" position={Position.Bottom} className="!w-2.5 !h-2.5 !bg-slate-400" />
    </div>
  )
}

export const SagaStartNode = memo(function SagaStartNode(props: NodeProps<any>) {
  const step = props.data as SagaStep
  return (
    <NodeContent
      step={step}
      icon={Play}
      iconColor="bg-emerald-500"
      borderColor="border-emerald-200"
      bgColor="bg-emerald-50"
      selected={props.selected}
    />
  )
})

export const SagaEndNode = memo(function SagaEndNode(props: NodeProps<any>) {
  const step = props.data as SagaStep
  return (
    <NodeContent
      step={step}
      icon={CheckCircle}
      iconColor="bg-slate-500"
      borderColor="border-slate-200"
      bgColor="bg-slate-50"
      selected={props.selected}
    />
  )
})

export const SagaSyncNode = memo(function SagaSyncNode(props: NodeProps<any>) {
  const step = props.data as SagaStep
  return (
    <NodeContent
      step={step}
      icon={Zap}
      iconColor="bg-blue-500"
      borderColor="border-blue-200"
      bgColor="bg-blue-50"
      selected={props.selected}
    />
  )
})

export const SagaAsyncNode = memo(function SagaAsyncNode(props: NodeProps<any>) {
  const step = props.data as SagaStep
  return (
    <NodeContent
      step={step}
      icon={Clock}
      iconColor="bg-violet-500"
      borderColor="border-violet-200"
      bgColor="bg-violet-50"
      selected={props.selected}
    />
  )
})

export const SagaBranchNode = memo(function SagaBranchNode(props: NodeProps<any>) {
  const step = props.data as SagaStep
  return (
    <NodeContent
      step={step}
      icon={GitBranch}
      iconColor="bg-amber-500"
      borderColor="border-amber-200"
      bgColor="bg-amber-50"
      selected={props.selected}
    />
  )
})

export const nodeTypes = {
  sagaStart: SagaStartNode,
  sagaEnd: SagaEndNode,
  sagaSync: SagaSyncNode,
  sagaAsync: SagaAsyncNode,
  sagaBranch: SagaBranchNode,
}
