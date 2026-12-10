// @ts-nocheck
import * as yaml from 'js-yaml'
import type { SagaDefinition, SagaStep, SagaFlowNode, SagaFlowEdge } from '@/types/saga'

const NODE_WIDTH = 220
const NODE_HEIGHT = 80
const NODE_GAP_X = 60
const NODE_GAP_Y = 100

/**
 * 解析 YAML 字符串为 SagaDefinition
 */
export function parseSagaYaml(yamlText: string): { definition: SagaDefinition | null; error: string | null } {
  try {
    const doc = yaml.load(yamlText) as Record<string, any>
    if (!doc || typeof doc !== 'object') {
      return { definition: null, error: 'Invalid YAML: not an object' }
    }

    const steps: SagaStep[] = []
    const rawSteps = Array.isArray(doc.steps) ? doc.steps : []

    // 自动添加 Start 节点（如果用户没定义）
    const hasStart = rawSteps.some((s: any) => s.type === 'start' || s.name === 'Start')
    if (!hasStart && rawSteps.length > 0) {
      steps.push({
        id: 'start',
        name: 'Start',
        type: 'start',
        description: 'Saga entry point',
      })
    }

    rawSteps.forEach((s: any, idx: number) => {
      const stepType = inferStepType(s)
      steps.push({
        id: s.id || `step-${idx}`,
        name: s.name || `Step ${idx + 1}`,
        type: stepType,
        service: s.service || undefined,
        action: s.action || s.actionType || undefined,
        actionType: s.actionType || undefined,
        wait: s.wait || undefined,
        timeout: s.timeout || undefined,
        retry: typeof s.retry === 'number' ? s.retry : undefined,
        compensation: s.compensation || s.compensateAction || undefined,
        compensateAction: s.compensateAction || undefined,
        onResult: s.on_result || s.onResult || undefined,
        notes: s.notes || s.description || undefined,
        description: s.description || undefined,
        async: s.async === true || stepType === 'async',
      })
    })

    // 自动添加 End 节点
    if (steps.length > 0 && !steps.some(s => s.type === 'end')) {
      steps.push({
        id: 'end',
        name: 'End',
        type: 'end',
        description: 'Saga completion',
      })
    }

    const definition: SagaDefinition = {
      name: doc.name || doc.type || 'unnamed-saga',
      type: doc.type || doc.name || 'custom',
      trigger: Array.isArray(doc.trigger) ? doc.trigger : [],
      key: doc.key || 'orderId',
      steps,
      description: doc.description || '',
      version: doc.version || '1.0',
    }

    return { definition, error: null }
  } catch (e: any) {
    return { definition: null, error: e.message || 'YAML parse error' }
  }
}

/**
 * 将 SagaDefinition 序列化为 YAML 字符串
 * 保留可视化无关的字段，输出标准 contracts/sagas 格式
 */
export function stringifySagaYaml(def: SagaDefinition): string {
  const steps = def.steps
    .filter(s => s.type !== 'start' && s.type !== 'end')
    .map(s => {
      const obj: Record<string, any> = {
        name: s.name,
      }
      if (s.type === 'async') obj.type = 'async'
      else if (s.type === 'sync') obj.type = 'sync'
      if (s.service) obj.service = s.service
      if (s.action) obj.action = s.action
      if (s.wait) obj.wait = s.wait
      if (s.timeout) obj.timeout = s.timeout
      if (typeof s.retry === 'number') obj.retry = s.retry
      if (s.compensation) obj.compensation = s.compensation
      if (s.compensateAction) obj.compensateAction = s.compensateAction
      if (s.onResult && Object.keys(s.onResult).length > 0) {
        obj.on_result = s.onResult
      }
      if (s.notes) obj.notes = s.notes
      if (s.description) obj.description = s.description
      return obj
    })

  const doc: Record<string, any> = {
    name: def.name,
    type: def.type,
  }
  if (def.trigger && def.trigger.length > 0) doc.trigger = def.trigger
  if (def.key) doc.key = def.key
  if (steps.length > 0) doc.steps = steps
  if (def.description) doc.description = def.description

  return yaml.dump(doc, {
    indent: 2,
    lineWidth: 120,
    noRefs: true,
    sortKeys: false,
  })
}

/**
 * 将 SagaDefinition 转换为 React Flow 的 nodes + edges
 */
export function definitionToFlow(def: SagaDefinition): { nodes: SagaFlowNode[]; edges: SagaFlowEdge[] } {
  const nodes: SagaFlowNode[] = []
  const edges: SagaFlowEdge[] = []

  // 1. 按步骤首次出现的 service 顺序确定列顺序（垂直泳道布局）
  const serviceOrder: string[] = []
  def.steps.forEach(step => {
    const svc = step.service || 'system'
    if (!serviceOrder.includes(svc)) serviceOrder.push(svc)
  })

  const COLUMN_WIDTH = NODE_WIDTH + NODE_GAP_X + 40
  const serviceXMap = new Map<string, number>()
  serviceOrder.forEach((svc, idx) => {
    serviceXMap.set(svc, idx * COLUMN_WIDTH + 40)
  })

  // 2. 在每个服务列内，按步骤出现的顺序纵向排列
  const serviceYCursor = new Map<string, number>()
  serviceOrder.forEach(svc => serviceYCursor.set(svc, 60))

  def.steps.forEach((step, idx) => {
    const svc = step.service || 'system'
    const x = serviceXMap.get(svc)!
    const y = serviceYCursor.get(svc)!
    serviceYCursor.set(svc, y + NODE_HEIGHT + NODE_GAP_Y)

    const flowType = step.type === 'start'
      ? 'sagaStart'
      : step.type === 'end'
        ? 'sagaEnd'
        : step.type === 'branch'
          ? 'sagaBranch'
          : step.type === 'async'
            ? 'sagaAsync'
            : 'sagaSync'

    nodes.push({
      id: step.id,
      type: flowType,
      position: step.position || { x, y },
      data: { ...step },
    })

    // 自动连线：每个节点指向下一个节点
    if (idx < def.steps.length - 1) {
      const nextStep = def.steps[idx + 1]
      edges.push({
        id: `e-${step.id}-${nextStep.id}`,
        source: step.id,
        target: nextStep.id,
        type: 'smoothstep',
        animated: step.type === 'async',
      })
    }

    // 补偿边（虚线红色）
    if (step.compensation || step.compensateAction) {
      const compTarget = findCompensationTarget(step, def.steps, idx)
      if (compTarget) {
        edges.push({
          id: `e-comp-${step.id}-${compTarget.id}`,
          source: step.id,
          target: compTarget.id,
          type: 'smoothstep',
          label: step.compensation || step.compensateAction || 'compensate',
          animated: true,
          style: { stroke: '#ef4444', strokeDasharray: '5 5' },
        })
      }
    }
  })

  return { nodes, edges }
}

/**
 * 将 React Flow 的 nodes + edges 转换回 SagaDefinition
 */
export function flowToDefinition(nodes: SagaFlowNode[], edges: SagaFlowEdge[], base: Partial<SagaDefinition> = {}): SagaDefinition {
  // 按 Y 坐标排序，然后按 X 坐标排序，得到步骤执行顺序
  const sortedNodes = [...nodes].sort((a, b) => {
    if (Math.abs(a.position.y - b.position.y) < NODE_HEIGHT / 2) {
      return a.position.x - b.position.x
    }
    return a.position.y - b.position.y
  })

  const steps: SagaStep[] = sortedNodes.map(n => ({
    ...n.data,
    position: n.position,
  }))

  return {
    name: base.name || 'unnamed-saga',
    type: base.type || 'custom',
    trigger: base.trigger || [],
    key: base.key || 'orderId',
    steps,
    description: base.description || '',
    version: base.version || '1.0',
  }
}

/**
 * 验证 SagaDefinition 的完整性
 */
export function validateSagaDefinition(def: SagaDefinition): string[] {
  const errors: string[] = []
  if (!def.name || def.name.trim().length === 0) {
    errors.push('Saga name is required')
  }
  if (!def.type || def.type.trim().length === 0) {
    errors.push('Saga type is required')
  }
  if (!def.steps || def.steps.length === 0) {
    errors.push('At least one step is required')
  }

  const stepNames = new Set<string>()
  def.steps.forEach((step, idx) => {
    if (!step.name || step.name.trim().length === 0) {
      errors.push(`Step ${idx + 1}: name is required`)
    }
    if (stepNames.has(step.name)) {
      errors.push(`Duplicate step name: ${step.name}`)
    }
    stepNames.add(step.name)

    if (step.type === 'sync') {
      if (!step.service) {
        errors.push(`Step "${step.name}": service is required`)
      }
      if (!step.action && !step.actionType) {
        errors.push(`Step "${step.name}": action is required`)
      }
    }

    if (step.type === 'async') {
      if (!step.service && !step.wait) {
        errors.push(`Step "${step.name}": either service or wait condition is required`)
      }
      if (step.service && !step.action && !step.actionType) {
        errors.push(`Step "${step.name}": action is required when service is specified`)
      }
    }

    if (step.type === 'branch') {
      if (!step.onResult || Object.keys(step.onResult).length === 0) {
        errors.push(`Step "${step.name}": branch step must have on_result conditions`)
      }
    }
  })

  const hasStart = def.steps.some(s => s.type === 'start')
  const hasEnd = def.steps.some(s => s.type === 'end')
  if (!hasStart) errors.push('Saga must have a Start step')
  if (!hasEnd) errors.push('Saga must have an End step')

  return errors
}

// ---- internal helpers ----

function inferStepType(raw: any): SagaStep['type'] {
  if (raw.type === 'start' || raw.name === 'Start') return 'start'
  if (raw.type === 'end' || raw.name === 'End') return 'end'
  if (raw.type === 'branch' || raw.on_result || raw.onResult) return 'branch'
  if (raw.type === 'async' || raw.async === true) return 'async'
  if (raw.type === 'sync') return 'sync'
  return 'sync'
}

function findCompensationTarget(step: SagaStep, allSteps: SagaStep[], currentIdx: number): SagaStep | null {
  // 简化逻辑：补偿动作通常指向前一步或同服务的反向动作
  // 在可视化中，我们让用户手动拖拽补偿边；这里做简单推断
  if (currentIdx > 0) {
    return allSteps[currentIdx - 1]
  }
  return null
}
