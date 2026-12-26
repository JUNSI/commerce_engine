import type { CSSProperties } from 'react'

/**
 * Saga definition/designer types aligned with backend YamlSagaDefinition and
 * SagaDefinitionValidator. Only sync/async/branch steps are serialized into YAML;
 * start/end are synthetic fixed canvas nodes and are never sent to the backend.
 */

export type SagaStepType = 'sync' | 'async' | 'branch'
export type SagaFixedStepType = 'start' | 'end'
export type SagaAnyStepType = SagaStepType | SagaFixedStepType

export interface SagaPosition {
  x: number
  y: number
}

export interface SagaStep {
  id: string
  name: string
  type: SagaAnyStepType
  service?: string
  action?: string
  wait?: string
  timeout?: string
  retry?: number
  compensation?: string
  onResult?: Record<string, string>
  notes?: string
  description?: string
  async?: boolean
  timeoutAction?: string
  input?: string
  output?: string
  when?: string
  /** Visual layout only; persisted as metadata and never used to order execution. */
  position?: SagaPosition
}

export interface SagaDefinition {
  id?: string
  name: string
  type: string
  trigger?: string[]
  key?: string
  steps: SagaStep[]
  description?: string
  /** Designer metadata revision (distinct from backend integer governance version). */
  version?: string
  notes?: string
}

export interface SagaValidationIssue {
  field: string
  code: string
  message: string
  stepIndex?: number
  stepId?: string
  params?: Record<string, string | number>
}

export type SagaLifecycleStatus =
  | 'DRAFT'
  | 'VALIDATED'
  | 'APPROVED'
  | 'PREPARED'
  | 'ACTIVE'
  | 'SUPERSEDED'
  | 'INACTIVE'
  | 'ARCHIVED'
  | string

export interface SagaDefinitionVersionRow {
  id?: number
  sagaType: string
  version: number
  status: SagaLifecycleStatus
  active?: boolean
  sagaName?: string
  name?: string
  description?: string | null
  triggerEvents?: string | null
  trigger?: string[]
  keyField?: string | null
  key?: string | null
  metadataVersion?: string | null
  yamlVersion?: string | null
  yamlContent?: string | null
  contentHash?: string | null
  createdBy?: string | null
  createdAt?: string | null
  updatedBy?: string | null
  updatedAt?: string | null
  validatedBy?: string | null
  validatedAt?: string | null
  approvedBy?: string | null
  approvedAt?: string | null
  approvalComment?: string | null
  activatedBy?: string | null
  activatedAt?: string | null
  supersededAt?: string | null
  rollbackOfVersion?: number | null
  activeVersion?: number | null
  latestVersion?: number | null
  runtimeSource?: string | null
  activeYamlContent?: string | null
}

export interface SagaDefinitionListRow {
  id?: number
  sagaType: string
  sagaName?: string | null
  description?: string | null
  triggerEvents?: string | null
  keyField?: string | null
  metadataVersion?: string | null
  version?: number
  latestVersion?: number | null
  draftVersion?: number | null
  status?: SagaLifecycleStatus
  active?: boolean
  activeVersion?: number | null
  activeInstanceCount?: number
  instanceCount?: number
  instances?: number
  createdAt?: string | null
  updatedAt?: string | null
  createdBy?: string | null
  updatedBy?: string | null
}

export interface SagaImpact {
  sagaType?: string
  activeInstanceCount?: number
  activeInstancesByStatus?: Record<string, number>
  safeToDeactivate?: boolean
  runtimeActive?: boolean
  latestVersion?: number | null
  latestStatus?: string | null
  activeVersion?: number | null
}

export interface SagaDryRunResult {
  sagaType?: string
  version?: number
  status?: string
  valid?: boolean
  errors?: Array<{ field?: string; code?: string; message?: string; stepId?: string; stepIndex?: number }>
  canProceed?: boolean
  predictedSteps?: string[]
  risks?: string[]
}

export interface SagaFlowNodeData {
  step: SagaStep
  pseudo?: SagaFixedStepType
  index?: number
  issueCount?: number
  [key: string]: unknown
}

export interface SagaFlowNode {
  id: string
  type: 'sagaStart' | 'sagaEnd' | 'sagaSync' | 'sagaAsync' | 'sagaBranch'
  position: SagaPosition
  data: SagaFlowNodeData
  deletable?: boolean
  draggable?: boolean
  selectable?: boolean
}

export interface SagaFlowEdge {
  id: string
  source: string
  target: string
  type?: string
  label?: string
  animated?: boolean
  style?: CSSProperties
  selectable?: boolean
  focusable?: boolean
  deletable?: boolean
}

export interface SagaFlowData {
  nodes: SagaFlowNode[]
  edges: SagaFlowEdge[]
}

export const SAGA_STEP_TYPES = [
  { value: 'sync', label: 'Sync Step', labelKey: 'sd.syncStep' },
  { value: 'async', label: 'Async Step', labelKey: 'sd.asyncStep' },
  { value: 'branch', label: 'Branch Gate', labelKey: 'sd.branchGate' },
] as const

/**
 * Canonical service names accepted by the backend validator plus common registry
 * service names (logistics-service is included as a suggestion; server validates).
 */
export const SAGA_SERVICES = [
  'order-service',
  'payment-service',
  'inventory-service',
  'logistics-service',
  'compliance-service',
  'detection-service',
  'care-service',
  'cart-service',
  'subscription-service',
  'oms-service',
  'adapter-service',
  'notification-service',
  'fapiao-service',
  'catalog-service',
  'campaign-service',
] as const

export const SAGA_DEFAULT_TYPE = 'custom'

export const DEFAULT_SAGA_YAML = `name: new-saga
type: custom
key: orderId
version: '1.0'
steps:
  - id: step-1
    name: confirm-order
    type: sync
    service: order-service
    action: confirmOrder
`
