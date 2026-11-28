/**
 * Saga 可视化配置的类型定义
 * 兼容 contracts/sagas/*.yaml 与 resources/sagas/*.yaml 两种格式
 */

export interface SagaDefinition {
  id?: string
  name: string
  type: string
  trigger?: string[]
  key?: string
  steps: SagaStep[]
  description?: string
  version?: string
}

export interface SagaStep {
  id: string
  name: string
  type: 'sync' | 'async' | 'start' | 'end' | 'branch'
  service?: string
  action?: string
  actionType?: string
  wait?: string
  timeout?: string
  retry?: number
  compensation?: string
  compensateAction?: string
  onResult?: Record<string, string>
  notes?: string
  description?: string
  async?: boolean
  // 可视化布局属性
  position?: { x: number; y: number }
}

export interface SagaEdge {
  id: string
  source: string
  target: string
  type?: 'default' | 'compensation' | 'branch'
  label?: string
}

export interface SagaFlowData {
  nodes: SagaFlowNode[]
  edges: SagaFlowEdge[]
}

export interface SagaFlowNode {
  id: string
  type: 'sagaStart' | 'sagaEnd' | 'sagaSync' | 'sagaAsync' | 'sagaBranch'
  position: { x: number; y: number }
  data: SagaStep
}

export interface SagaFlowEdge {
  id: string
  source: string
  target: string
  type?: string
  label?: string
  animated?: boolean
  style?: React.CSSProperties
}

export const SAGA_STEP_TYPES = [
  { value: 'sync', label: 'Sync Step', color: '#3b82f6' },
  { value: 'async', label: 'Async Step', color: '#8b5cf6' },
  { value: 'branch', label: 'Branch Gate', color: '#f59e0b' },
] as const

export const SAGA_SERVICES = [
  'order-service',
  'payment-service',
  'inventory-service',
  'compliance-service',
  'detection-service',
  'care-service',
  'subscription-service',
  'oms-service',
] as const

export const DEFAULT_SAGA_YAML = `name: new-saga
type: custom
trigger: []
key: orderId
steps:
  - name: Start
    type: start
    description: Saga entry point
`
