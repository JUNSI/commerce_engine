import * as yaml from 'js-yaml'
import type {
  SagaDefinition,
  SagaFlowEdge,
  SagaFlowNode,
  SagaStep,
  SagaStepType,
  SagaValidationIssue,
} from '@/types/saga'

export const SAGA_START_NODE_ID = '__saga_start__'
export const SAGA_END_NODE_ID = '__saga_end__'

const NODE_HEIGHT = 96
const NODE_GAP_Y = 72
const DEFAULT_X = 64
const DEFAULT_START_Y = 24

const EXECUTABLE_STEP_TYPES: SagaStepType[] = ['sync', 'async', 'branch']
const TOP_LEVEL_FIELDS = new Set(['type', 'name', 'trigger', 'key', 'description', 'version', 'steps', 'notes'])
const STEP_FIELDS = new Set([
  'id',
  'name',
  'type',
  'service',
  'action',
  'compensation',
  'compensateAction',
  'description',
  'async',
  'timeout',
  'retry',
  'wait',
  'on_result',
  'onResult',
  'timeout_action',
  'input',
  'output',
  'notes',
  'when',
  'position',
])

const CONTROL_KEYWORDS = new Set(['next', 'pause', 'compensate-all', 'fallback'])
const COMPOSER_ACTIONS = new Set([
  'parallel',
  'publish',
  'wait',
  'local-cache',
  'escalate-to-manual',
  'manual',
  'manual-ticket',
  'retry-queue',
  'compensate-all',
])
const ACTION_PREFIX_PATTERN = /^([A-Za-z][A-Za-z0-9_-]*)\./
const COMPOSER_PATTERN = /^([A-Za-z][A-Za-z0-9_-]*)\s*\(/
const TIMEOUT_PATTERN = /^(none|[1-9]\d*(ms|s|m|h|d))$/i

function isPlainObject(value: unknown): value is Record<string, unknown> {
  return typeof value === 'object' && value !== null && !Array.isArray(value)
}

function readStringField(
  source: Record<string, unknown>,
  key: string,
  path: string,
): string | undefined {
  const value = source[key]
  if (value === undefined || value === null) return undefined
  if (typeof value !== 'string') {
    throw new Error(`${path}.${key} must be a string`)
  }
  return value
}

function formatYamlParseError(error: unknown): string {
  const err = error as { message?: string; mark?: { line?: number; column?: number } } | null
  const message = err?.message || 'Invalid YAML'
  if (err?.mark && typeof err.mark.line === 'number') {
    const line = err.mark.line + 1
    const column = typeof err.mark.column === 'number' ? err.mark.column + 1 : 1
    return `${message} (line ${line}, column ${column})`
  }
  return message
}

function normalizeTrigger(value: unknown, path: string): string[] | undefined {
  if (value === undefined || value === null) return undefined
  if (typeof value === 'string') {
    return value
      .split(',')
      .map((item) => item.trim())
      .filter(Boolean)
  }
  if (Array.isArray(value)) {
    const result: string[] = []
    value.forEach((item, index) => {
      if (typeof item !== 'string' && typeof item !== 'number') {
        throw new Error(`${path}.trigger[${index}] must be a string`)
      }
      const text = String(item).trim()
      if (text) result.push(text)
    })
    return result
  }
  throw new Error(`${path}.trigger must be a string or a list of strings`)
}

function normalizeMetadataVersion(value: unknown, path: string): string | undefined {
  if (value === undefined || value === null) return undefined
  if (typeof value === 'string' || typeof value === 'number' || typeof value === 'boolean') {
    return String(value)
  }
  throw new Error(`${path}.version must be a scalar value`)
}

function inferStepType(raw: Record<string, unknown>): SagaStepType {
  const rawType = typeof raw.type === 'string' ? raw.type.trim().toLowerCase() : ''
  if (rawType) {
    if (EXECUTABLE_STEP_TYPES.includes(rawType as SagaStepType)) return rawType as SagaStepType
    throw new Error(`Unsupported step type '${rawType}'; executable step types are sync, async, branch`)
  }
  if (raw.async === true) return 'async'
  const onResult = raw.on_result ?? raw.onResult
  if (isPlainObject(onResult) && Object.keys(onResult).length > 0) return 'branch'
  return 'sync'
}

/**
 * Parse YAML text into a SagaDefinition. Syntax errors, unsupported fields,
 * malformed step objects and unsupported step types are reported as errors.
 * Missing/empty steps are kept in the definition so local validation can report
 * EMPTY_STEPS instead of silently fabricating start/end steps.
 */
export function parseSagaYaml(yamlText: string): { definition: SagaDefinition | null; error: string | null } {
  if (typeof yamlText !== 'string' || yamlText.trim().length === 0) {
    return { definition: null, error: 'YAML content is required' }
  }
  let parsed: unknown
  try {
    parsed = yaml.load(yamlText)
  } catch (error) {
    return { definition: null, error: formatYamlParseError(error) }
  }
  if (!isPlainObject(parsed)) {
    return { definition: null, error: 'Saga YAML root must be an object' }
  }

  try {
    for (const key of Object.keys(parsed)) {
      if (!TOP_LEVEL_FIELDS.has(key)) {
        throw new Error(`Unsupported top-level field '${key}'`)
      }
    }

    const rawType = readStringField(parsed, 'type', 'saga')
    const rawName = readStringField(parsed, 'name', 'saga')
    const rawKey = readStringField(parsed, 'key', 'saga')
    const description = readStringField(parsed, 'description', 'saga')
    const notes = readStringField(parsed, 'notes', 'saga')
    const version = normalizeMetadataVersion(parsed.version, 'saga')
    const trigger = normalizeTrigger(parsed.trigger, 'saga')
    const effectiveType = (rawType && rawType.trim()) || (rawName && rawName.trim()) || ''
    const name = (rawName && rawName.trim()) || effectiveType

    const rawSteps = parsed.steps
    if (rawSteps !== undefined && rawSteps !== null && !Array.isArray(rawSteps)) {
      throw new Error('saga.steps must be a list')
    }

    const steps: SagaStep[] = []
    if (Array.isArray(rawSteps)) {
      rawSteps.forEach((rawStep, index) => {
        const path = `steps[${index}]`
        if (!isPlainObject(rawStep)) {
          throw new Error(`${path} must be an object`)
        }
        for (const field of Object.keys(rawStep)) {
          if (!STEP_FIELDS.has(field)) {
            throw new Error(`${path}: unsupported step field '${field}'`)
          }
        }
        const stepType = inferStepType(rawStep)
        const rawId = readStringField(rawStep, 'id', path)
        const rawStepName = readStringField(rawStep, 'name', path)
        if (rawId !== undefined && rawId.trim().length === 0) {
          throw new Error(`${path}.id must not be blank`)
        }
        const nameValue = rawStepName ?? ''
        const idValue = (rawId && rawId.trim()) || nameValue.trim() || `step-${index + 1}`

        const service = readStringField(rawStep, 'service', path)
        const action = readStringField(rawStep, 'action', path)
        const wait = readStringField(rawStep, 'wait', path)
        const timeout = readStringField(rawStep, 'timeout', path)
        const descriptionValue = readStringField(rawStep, 'description', path)
        const notesValue = readStringField(rawStep, 'notes', path)
        const timeoutAction = readStringField(rawStep, 'timeout_action', path)
        const input = readStringField(rawStep, 'input', path)
        const output = readStringField(rawStep, 'output', path)
        const when = readStringField(rawStep, 'when', path)

        const compensation =
          readStringField(rawStep, 'compensation', path) ?? readStringField(rawStep, 'compensateAction', path)

        let retry: number | undefined
        if (rawStep.retry !== undefined && rawStep.retry !== null) {
          if (typeof rawStep.retry === 'number') {
            retry = rawStep.retry
          } else if (typeof rawStep.retry === 'string' && /^\d+$/.test(rawStep.retry.trim())) {
            retry = parseInt(rawStep.retry.trim(), 10)
          } else {
            throw new Error(`${path}.retry must be a non-negative integer`)
          }
        }

        let asyncFlag: boolean | undefined
        if (rawStep.async !== undefined && rawStep.async !== null) {
          if (typeof rawStep.async !== 'boolean') throw new Error(`${path}.async must be a boolean`)
          asyncFlag = rawStep.async
        }

        let onResult: Record<string, string> | undefined
        const rawOnResult = rawStep.on_result ?? rawStep.onResult
        if (rawOnResult !== undefined && rawOnResult !== null) {
          if (!isPlainObject(rawOnResult)) {
            throw new Error(`${path}.on_result must be a map of result codes to actions/targets`)
          }
          const entries = Object.entries(rawOnResult)
          if (entries.length > 0) {
            const mapping: Record<string, string> = {}
            entries.forEach(([key, value]) => {
              if (typeof value !== 'string') {
                throw new Error(`${path}.on_result.${key} must be a string action or target step`)
              }
              mapping[key] = value
            })
            onResult = mapping
          }
        }

        let position: { x: number; y: number } | undefined
        if (isPlainObject(rawStep.position)) {
          const x = rawStep.position.x
          const y = rawStep.position.y
          if (typeof x === 'number' && typeof y === 'number' && Number.isFinite(x) && Number.isFinite(y)) {
            position = { x, y }
          }
        }

        const step: SagaStep = {
          id: idValue,
          name: nameValue,
          type: stepType,
        }
        if (service !== undefined) step.service = service
        if (action !== undefined) step.action = action
        if (compensation !== undefined) step.compensation = compensation
        if (wait !== undefined) step.wait = wait
        if (timeout !== undefined) step.timeout = timeout
        if (retry !== undefined) step.retry = retry
        if (onResult) step.onResult = onResult
        if (notesValue !== undefined) step.notes = notesValue
        if (descriptionValue !== undefined) step.description = descriptionValue
        if (asyncFlag !== undefined) step.async = asyncFlag
        if (timeoutAction !== undefined) step.timeoutAction = timeoutAction
        if (input !== undefined) step.input = input
        if (output !== undefined) step.output = output
        if (when !== undefined) step.when = when
        if (position) step.position = position
        steps.push(step)
      })
    }

    const definition: SagaDefinition = {
      name,
      type: effectiveType,
      steps,
    }
    if (rawKey !== undefined) definition.key = rawKey
    if (trigger !== undefined) definition.trigger = trigger
    if (description !== undefined) definition.description = description
    if (version !== undefined) definition.version = version
    if (notes !== undefined) definition.notes = notes

    return { definition, error: null }
  } catch (error) {
    return {
      definition: null,
      error: error instanceof Error ? error.message : 'Invalid Saga YAML structure',
    }
  }
}

/**
 * Deterministically serialize a definition into the backend YAML shape.
 * Synthetic start/end nodes are excluded; visual positions are emitted as step
 * metadata (`position`) and never influence step order.
 */
export function stringifySagaYaml(def: SagaDefinition): string {
  const steps = (def.steps || [])
    .filter((step) => EXECUTABLE_STEP_TYPES.includes(step.type as SagaStepType))
    .map((step) => {
      const obj: Record<string, unknown> = {
        id: step.id,
        name: step.name,
        type: step.type,
      }
      if (step.service !== undefined && step.service !== '') obj.service = step.service
      if (step.action !== undefined && step.action !== '') obj.action = step.action
      if (step.compensation !== undefined && step.compensation !== '') obj.compensation = step.compensation
      if (step.wait !== undefined && step.wait !== '') obj.wait = step.wait
      if (step.timeout !== undefined && step.timeout !== '') obj.timeout = step.timeout
      if (typeof step.retry === 'number' && Number.isFinite(step.retry)) obj.retry = step.retry
      if (step.async !== undefined) obj.async = step.async
      if (step.onResult && Object.keys(step.onResult).length > 0) obj.on_result = { ...step.onResult }
      if (step.notes !== undefined && step.notes !== '') obj.notes = step.notes
      if (step.description !== undefined && step.description !== '') obj.description = step.description
      if (step.timeoutAction !== undefined && step.timeoutAction !== '') obj.timeout_action = step.timeoutAction
      if (step.input !== undefined && step.input !== '') obj.input = step.input
      if (step.output !== undefined && step.output !== '') obj.output = step.output
      if (step.when !== undefined && step.when !== '') obj.when = step.when
      if (
        step.position &&
        Number.isFinite(step.position.x) &&
        Number.isFinite(step.position.y)
      ) {
        obj.position = { x: step.position.x, y: step.position.y }
      }
      return obj
    })

  const doc: Record<string, unknown> = {
    name: def.name || def.type || '',
    type: def.type || def.name || '',
  }
  if (def.trigger && def.trigger.length > 0) doc.trigger = def.trigger
  if (def.key !== undefined && def.key !== '') doc.key = def.key
  if (def.description !== undefined && def.description !== '') doc.description = def.description
  if (def.version !== undefined && def.version !== '') doc.version = def.version
  if (def.notes !== undefined && def.notes !== '') doc.notes = def.notes
  doc.steps = steps

  return yaml.dump(doc, {
    indent: 2,
    lineWidth: -1,
    noRefs: true,
    sortKeys: false,
  })
}

export function createDefaultSagaDefinition(): SagaDefinition {
  return {
    name: 'new-saga',
    type: 'custom',
    trigger: [],
    key: 'orderId',
    description: '',
    version: '1.0',
    steps: [
      {
        id: 'step-1',
        name: 'confirm-order',
        type: 'sync',
        service: 'order-service',
        action: 'confirmOrder',
      },
    ],
  }
}

function flowTypeForStep(step: SagaStep): SagaFlowNode['type'] {
  if (step.type === 'async') return 'sagaAsync'
  if (step.type === 'branch') return 'sagaBranch'
  return 'sagaSync'
}

function hasFinitePosition(position: SagaStep['position']): position is { x: number; y: number } {
  return Boolean(position && Number.isFinite(position.x) && Number.isFinite(position.y))
}

export function stripTargetPrefix(value: string): string {
  const trimmed = value.trim()
  const lower = trimmed.toLowerCase()
  for (const prefix of ['goto:', 'jump:', 'step:', 'to:']) {
    if (lower.startsWith(prefix)) return trimmed.slice(prefix.length).trim()
  }
  return trimmed
}

export function isNextControl(value: string): boolean {
  const lower = value.trim().toLowerCase()
  return lower === 'next' || lower.startsWith('next(') || lower.startsWith('next ')
}

export function isTerminalControl(value: string): boolean {
  const lower = value.trim().toLowerCase()
  if (lower === 'pause' || lower === 'compensate-all' || lower === 'fallback') return true
  return (
    lower.startsWith('pause(') ||
    lower.startsWith('pause ') ||
    lower.startsWith('fallback(') ||
    lower.startsWith('fallback ')
  )
}

export function isControlDirective(value: string): boolean {
  if (isNextControl(value) || isTerminalControl(value)) return true
  const lower = value.trim().toLowerCase()
  return CONTROL_KEYWORDS.has(lower)
}

function buildStepLookup(steps: SagaStep[]): Map<string, number> {
  const lookup = new Map<string, number>()
  steps.forEach((step, index) => {
    const id = (step.id || '').trim()
    const name = (step.name || '').trim()
    const key = id || name
    if (key && !lookup.has(key)) lookup.set(key, index)
    if (name && !lookup.has(name)) lookup.set(name, index)
    if (id && !lookup.has(id)) lookup.set(id, index)
  })
  return lookup
}

interface RoutingEdge {
  targetIndex: number
  label?: string
  kind: 'default' | 'next' | 'branch'
}

function computeRoutingEdges(step: SagaStep, index: number, steps: SagaStep[], lookup: Map<string, number>): RoutingEdge[] {
  const result: RoutingEdge[] = []
  const onResult = step.onResult && Object.keys(step.onResult).length > 0 ? step.onResult : null
  if (!onResult) {
    if (index + 1 < steps.length) result.push({ targetIndex: index + 1, kind: 'default' })
    return result
  }
  let hasExplicitTarget = false
  let hasNext = false
  for (const [key, rawValue] of Object.entries(onResult)) {
    if (typeof rawValue !== 'string') continue
    const value = rawValue.trim()
    if (!value) continue
    if (isControlDirective(value)) {
      if (isNextControl(value)) {
        hasNext = true
        if (index + 1 < steps.length) result.push({ targetIndex: index + 1, label: key, kind: 'next' })
      }
      continue
    }
    const targetRef = stripTargetPrefix(value)
    const targetIndex = lookup.get(targetRef)
    if (targetIndex !== undefined) {
      hasExplicitTarget = true
      result.push({ targetIndex, label: key, kind: 'branch' })
    }
  }
  if (!hasExplicitTarget && !hasNext && index + 1 < steps.length) {
    result.push({ targetIndex: index + 1, kind: 'default' })
  } else if (hasExplicitTarget && hasNext && index + 1 < steps.length) {
    const alreadyAddedNext = result.some((edge) => edge.targetIndex === index + 1 && edge.kind === 'next')
    if (!alreadyAddedNext) result.push({ targetIndex: index + 1, kind: 'default' })
  }
  return result
}

function isTerminalOnlyStep(step: SagaStep): boolean {
  if (!step.onResult || Object.keys(step.onResult).length === 0) return false
  const values = Object.values(step.onResult).filter((value): value is string => typeof value === 'string')
  return values.length > 0 && values.every((value) => isTerminalControl(value))
}

/**
 * Deterministic conversion from definition to React Flow nodes/edges.
 * Step order always follows definition.steps; positions never affect ordering.
 * Edges are derived from on_result routing and sequential fallthrough.
 */
export function definitionToFlow(def: SagaDefinition): { nodes: SagaFlowNode[]; edges: SagaFlowEdge[] } {
  const steps = (def.steps || []).filter((step) => EXECUTABLE_STEP_TYPES.includes(step.type as SagaStepType))
  const nodes: SagaFlowNode[] = []
  const edges: SagaFlowEdge[] = []

  const firstExplicit = steps.length > 0 && hasFinitePosition(steps[0].position) ? steps[0].position : null
  const lastExplicit =
    steps.length > 0 && hasFinitePosition(steps[steps.length - 1].position)
      ? steps[steps.length - 1].position
      : null

  const startPosition = firstExplicit
    ? { x: firstExplicit.x, y: Math.max(0, firstExplicit.y - 150) }
    : { x: DEFAULT_X, y: DEFAULT_START_Y }
  const endPosition = lastExplicit
    ? { x: lastExplicit.x, y: lastExplicit.y + 150 }
    : {
        x: DEFAULT_X,
        y: DEFAULT_START_Y + (steps.length + 1) * (NODE_HEIGHT + NODE_GAP_Y),
      }

  nodes.push({
    id: SAGA_START_NODE_ID,
    type: 'sagaStart',
    position: startPosition,
    data: {
      pseudo: 'start',
      step: {
        id: SAGA_START_NODE_ID,
        name: 'Start',
        type: 'start',
        description: 'Saga entry point',
      },
    },
    deletable: false,
    draggable: false,
    selectable: true,
  })

  steps.forEach((step, index) => {
    const fallbackPosition = {
      x: DEFAULT_X,
      y: DEFAULT_START_Y + (index + 1) * (NODE_HEIGHT + NODE_GAP_Y),
    }
    const position = hasFinitePosition(step.position) ? { ...step.position } : fallbackPosition
    nodes.push({
      id: step.id,
      type: flowTypeForStep(step),
      position,
      data: {
        step: { ...step, position },
        index,
      },
      deletable: true,
      draggable: true,
      selectable: true,
    })
  })

  nodes.push({
    id: SAGA_END_NODE_ID,
    type: 'sagaEnd',
    position: endPosition,
    data: {
      pseudo: 'end',
      step: {
        id: SAGA_END_NODE_ID,
        name: 'End',
        type: 'end',
        description: 'Saga completion',
      },
    },
    deletable: false,
    draggable: false,
    selectable: true,
  })

  if (steps.length > 0) {
    edges.push({
      id: `e-${SAGA_START_NODE_ID}-${steps[0].id}`,
      source: SAGA_START_NODE_ID,
      target: steps[0].id,
      type: 'smoothstep',
      animated: steps[0].type === 'async',
      selectable: false,
      focusable: false,
      deletable: false,
    })
  }

  const lookup = buildStepLookup(steps)
  steps.forEach((step, index) => {
    const routing = computeRoutingEdges(step, index, steps, lookup)
    routing.forEach((edge, edgeIndex) => {
      const target = steps[edge.targetIndex]
      if (!target) return
      const labelPart = edge.label ? `-${edge.label}` : ''
      edges.push({
        id: `e-${step.id}-${target.id}${labelPart}-${edgeIndex}`,
        source: step.id,
        target: target.id,
        type: 'smoothstep',
        label: edge.label,
        animated: step.type === 'async',
        selectable: false,
        focusable: false,
        deletable: false,
      })
    })
  })

  if (steps.length > 0) {
    const lastStep = steps[steps.length - 1]
    const lastOutgoing = computeRoutingEdges(lastStep, steps.length - 1, steps, lookup)
    if (lastOutgoing.length === 0 && !isTerminalOnlyStep(lastStep)) {
      edges.push({
        id: `e-${lastStep.id}-${SAGA_END_NODE_ID}`,
        source: lastStep.id,
        target: SAGA_END_NODE_ID,
        type: 'smoothstep',
        animated: lastStep.type === 'async',
        selectable: false,
        focusable: false,
        deletable: false,
      })
    }
  }

  return { nodes, edges }
}

/**
 * Convert canvas nodes back to a definition. Execution order is preserved from
 * `base.steps` (new business nodes append in array order); node coordinates only
 * update `position` metadata and never reorder steps. Routing is stored in each
 * step's `onResult` map, so edges are derived rather than reversely guessed.
 */
export function flowToDefinition(
  nodes: SagaFlowNode[],
  _edges: SagaFlowEdge[],
  base: Partial<SagaDefinition> = {},
): SagaDefinition {
  const businessNodes = nodes.filter(
    (node) =>
      !node.data?.pseudo &&
      node.type !== 'sagaStart' &&
      node.type !== 'sagaEnd' &&
      node.id !== SAGA_START_NODE_ID &&
      node.id !== SAGA_END_NODE_ID &&
      EXECUTABLE_STEP_TYPES.includes(node.data?.step?.type as SagaStepType),
  )
  const nodeById = new Map(businessNodes.map((node) => [node.id, node]))
  const orderedIds: string[] = []
  const seen = new Set<string>()
  ;(base.steps || []).forEach((step) => {
    if (nodeById.has(step.id) && !seen.has(step.id)) {
      orderedIds.push(step.id)
      seen.add(step.id)
    }
  })
  businessNodes.forEach((node) => {
    if (!seen.has(node.id)) {
      orderedIds.push(node.id)
      seen.add(node.id)
    }
  })

  const steps: SagaStep[] = orderedIds
    .map((id) => nodeById.get(id))
    .filter((node): node is SagaFlowNode => Boolean(node))
    .map((node) => ({
      ...node.data.step,
      id: node.id,
      type: node.data.step.type,
      position: { x: node.position.x, y: node.position.y },
    }))

  return {
    ...base,
    name: base.name ?? 'unnamed-saga',
    type: base.type ?? 'custom',
    trigger: base.trigger ?? [],
    key: base.key,
    description: base.description,
    version: base.version,
    notes: base.notes,
    steps,
  }
}

function issue(
  field: string,
  code: string,
  message: string,
  extra: Partial<SagaValidationIssue> = {},
): SagaValidationIssue {
  return { field, code, message, ...extra }
}

function hasServicePrefix(action: string): boolean {
  return ACTION_PREFIX_PATTERN.test(action.trim())
}

function isComposerAction(action: string): boolean {
  const trimmed = action.trim()
  const lower = trimmed.toLowerCase()
  if (COMPOSER_ACTIONS.has(lower)) return true
  const match = COMPOSER_PATTERN.exec(trimmed)
  return Boolean(match && COMPOSER_ACTIONS.has(match[1].toLowerCase()))
}

/**
 * Local validation mirroring SagaDefinitionValidator rules that can be checked
 * without the backend action registry (required fields, duplicate ids/names,
 * service/action shape, timeout/retry format, branch targets, cycles, unreachable
 * steps, empty steps). Unknown services/actions remain authoritative on the server.
 */
export function validateSagaDefinition(
  def: SagaDefinition,
  options: { expectedType?: string } = {},
): SagaValidationIssue[] {
  const issues: SagaValidationIssue[] = []
  const type = (def.type || '').trim()
  const name = (def.name || '').trim()
  if (!type && !name) {
    issues.push(issue('type', 'TYPE_REQUIRED', 'Saga type is required'))
  }
  if (options.expectedType && type && type !== options.expectedType) {
    issues.push(
      issue(
        'type',
        'TYPE_MISMATCH',
        `YAML type '${type}' does not match path saga type '${options.expectedType}'`,
        { params: { expected: options.expectedType, actual: type } },
      ),
    )
  }

  const steps = Array.isArray(def.steps) ? def.steps : []
  if (steps.length === 0) {
    issues.push(issue('steps', 'EMPTY_STEPS', 'At least one executable step is required'))
    return issues
  }

  const lookup = new Map<string, number>()
  const seenIds = new Set<string>()
  const seenNames = new Set<string>()
  const stepIds: string[] = []

  // First collect all step id/name references so forward branch targets resolve
  // regardless of declaration order (first occurrence wins, like the backend).
  steps.forEach((step, index) => {
    const rawId = (step.id || '').trim()
    const rawName = (step.name || '').trim()
    const key = rawId || rawName
    if (key && !lookup.has(key)) lookup.set(key, index)
    if (rawName && !lookup.has(rawName)) lookup.set(rawName, index)
    if (rawId && !lookup.has(rawId)) lookup.set(rawId, index)
  })

  steps.forEach((step, index) => {
    const prefix = `steps[${index}]`
    const rawId = (step.id || '').trim()
    const rawName = (step.name || '').trim()
    const stepId = rawId || rawName
    stepIds.push(stepId)
    const meta = { stepIndex: index, stepId: stepId || undefined }

    if (!rawId) {
      issues.push(issue(`${prefix}.id`, 'INVALID_STEP_ID', 'Step id must not be blank', meta))
    }
    if (!rawName) {
      issues.push(issue(`${prefix}.name`, 'REQUIRED', 'Step name is required', meta))
    }
    if (stepId) {
      if (seenIds.has(stepId)) {
        issues.push(
          issue(`${prefix}.id`, 'DUPLICATE_STEP_ID', `Duplicate step id: ${stepId}`, {
            ...meta,
            params: { id: stepId },
          }),
        )
      } else {
        seenIds.add(stepId)
      }
      if (rawName) {
        if (seenNames.has(rawName)) {
          issues.push(
            issue(`${prefix}.name`, 'DUPLICATE_STEP_NAME', `Duplicate step name: ${rawName}`, {
              ...meta,
              params: { name: rawName },
            }),
          )
        } else {
          seenNames.add(rawName)
        }
      }
    }

    if (!EXECUTABLE_STEP_TYPES.includes(step.type as SagaStepType)) {
      issues.push(
        issue(
          `${prefix}.type`,
          'UNSUPPORTED_STEP_TYPE',
          `Unsupported step type '${step.type}'; executable step types are sync, async, branch`,
          { ...meta, params: { type: step.type } },
        ),
      )
    }

    const action = (step.action || '').trim()
    const service = (step.service || '').trim()
    if (!action) {
      issues.push(issue(`${prefix}.action`, 'REQUIRED', 'Step action is required', meta))
    } else if (!service && !hasServicePrefix(action) && !isComposerAction(action)) {
      issues.push(
        issue(
          `${prefix}.service`,
          'REQUIRED',
          'Step service is required (or use a service-prefixed action like inventory.Reserve)',
          meta,
        ),
      )
    }

    const timeout = step.timeout
    if (timeout !== undefined && timeout !== null) {
      const trimmed = String(timeout).trim()
      if (trimmed !== '' && !TIMEOUT_PATTERN.test(trimmed)) {
        issues.push(
          issue(
            `${prefix}.timeout`,
            'INVALID_TIMEOUT',
            `Malformed timeout '${trimmed}'; expected e.g. 500ms, 5s, 2m, 6h or none`,
            { ...meta, params: { value: trimmed } },
          ),
        )
      }
    }

    if (step.retry !== undefined && step.retry !== null) {
      const validRetry = typeof step.retry === 'number' && Number.isInteger(step.retry) && step.retry >= 0
      if (!validRetry) {
        issues.push(
          issue(`${prefix}.retry`, 'INVALID_RETRY', 'retry must be a non-negative integer', {
            ...meta,
            params: { value: String(step.retry) },
          }),
        )
      }
    }

    const onResult = step.onResult
    const hasOnResult = Boolean(onResult && Object.keys(onResult).length > 0)
    if (step.type === 'branch' && !hasOnResult) {
      issues.push(
        issue(`${prefix}.onResult`, 'REQUIRED', 'Branch step must define on_result mappings', meta),
      )
    }
    if (onResult && typeof onResult === 'object') {
      for (const [key, rawValue] of Object.entries(onResult)) {
        if (!key || key.trim().length === 0) {
          issues.push(
            issue(`${prefix}.onResult`, 'INVALID_BRANCH_KEY', 'on_result keys must not be blank', meta),
          )
          continue
        }
        if (typeof rawValue !== 'string') {
          issues.push(
            issue(
              `${prefix}.onResult.${key}`,
              'INVALID_BRANCH_TARGET',
              'on_result value must be a string action or target step',
              { ...meta, params: { key } },
            ),
          )
          continue
        }
        const value = rawValue.trim()
        if (!value) {
          issues.push(
            issue(
              `${prefix}.onResult.${key}`,
              'INVALID_BRANCH_TARGET',
              'Branch target must not be empty',
              { ...meta, params: { key, value: rawValue } },
            ),
          )
          continue
        }
        if (isControlDirective(value)) continue
        const targetRef = stripTargetPrefix(value)
        if (!lookup.has(targetRef)) {
          issues.push(
            issue(
              `${prefix}.onResult.${key}`,
              'INVALID_BRANCH_TARGET',
              `Unknown branch target '${value}' in step '${stepId}'`,
              { ...meta, params: { key, value } },
            ),
          )
        }
      }
    }
  })

  // Build transition graph exactly like the backend validator.
  const stepCount = steps.length
  const graph: Array<Set<number>> = Array.from({ length: stepCount }, () => new Set<number>())
  for (let i = 0; i < stepCount; i += 1) {
    const step = steps[i]
    const fields = step.onResult && Object.keys(step.onResult).length > 0 ? Object.entries(step.onResult) : []
    if (fields.length === 0) {
      if (i + 1 < stepCount) graph[i].add(i + 1)
      continue
    }
    let hasExplicitTarget = false
    let hasNext = false
    for (const [, rawValue] of fields) {
      if (typeof rawValue !== 'string') continue
      const value = rawValue.trim()
      if (!value) continue
      if (isControlDirective(value)) {
        if (isNextControl(value)) {
          hasNext = true
          if (i + 1 < stepCount) graph[i].add(i + 1)
        }
        continue
      }
      const targetRef = stripTargetPrefix(value)
      const targetIndex = lookup.get(targetRef)
      if (targetIndex !== undefined) {
        hasExplicitTarget = true
        graph[i].add(targetIndex)
      }
    }
    if (!hasExplicitTarget && !hasNext && i + 1 < stepCount) graph[i].add(i + 1)
    else if (hasExplicitTarget && hasNext && i + 1 < stepCount) graph[i].add(i + 1)
  }

  // Cycle detection
  const colors = new Array<number>(stepCount).fill(0)
  const reportedCycles = new Set<number>()
  const visit = (node: number) => {
    colors[node] = 1
    for (const next of graph[node]) {
      if (colors[next] === 1) {
        if (!reportedCycles.has(next)) {
          reportedCycles.add(next)
          issues.push(
            issue(
              `steps[${next}]`,
              'CYCLE_DETECTED',
              `Cycle detected in step transitions involving step '${stepIds[next] || next}'`,
              {
                stepIndex: next,
                stepId: stepIds[next] || undefined,
                params: { step: stepIds[next] || String(next) },
              },
            ),
          )
        }
      } else if (colors[next] === 0) {
        visit(next)
      }
    }
    colors[node] = 2
  }
  for (let i = 0; i < stepCount; i += 1) {
    if (colors[i] === 0) visit(i)
  }

  // Reachability from first step
  const visited = new Array<boolean>(stepCount).fill(false)
  const queue: number[] = [0]
  visited[0] = true
  while (queue.length > 0) {
    const current = queue.shift() as number
    for (const next of graph[current]) {
      if (next >= 0 && next < stepCount && !visited[next]) {
        visited[next] = true
        queue.push(next)
      }
    }
  }
  for (let i = 0; i < stepCount; i += 1) {
    if (!visited[i]) {
      issues.push(
        issue(
          `steps[${i}]`,
          'UNREACHABLE_STEP',
          `Step '${stepIds[i] || `index ${i}`}' is unreachable from the first step`,
          {
            stepIndex: i,
            stepId: stepIds[i] || undefined,
            params: { step: stepIds[i] || `index ${i}` },
          },
        ),
      )
    }
  }

  return issues
}
