import NativeSelect from '@/components/ui/NativeSelect'
import { useCallback, useEffect, useMemo, useRef, useState, type MouseEvent as ReactMouseEvent } from 'react'
import { useTranslation } from 'react-i18next'
import { useNavigate, useSearchParams } from 'react-router-dom'
import { useMutation, useQuery, useQueryClient } from '@tanstack/react-query'
import {
  ReactFlow,
  Background,
  Controls,
  MiniMap,
  Panel,
  useNodesState,
  useEdgesState,
  type Edge,
  type EdgeChange,
  type Node,
  type NodeChange,
  type ReactFlowInstance,
} from '@xyflow/react'
import '@xyflow/react/dist/style.css'
import {
  ArrowLeft,
  Save,
  FilePlus,
  CheckCircle,
  AlertTriangle,
  PlayCircle,
  Zap,
  Clock,
  GitBranch,
  Download,
  Upload,
  Trash2,
  ChevronLeft,
  ChevronRight,
  ChevronDown,
  MoreHorizontal,
  SlidersHorizontal,
  ShieldCheck,
  Send,
  Rocket,
  RotateCcw,
  X,
  Info,
} from 'lucide-react'
import type {
  SagaDefinition,
  SagaDefinitionVersionRow,
  SagaDryRunResult,
  SagaFlowNode,
  SagaStep,
  SagaValidationIssue,
} from '@/types/saga'
import { SAGA_SERVICES } from '@/types/saga'
import {
  SAGA_END_NODE_ID,
  SAGA_START_NODE_ID,
  createDefaultSagaDefinition,
  definitionToFlow,
  parseSagaYaml,
  stringifySagaYaml,
  validateSagaDefinition,
} from '@/utils/sagaYaml'
import { sagaApi, serviceRegistryApi } from '@/services/api'
import { usePermission } from '@/hooks/usePermission'
import { useToast } from '@/contexts/ToastContext'
import { formatDateTime } from '@/utils/format'
import { nodeTypes } from '@/components/saga-designer/SagaNodes'
import SagaPropertyPanel, { type SagaGovernanceSummary } from '@/components/saga-designer/SagaPropertyPanel'
import SagaYamlPanel from '@/components/saga-designer/SagaYamlPanel'
import SagaVersionHistory from '@/components/saga-designer/SagaVersionHistory'
import {
  SagaApproveDialog,
  SagaDeactivateDialog,
  SagaDryRunDialog,
  SagaRollbackDialog,
} from '@/components/saga-designer/SagaGovernanceDialogs'
import {
  extractBackendValidationErrors,
  formatSagaError,
  formatSagaIssue,
  sagaStatusLabel,
  sagaStatusTone,
} from '@/components/saga-designer/sagaMeta'
import Button from '@/components/ui/Button'
import Badge from '@/components/ui/Badge'
import StatusBadge from '@/components/ui/StatusBadge'
import IconButton from '@/components/ui/IconButton'
import ConfirmDialog from '@/components/ui/ConfirmDialog'
import Dialog from '@/components/ui/Dialog'
import PageState from '@/components/PageState'
import { useRegisterPageTitle } from '@/contexts/PageTitleContext'
import { useDirtyHistoryGuard } from '@/hooks/useDirtyHistoryGuard'

const INITIAL_DEFINITION = createDefaultSagaDefinition()
const INITIAL_YAML = stringifySagaYaml(INITIAL_DEFINITION)
const INITIAL_ISSUES = validateSagaDefinition(INITIAL_DEFINITION)

function buildFlow(def: SagaDefinition, issues: SagaValidationIssue[]): { nodes: Node[]; edges: Edge[] } {
  const flow = definitionToFlow(def)
  const nodes = flow.nodes.map((node: SagaFlowNode) => {
    if (node.data.pseudo) return node
    const index = node.data.index ?? -1
    const count = issues.filter((item) => item.stepIndex === index).length
    if (count === 0) return node
    return { ...node, data: { ...node.data, issueCount: count } }
  })
  return {
    nodes: nodes as unknown as Node[],
    edges: flow.edges as unknown as Edge[],
  }
}

const INITIAL_FLOW = buildFlow(INITIAL_DEFINITION, INITIAL_ISSUES)

interface ConfirmState {
  title: string
  message: string
  confirmLabel?: string
  danger?: boolean
  onConfirm: () => void
}

interface ValidationResultView {
  valid: boolean
  preview: boolean
  message?: string
  errors: Array<{ field?: string; message: string }>
}

function readDefinitionOptions(data: unknown): Array<{ sagaType: string; sagaName?: string; status?: string }> {
  const record = data && typeof data === 'object' ? (data as { data?: unknown }) : null
  const rows = Array.isArray(record?.data) ? record.data : Array.isArray(data) ? data : []
  const result: Array<{ sagaType: string; sagaName?: string; status?: string }> = []
  rows.forEach((row: unknown) => {
    if (!row || typeof row !== 'object') return
    const item = row as { sagaType?: unknown; sagaName?: unknown; status?: unknown }
    if (typeof item.sagaType === 'string' && item.sagaType) {
      result.push({
        sagaType: item.sagaType,
        sagaName: typeof item.sagaName === 'string' ? item.sagaName : undefined,
        status: typeof item.status === 'string' ? item.status : undefined,
      })
    }
  })
  return result
}

function mergeVersionResult(
  prev: SagaDefinitionVersionRow | null,
  result: Record<string, unknown> | null | undefined,
  fallback: { sagaType: string; yaml?: string },
): SagaDefinitionVersionRow {
  const merged: SagaDefinitionVersionRow = {
    ...(prev || {}),
    sagaType: prev?.sagaType || fallback.sagaType,
    version: typeof prev?.version === 'number' ? prev.version : 0,
    status: prev?.status || 'DRAFT',
  }
  const record = result && typeof result === 'object' ? result : {}
  Object.assign(merged, record as Partial<SagaDefinitionVersionRow>)
  merged.sagaType = typeof record.sagaType === 'string' ? record.sagaType : fallback.sagaType || merged.sagaType
  if (typeof record.version === 'number') {
    merged.version = record.version
    merged.latestVersion = record.version
  } else if (merged.latestVersion == null && typeof merged.version === 'number') {
    merged.latestVersion = merged.version
  }
  if (typeof record.yamlContent === 'string') merged.yamlContent = record.yamlContent
  else if (fallback.yaml && !merged.yamlContent) merged.yamlContent = fallback.yaml
  if (typeof record.activeVersion === 'number') merged.activeVersion = record.activeVersion
  if (typeof record.runtimeSource === 'string') merged.runtimeSource = record.runtimeSource
  return merged
}

function uniqueStepId(steps: SagaStep[]): string {
  const used = new Set(steps.map((step) => step.id))
  let index = steps.length + 1
  while (used.has(`step-${index}`)) index += 1
  return `step-${index}`
}

function uniqueStepName(base: string, steps: SagaStep[]): string {
  const used = new Set(steps.map((step) => step.name))
  if (!used.has(base)) return base
  let index = 2
  while (used.has(`${base}-${index}`)) index += 1
  return `${base}-${index}`
}

export default function SagaDesignerPage() {
  const { t } = useTranslation()
  useRegisterPageTitle(t('sd.title'))
  const navigate = useNavigate()
  const qc = useQueryClient()
  const { showToast } = useToast()
  const canEdit = usePermission('sc:saga:edit')
  const canApprovePermission = usePermission('sc:saga:approve')
  const canActivatePermission = usePermission('sc:saga:activate')
  const readOnly = !canEdit
  const [searchParams, setSearchParams] = useSearchParams()
  const routeType = (searchParams.get('type') || '').trim()

  // ---- core editor state ----
  const [definition, setDefinition] = useState<SagaDefinition>(INITIAL_DEFINITION)
  const [yamlText, setYamlText] = useState<string>(INITIAL_YAML)
  const [yamlError, setYamlError] = useState<string | null>(null)
  const [issues, setIssues] = useState<SagaValidationIssue[]>(INITIAL_ISSUES)
  const [baselineYaml, setBaselineYaml] = useState<string>(INITIAL_YAML)
  const [serverDetail, setServerDetail] = useState<SagaDefinitionVersionRow | null>(null)
  const [loadedRouteType, setLoadedRouteType] = useState<string | null>(() => (routeType ? null : ''))
  const [selectedStepId, setSelectedStepId] = useState<string | null>(null)
  const [rightPanelMode, setRightPanelMode] = useState<'properties' | 'yaml' | 'versions'>('properties')
  const [rightPanelCollapsed, setRightPanelCollapsed] = useState(false)
  const [panelOpen, setPanelOpen] = useState(false)
  const [isDraggingFromPalette, setIsDraggingFromPalette] = useState(false)
  const [canvasKey, setCanvasKey] = useState(0)
  const [actionError, setActionError] = useState<string | null>(null)
  const [validationResult, setValidationResult] = useState<ValidationResultView | null>(null)

  // ---- dialogs / confirmations ----
  const [confirmState, setConfirmState] = useState<ConfirmState | null>(null)
  const [approveOpen, setApproveOpen] = useState(false)
  const [dryRunOpen, setDryRunOpen] = useState(false)
  const [rollbackOpen, setRollbackOpen] = useState(false)
  const [deactivateOpen, setDeactivateOpen] = useState(false)
  const [lifecycleDialog, setLifecycleDialog] = useState<'prepare' | 'activate' | null>(null)
  const [lifecycleError, setLifecycleError] = useState<string | null>(null)
  const [prepareResult, setPrepareResult] = useState<SagaDryRunResult | null>(null)
  const [moreOpen, setMoreOpen] = useState(false)

  const flowWrapperRef = useRef<HTMLDivElement>(null)
  const rfInstanceRef = useRef<ReactFlowInstance | null>(null)
  const moreMenuRef = useRef<HTMLDivElement>(null)
  const fileInputRef = useRef<HTMLInputElement>(null)
  const dirtyRef = useRef(false)
  const bypassLeaveRef = useRef(false)

  // ---- react flow state ----
  const [nodes, setNodes, onNodesChange] = useNodesState<Node>(INITIAL_FLOW.nodes)
  const [edges, setEdges, onEdgesChange] = useEdgesState<Edge>(INITIAL_FLOW.edges)

  const dirty = yamlText !== baselineYaml
  dirtyRef.current = dirty
  useDirtyHistoryGuard(dirty, (target) => {
    bypassLeaveRef.current = true
    navigate(target)
  })

  const lockedType = routeType || (serverDetail?.sagaType ? String(serverDetail.sagaType) : undefined)

  // ---- queries ----
  const detailQuery = useQuery({
    queryKey: ['saga-definition', routeType],
    queryFn: () => sagaApi.definitionDetail(routeType),
    enabled: Boolean(routeType),
    retry: (failureCount, error) => {
      const status = (error as { response?: { status?: number } })?.response?.status
      if (typeof status === 'number' && status >= 400 && status < 500) return false
      return failureCount < 1
    },
    refetchOnWindowFocus: false,
  })

  const definitionsOptionsQuery = useQuery({
    queryKey: ['saga-definitions-list', 'options'],
    queryFn: () => sagaApi.definitions({ page: 0, size: 200 }),
    retry: false,
  })

  const servicesQuery = useQuery({
    queryKey: ['saga-designer-services'],
    queryFn: () => serviceRegistryApi.getServicesMeta(),
    enabled: canEdit,
    retry: false,
    staleTime: 60_000,
  })

  const definitionOptions = useMemo(() => readDefinitionOptions(definitionsOptionsQuery.data), [definitionsOptionsQuery.data])

  const serviceOptions = useMemo(() => {
    const names: string[] = [...SAGA_SERVICES]
    const data = servicesQuery.data as { data?: unknown } | unknown[] | null | undefined
    const rows = Array.isArray(data) ? data : Array.isArray(data?.data) ? data.data : []
    rows.forEach((row: unknown) => {
      if (!row || typeof row !== 'object') return
      const item = row as { name?: unknown; serviceName?: unknown }
      const name =
        typeof item.name === 'string' ? item.name : typeof item.serviceName === 'string' ? item.serviceName : ''
      if (name && !names.includes(name)) names.push(name)
    })
    return names
  }, [servicesQuery.data])

  // ---- helpers applying editor state ----
  const applyNewDefinitionState = useCallback(() => {
    const def = createDefaultSagaDefinition()
    const yaml = stringifySagaYaml(def)
    const nextIssues = validateSagaDefinition(def)
    const flow = buildFlow(def, nextIssues)
    setDefinition(def)
    setYamlText(yaml)
    setYamlError(null)
    setIssues(nextIssues)
    setBaselineYaml(yaml)
    setServerDetail(null)
    setNodes(flow.nodes)
    setEdges(flow.edges)
    setSelectedStepId(null)
    setRightPanelMode('properties')
    setPanelOpen(false)
    setCanvasKey((key) => key + 1)
    setActionError(null)
    setValidationResult(null)
    setLoadedRouteType('')
  }, [setNodes, setEdges])

  const loadDetailIntoEditor = useCallback(
    (type: string, detail: Record<string, unknown>) => {
      const rawYaml =
        typeof detail.yamlContent === 'string' && detail.yamlContent.length > 0
          ? detail.yamlContent
          : typeof detail.activeYamlContent === 'string'
            ? detail.activeYamlContent
            : ''
      const parsed = parseSagaYaml(rawYaml)
      let resolved: SagaDefinition
      let parseError: string | null = null
      if (parsed.definition) {
        resolved = parsed.definition
      } else {
        parseError = parsed.error || 'Invalid YAML'
        resolved = {
          name: typeof detail.sagaName === 'string' ? detail.sagaName : type,
          type: typeof detail.sagaType === 'string' ? detail.sagaType : type,
          trigger: Array.isArray(detail.trigger)
            ? (detail.trigger as unknown[]).filter((item): item is string => typeof item === 'string')
            : [],
          key: typeof detail.keyField === 'string' ? detail.keyField : undefined,
          description: typeof detail.description === 'string' ? detail.description : '',
          version: typeof detail.metadataVersion === 'string' ? detail.metadataVersion : undefined,
          steps: [],
        }
      }
      const nextIssues = validateSagaDefinition(resolved, { expectedType: type })
      const flow = buildFlow(resolved, nextIssues)
      const server: SagaDefinitionVersionRow = {
        ...(detail as unknown as SagaDefinitionVersionRow),
        sagaType: typeof detail.sagaType === 'string' ? detail.sagaType : type,
        version:
          typeof detail.version === 'number'
            ? detail.version
            : typeof detail.latestVersion === 'number'
              ? detail.latestVersion
              : 0,
        status: typeof detail.status === 'string' ? detail.status : 'DRAFT',
      }
      setDefinition(resolved)
      setYamlText(rawYaml)
      setYamlError(parseError)
      setIssues(nextIssues)
      setBaselineYaml(rawYaml)
      setServerDetail(server)
      setNodes(flow.nodes)
      setEdges(flow.edges)
      setSelectedStepId(null)
      setRightPanelMode('properties')
      setPanelOpen(false)
      setCanvasKey((key) => key + 1)
      setActionError(null)
      setValidationResult(null)
      setLoadedRouteType(type)
    },
    [setNodes, setEdges],
  )

  const syncFromDefinition = useCallback(
    (nextDef: SagaDefinition, options?: { yaml?: string }) => {
      const nextIssues = validateSagaDefinition(nextDef, { expectedType: lockedType })
      const nextYaml = options?.yaml ?? stringifySagaYaml(nextDef)
      const flow = buildFlow(nextDef, nextIssues)
      setDefinition(nextDef)
      setIssues(nextIssues)
      setYamlText(nextYaml)
      setYamlError(null)
      setNodes(flow.nodes)
      setEdges(flow.edges)
    },
    [lockedType, setNodes, setEdges],
  )

  const applyServerYaml = useCallback(
    (yaml: string, expectedType: string) => {
      const parsed = parseSagaYaml(yaml)
      if (parsed.definition) {
        const nextIssues = validateSagaDefinition(parsed.definition, { expectedType })
        const flow = buildFlow(parsed.definition, nextIssues)
        setDefinition(parsed.definition)
        setIssues(nextIssues)
        setYamlText(yaml)
        setYamlError(null)
        setBaselineYaml(yaml)
        setNodes(flow.nodes)
        setEdges(flow.edges)
        setSelectedStepId(null)
        setCanvasKey((key) => key + 1)
      } else {
        setYamlText(yaml)
        setYamlError(parsed.error || 'Invalid YAML')
        setBaselineYaml(yaml)
      }
    },
    [setNodes, setEdges],
  )

  // ---- initial load / route sync ----
  useEffect(() => {
    if (!routeType) {
      if (loadedRouteType !== '') applyNewDefinitionState()
      return
    }
    if (loadedRouteType === routeType) return
    if (serverDetail && serverDetail.sagaType === routeType) {
      setLoadedRouteType(routeType)
      return
    }
    if (detailQuery.data) {
      loadDetailIntoEditor(routeType, detailQuery.data as Record<string, unknown>)
    }
  }, [routeType, loadedRouteType, detailQuery.data, serverDetail, applyNewDefinitionState, loadDetailIntoEditor])

  // ---- yaml <-> definition sync ----
  const handleYamlChange = useCallback(
    (text: string) => {
      if (readOnly) return
      setYamlText(text)
      const parsed = parseSagaYaml(text)
      if (parsed.error || !parsed.definition) {
        setYamlError(parsed.error || 'Invalid YAML')
        return
      }
      setYamlError(null)
      const nextDef = parsed.definition
      const nextIssues = validateSagaDefinition(nextDef, { expectedType: lockedType })
      const flow = buildFlow(nextDef, nextIssues)
      setDefinition(nextDef)
      setIssues(nextIssues)
      setNodes(flow.nodes)
      setEdges(flow.edges)
    },
    [lockedType, readOnly, setNodes, setEdges],
  )

  // ---- node/edge interactions ----
  const deleteStepNow = useCallback(
    (stepId: string) => {
      const target = definition.steps.find((step) => step.id === stepId)
      if (!target) return
      if (target.type === 'start' || target.type === 'end') {
        showToast(t('sd.cannotDeleteFixedStep'), 'error')
        return
      }
      const nextDef = { ...definition, steps: definition.steps.filter((step) => step.id !== stepId) }
      setSelectedStepId((current) => (current === stepId ? null : current))
      syncFromDefinition(nextDef)
    },
    [definition, syncFromDefinition, showToast, t],
  )

  const requestDeleteStep = useCallback(
    (stepId: string) => {
      if (readOnly) return
      if (stepId === SAGA_START_NODE_ID || stepId === SAGA_END_NODE_ID) {
        showToast(t('sd.cannotDeleteFixedStep'), 'error')
        return
      }
      const target = definition.steps.find((step) => step.id === stepId)
      if (!target) return
      if (target.type === 'start' || target.type === 'end') {
        showToast(t('sd.cannotDeleteFixedStep'), 'error')
        return
      }
      setConfirmState({
        title: t('sd.confirmDeleteStep'),
        message: t('sd.confirmDeleteStepNamed', {
          name: target.name || target.id,
          defaultValue: 'Remove step "{{name}}" from this Saga flow?',
        }),
        danger: true,
        confirmLabel: t('common.delete'),
        onConfirm: () => deleteStepNow(stepId),
      })
    },
    [definition.steps, deleteStepNow, readOnly, showToast, t],
  )

  const handleNodesChange = useCallback(
    (changes: NodeChange<Node>[]) => {
      const allowed: NodeChange<Node>[] = []
      changes.forEach((change) => {
        if (change.type === 'remove') {
          if (change.id === SAGA_START_NODE_ID || change.id === SAGA_END_NODE_ID) return
          requestDeleteStep(change.id)
          return
        }
        if (change.type === 'position' && readOnly) return
        allowed.push(change)
      })
      if (allowed.length > 0) onNodesChange(allowed)
    },
    [onNodesChange, readOnly, requestDeleteStep],
  )

  const handleEdgesChange = useCallback(
    (changes: EdgeChange<Edge>[]) => {
      const allowed = changes.filter((change) => change.type === 'select')
      if (allowed.length > 0) onEdgesChange(allowed)
    },
    [onEdgesChange],
  )

  const handleNodeDragStop = useCallback(
    (_event: MouseEvent | TouchEvent, node: Node) => {
      if (readOnly) return
      if (node.id === SAGA_START_NODE_ID || node.id === SAGA_END_NODE_ID) return
      const nextSteps = definition.steps.map((step) =>
        step.id === node.id
          ? { ...step, position: { x: node.position.x, y: node.position.y } }
          : step,
      )
      const nextDef = { ...definition, steps: nextSteps }
      syncFromDefinition(nextDef)
    },
    [definition, readOnly, syncFromDefinition],
  )

  const handleNodeClick = useCallback((_event: ReactMouseEvent, node: Node) => {
    setSelectedStepId(node.id)
    setRightPanelMode('properties')
    setPanelOpen(true)
  }, [])

  const handlePaneClick = useCallback(() => {
    setSelectedStepId(null)
  }, [])

  // ---- palette add step (click + drag/drop) ----
  const addStep = useCallback(
    (stepType: 'sync' | 'async' | 'branch', position?: { x: number; y: number }) => {
      if (readOnly) return
      const id = uniqueStepId(definition.steps)
      const baseName = stepType === 'sync' ? 'sync-step' : stepType === 'async' ? 'async-step' : 'branch-step'
      const name = uniqueStepName(baseName, definition.steps)
      let resolvedPosition = position
      if (!resolvedPosition) {
        const businessNodes = nodes.filter(
          (node) => !node.data || !(node.data as { pseudo?: string }).pseudo,
        )
        const maxY = businessNodes.reduce((max, node) => Math.max(max, node.position.y), -Infinity)
        resolvedPosition = { x: 64, y: Number.isFinite(maxY) ? maxY + 180 : 192 }
      }
      const newStep: SagaStep = {
        id,
        name,
        type: stepType,
        position: resolvedPosition,
        ...(stepType === 'branch' ? { onResult: { PASS: 'next' } } : {}),
      }
      const nextDef = { ...definition, steps: [...definition.steps, newStep] }
      syncFromDefinition(nextDef)
      setSelectedStepId(id)
      setRightPanelMode('properties')
      setPanelOpen(true)
    },
    [definition, nodes, readOnly, syncFromDefinition],
  )

  const onDragStart = (event: React.DragEvent, stepType: string) => {
    if (readOnly) return
    event.dataTransfer.setData('application/saga-step-type', stepType)
    event.dataTransfer.effectAllowed = 'move'
    setIsDraggingFromPalette(true)
  }

  const onDragEnd = () => {
    setIsDraggingFromPalette(false)
  }

  const onDragOver = (event: React.DragEvent) => {
    if (readOnly) return
    event.preventDefault()
    event.dataTransfer.dropEffect = 'move'
  }

  const onDrop = (event: React.DragEvent) => {
    event.preventDefault()
    setIsDraggingFromPalette(false)
    if (readOnly) return
    const stepType = event.dataTransfer.getData('application/saga-step-type')
    if (stepType !== 'sync' && stepType !== 'async' && stepType !== 'branch') return
    let position: { x: number; y: number } | undefined
    const instance = rfInstanceRef.current
    if (instance && typeof instance.screenToFlowPosition === 'function') {
      const point = instance.screenToFlowPosition({ x: event.clientX, y: event.clientY })
      position = { x: point.x - 110, y: point.y - 20 }
    } else if (flowWrapperRef.current) {
      const rect = flowWrapperRef.current.getBoundingClientRect()
      position = { x: event.clientX - rect.left, y: event.clientY - rect.top }
    }
    addStep(stepType, position)
  }

  // ---- step/definition property edits ----
  const handleChangeStep = useCallback(
    (updatedStep: SagaStep) => {
      if (readOnly) return
      const nextSteps = definition.steps.map((step) =>
        step.id === updatedStep.id
          ? { ...updatedStep, position: updatedStep.position ?? step.position }
          : step,
      )
      syncFromDefinition({ ...definition, steps: nextSteps })
    },
    [definition, readOnly, syncFromDefinition],
  )

  const handleChangeDefinition = useCallback(
    (nextDef: SagaDefinition) => {
      if (readOnly) return
      syncFromDefinition(nextDef)
    },
    [readOnly, syncFromDefinition],
  )

  const handleSelectStep = useCallback((stepId: string) => {
    setSelectedStepId(stepId)
    setRightPanelMode('properties')
    setPanelOpen(true)
  }, [])

  const selectedStep = useMemo<SagaStep | null>(() => {
    if (!selectedStepId) return null
    if (selectedStepId === SAGA_START_NODE_ID) {
      return { id: SAGA_START_NODE_ID, name: 'Start', type: 'start', description: 'Saga entry point' }
    }
    if (selectedStepId === SAGA_END_NODE_ID) {
      return { id: SAGA_END_NODE_ID, name: 'End', type: 'end', description: 'Saga completion' }
    }
    return definition.steps.find((step) => step.id === selectedStepId) || null
  }, [definition.steps, selectedStepId])

  // ---- unsaved change guards ----
  const guardDiscard = useCallback(
    (action: () => void, confirmLabel?: string) => {
      if (!dirty) {
        action()
        return
      }
      setConfirmState({
        title: t('sd.confirmDiscardTitle', { defaultValue: 'Discard unsaved changes?' }),
        message: t('sd.confirmDiscardDesc', {
          defaultValue: 'Your edited Saga definition has unsaved changes. Discard them and continue?',
        }),
        danger: true,
        confirmLabel: confirmLabel || t('sd.discardAndContinue', { defaultValue: 'Discard and continue' }),
        onConfirm: action,
      })
    },
    [dirty, t],
  )

  useEffect(() => {
    const handleBeforeUnload = (event: BeforeUnloadEvent) => {
      if (!dirtyRef.current || bypassLeaveRef.current) return
      event.preventDefault()
      event.returnValue = ''
    }
    window.addEventListener('beforeunload', handleBeforeUnload)
    return () => window.removeEventListener('beforeunload', handleBeforeUnload)
  }, [])

  useEffect(() => {
    const handleAnchorClick = (event: MouseEvent) => {
      if (!dirtyRef.current || bypassLeaveRef.current) return
      if (event.defaultPrevented || event.button !== 0 || event.metaKey || event.ctrlKey || event.shiftKey || event.altKey) return
      const target = event.target as Element | null
      const anchor = target?.closest?.('a[href]') as HTMLAnchorElement | null
      if (!anchor) return
      const href = anchor.getAttribute('href')
      if (!href || href.startsWith('#') || anchor.target === '_blank' || anchor.hasAttribute('download')) return
      let url: URL
      try {
        url = new URL(anchor.href, window.location.href)
      } catch {
        return
      }
      if (url.origin !== window.location.origin) return
      if (url.pathname === window.location.pathname && url.search === window.location.search) return
      event.preventDefault()
      event.stopPropagation()
      setConfirmState({
        title: t('sd.confirmDiscardTitle', { defaultValue: 'Discard unsaved changes?' }),
        message: t('sd.confirmDiscardDesc', {
          defaultValue: 'Your edited Saga definition has unsaved changes. Discard them and continue?',
        }),
        danger: true,
        confirmLabel: t('sd.discardAndLeave', { defaultValue: 'Discard and leave' }),
        onConfirm: () => {
          bypassLeaveRef.current = true
          navigate(url.pathname + url.search + url.hash)
          window.setTimeout(() => {
            bypassLeaveRef.current = false
          }, 0)
        },
      })
    }
    document.addEventListener('click', handleAnchorClick, true)
    return () => document.removeEventListener('click', handleAnchorClick, true)
  }, [navigate, t])

  // ---- toolbar actions ----
  const handleNew = () => {
    if (readOnly) return
    guardDiscard(() => {
      setActionError(null)
      setMoreOpen(false)
      if (routeType) {
        setSearchParams({})
      } else {
        applyNewDefinitionState()
      }
    })
  }

  const handleLoadExisting = (type: string) => {
    if (!type || type === routeType) return
    guardDiscard(() => {
      setActionError(null)
      setMoreOpen(false)
      qc.removeQueries({ queryKey: ['saga-definition', type] })
      setSearchParams({ type })
    })
  }

  const handleBack = () => {
    guardDiscard(() => {
      navigate('/sc/saga-management')
    }, t('sd.discardAndLeave', { defaultValue: 'Discard and leave' }))
  }

  const handleSave = () => {
    if (readOnly || saveMut.isPending) return
    setActionError(null)
    setMoreOpen(false)
    if (yamlError) {
      const message = t('sd.yamlMustBeValid', {
        defaultValue: 'Fix the YAML syntax error before saving',
      })
      setActionError(message)
      showToast(message, 'error')
      setRightPanelMode('yaml')
      setPanelOpen(true)
      return
    }
    if (issues.length > 0) {
      setActionError(t('sd.fixErrorsBeforeSave'))
      showToast(t('sd.fixErrorsBeforeSave'), 'error')
      setValidationResult({
        valid: false,
        preview: true,
        errors: issues.map((issue) => ({ field: issue.field, message: formatSagaIssue(issue, t) })),
      })
      return
    }
    const type = (lockedType || definition.type).trim()
    if (!type) {
      setActionError(t('sd.validation.TYPE_REQUIRED', { defaultValue: 'Saga type is required' }))
      return
    }
    saveMut.mutate({ type, yaml: yamlText })
  }

  const invalidateSagaQueries = useCallback(
    (type: string) => {
      void qc.invalidateQueries({ queryKey: ['saga-definitions-list'] })
      void qc.invalidateQueries({ queryKey: ['saga-definition', type] })
      void qc.invalidateQueries({ queryKey: ['saga-definition-viewer', type] })
      void qc.invalidateQueries({ queryKey: ['saga-definition-versions', type] })
      void qc.invalidateQueries({ queryKey: ['saga-definition-impact', type] })
    },
    [qc],
  )

  const saveMut = useMutation({
    mutationFn: (payload: { type: string; yaml: string }) =>
      sagaApi.saveDefinition(payload.type, { yaml: payload.yaml }) as Promise<Record<string, unknown>>,
    onSuccess: (result, variables) => {
      const savedYaml = typeof result?.yamlContent === 'string' ? result.yamlContent : variables.yaml
      const savedType = typeof result?.sagaType === 'string' ? result.sagaType : variables.type
      const merged = mergeVersionResult(serverDetail, result, { sagaType: savedType, yaml: savedYaml })
      merged.status = typeof result?.status === 'string' ? result.status : 'DRAFT'
      merged.latestVersion = typeof result?.version === 'number' ? result.version : merged.version
      setServerDetail(merged)
      if (savedYaml !== yamlText) {
        applyServerYaml(savedYaml, savedType)
      } else {
        setBaselineYaml(savedYaml)
      }
      if (savedType !== routeType) {
        setSearchParams({ type: savedType }, { replace: true })
      }
      invalidateSagaQueries(savedType)
      setActionError(null)
      showToast(
        t('sd.saveDraftSuccess', {
          version: typeof result?.version === 'number' ? result.version : '',
          defaultValue: 'Draft saved; live runtime definition was not modified',
        }),
        'success',
      )
    },
    onError: (mutationError) => {
      const message = formatSagaError(mutationError, t, 'sd.saveFailed')
      setActionError(message)
      showToast(message, 'error')
    },
  })

  const discardDraftMut = useMutation({
    mutationFn: (payload: { type: string; version?: number; reason?: string }) =>
      sagaApi.discardDefinition(payload.type, { version: payload.version, reason: payload.reason }) as Promise<Record<string, unknown>>,
    onSuccess: (_result, variables) => {
      invalidateSagaQueries(variables.type)
      setActionError(null)
      showToast(t('sd.discardDraftSuccess', { defaultValue: 'Draft version discarded' }), 'success')
      navigate('/sc/saga-management')
    },
    onError: (mutationError) => {
      const message = formatSagaError(mutationError, t, 'sd.discardDraftFailed')
      setActionError(message)
      showToast(message, 'error')
    },
  })

  const validateMut = useMutation({
    mutationFn: (payload: { type: string; mode: 'saved' | 'preview'; version?: number; yaml?: string }) =>
      sagaApi.validateDefinition(
        payload.type,
        payload.mode === 'saved'
          ? { version: payload.version }
          : { yaml: payload.yaml },
      ) as Promise<Record<string, unknown>>,
    onSuccess: (result, variables) => {
      if (variables.mode === 'saved') {
        const merged = mergeVersionResult(serverDetail, { ...result, status: 'VALIDATED' }, { sagaType: variables.type })
        merged.status = 'VALIDATED'
        setServerDetail(merged)
        invalidateSagaQueries(variables.type)
        setValidationResult({
          valid: true,
          preview: false,
          message: t('sd.validationPersisted', {
            defaultValue: 'Saved draft version is now VALIDATED.',
          }),
          errors: [],
        })
        showToast(t('sd.validationPassed'), 'success')
      } else {
        setValidationResult({
          valid: true,
          preview: true,
          message: t('sd.validationPreviewNote', {
            defaultValue: 'Preview validation passed. Save a draft, then validate the saved version to record VALIDATED status.',
          }),
          errors: [],
        })
        showToast(t('sd.validationPassed'), 'success')
      }
    },
    onError: (mutationError) => {
      const structured = extractBackendValidationErrors(mutationError)
      const base = formatSagaError(mutationError, t, 'sd.validationFailedShort')
      const errors = structured.length > 0
        ? structured
        : [{ message: base }]
      setValidationResult({
        valid: false,
        preview: true,
        message: structured.length > 0 ? base : undefined,
        errors,
      })
      showToast(t('sd.validationFailed', { count: errors.length }), 'error')
    },
  })

  const handleValidate = () => {
    if (readOnly || validateMut.isPending) return
    setActionError(null)
    setMoreOpen(false)
    if (yamlError) {
      setValidationResult({
        valid: false,
        preview: true,
        errors: [{ message: yamlError }],
      })
      return
    }
    if (issues.length > 0) {
      const errors = issues.map((issue) => ({
        field: issue.field,
        message: formatSagaIssue(issue, t),
      }))
      setValidationResult({ valid: false, preview: true, errors })
      showToast(t('sd.validationFailed', { count: errors.length }), 'error')
      return
    }
    const type = (lockedType || definition.type).trim()
    if (!type) {
      setActionError(t('sd.validation.TYPE_REQUIRED', { defaultValue: 'Saga type is required' }))
      return
    }
    const canPersist = Boolean(
      serverDetail && !dirty && lockedType && String(serverDetail.status || '').toUpperCase() === 'DRAFT',
    )
    validateMut.mutate({
      type,
      mode: canPersist ? 'saved' : 'preview',
      version: serverDetail?.version,
      yaml: yamlText,
    })
  }

  const prepareMut = useMutation({
    mutationFn: (type: string) =>
      sagaApi.prepareDefinition(type, {
        version: serverDetail?.version ?? undefined,
        payload: {},
      }) as Promise<Record<string, unknown>>,
    onSuccess: (result, type) => {
      const merged = mergeVersionResult(
        serverDetail,
        { ...result, status: typeof result?.status === 'string' ? result.status : 'PREPARED' },
        { sagaType: type },
      )
      if (!merged.status || merged.status === 'DRAFT') merged.status = 'PREPARED'
      setServerDetail(merged)
      setPrepareResult(result as SagaDryRunResult)
      setLifecycleError(null)
      invalidateSagaQueries(type)
      showToast(
        t('sd.prepareSuccess', { defaultValue: 'Version prepared; review dry-run evidence before activation' }),
        'success',
      )
    },
    onError: (mutationError) => setLifecycleError(formatSagaError(mutationError, t, 'sd.prepareFailed')),
  })

  const activateMut = useMutation({
    mutationFn: (type: string) =>
      sagaApi.activateDefinition(type, { version: serverDetail?.version ?? undefined }) as Promise<Record<string, unknown>>,
    onSuccess: (result, type) => {
      const returnedYaml = typeof result?.yamlContent === 'string' ? result.yamlContent : undefined
      const merged = mergeVersionResult(serverDetail, result, { sagaType: type, yaml: returnedYaml })
      merged.status = 'ACTIVE'
      merged.active = true
      merged.activeVersion =
        typeof result?.activeVersion === 'number'
          ? result.activeVersion
          : typeof merged.version === 'number'
            ? merged.version
            : serverDetail?.activeVersion ?? null
      merged.runtimeSource =
        typeof result?.runtimeSource === 'string' ? result.runtimeSource : 'DATABASE_ACTIVE_VERSION'
      if (returnedYaml) {
        merged.yamlContent = returnedYaml
        merged.activeYamlContent = returnedYaml
      }
      setServerDetail(merged)
      const applyYaml = returnedYaml || (typeof merged.yamlContent === 'string' ? merged.yamlContent : undefined)
      if (applyYaml && applyYaml !== yamlText) {
        applyServerYaml(applyYaml, type)
      } else if (applyYaml) {
        setBaselineYaml(applyYaml)
      }
      invalidateSagaQueries(type)
      setLifecycleDialog(null)
      setPrepareResult(null)
      setLifecycleError(null)
      showToast(
        t('sd.activateSuccess', {
          version: typeof result?.version === 'number' ? result.version : '',
          defaultValue: 'Saga definition activated; new instances use this version',
        }),
        'success',
      )
    },
    onError: (mutationError) => setLifecycleError(formatSagaError(mutationError, t, 'sd.activateFailed')),
  })

  const handleDiscardDraft = () => {
    if (!canEdit || !isPersisted || !lockedType || dirty) return
    guardDiscard(() => {
      setConfirmState({
        title: t('sd.discardDraftTitle', { defaultValue: 'Discard draft version?' }),
        message: t('sd.discardDraftDesc', {
          version: serverDetail?.version ?? '',
          defaultValue: 'Archive draft version v{{version}}? This keeps history but removes it from the active draft set.',
        }),
        danger: true,
        confirmLabel: t('sd.discardDraftAction', { defaultValue: 'Discard draft' }),
        onConfirm: () => {
          discardDraftMut.mutate({
            type: lockedType,
            version: typeof serverDetail?.version === 'number' ? serverDetail.version : undefined,
            reason: 'Discarded in Saga designer',
          })
        },
      })
    })
  }

  const handleDryRun = () => {
    if (readOnly) return
    setMoreOpen(false)
    if (!serverDetail || !lockedType) {
      setActionError(t('sd.saveDraftBeforeAction', { defaultValue: 'Save a draft first, then run this action on the saved version.' }))
      showToast(t('sd.saveDraftBeforeAction', { defaultValue: 'Save a draft first, then run this action on the saved version.' }), 'error')
      return
    }
    if (dirty) {
      setActionError(t('sd.saveDraftBeforeAction', { defaultValue: 'Save a draft first, then run this action on the saved version.' }))
      showToast(t('sd.saveDraftBeforeAction', { defaultValue: 'Save a draft first, then run this action on the saved version.' }), 'error')
      return
    }
    setDryRunOpen(true)
  }

  const openLifecycle = (action: 'prepare' | 'activate') => {
    setMoreOpen(false)
    setLifecycleError(null)
    setPrepareResult(null)
    setLifecycleDialog(action)
  }

  const closeLifecycle = () => {
    if (prepareMut.isPending || activateMut.isPending) return
    setLifecycleDialog(null)
    setLifecycleError(null)
    setPrepareResult(null)
  }

  const handleExport = () => {
    const blob = new Blob([yamlText], { type: 'text/yaml' })
    const url = URL.createObjectURL(blob)
    const anchor = document.createElement('a')
    anchor.href = url
    anchor.download = `${definition.type || 'saga'}.yaml`
    anchor.click()
    URL.revokeObjectURL(url)
    showToast(t('sd.exportSuccess'), 'success')
  }

  const handleImportFile = (file: File) => {
    if (readOnly) return
    const reader = new FileReader()
    reader.onload = () => {
      const text = typeof reader.result === 'string' ? reader.result : ''
      const parsed = parseSagaYaml(text)
      if (parsed.error || !parsed.definition) {
        const message = parsed.error || t('sd.importInvalidYaml', { defaultValue: 'Invalid YAML file' })
        setValidationResult({ valid: false, preview: true, errors: [{ message }] })
        showToast(
          t('sd.importFailed', { message, defaultValue: 'Import failed: {{message}}' }),
          'error',
        )
        return
      }
      const importedDef = parsed.definition
      const importedIssues = validateSagaDefinition(importedDef, { expectedType: lockedType })
      if (importedIssues.length > 0) {
        const errors = importedIssues.map((issue) => ({
          field: issue.field,
          message: formatSagaIssue(issue, t),
        }))
        setValidationResult({ valid: false, preview: true, errors })
        showToast(
          t('sd.importFailed', {
            message: t('sd.validationFailed', { count: errors.length }),
            defaultValue: 'Import failed: {{message}}',
          }),
          'error',
        )
        return
      }
      const applyImport = () => {
        const flow = buildFlow(importedDef, importedIssues)
        setDefinition(importedDef)
        setYamlText(text)
        setYamlError(null)
        setIssues(importedIssues)
        setNodes(flow.nodes)
        setEdges(flow.edges)
        setSelectedStepId(null)
        setCanvasKey((key) => key + 1)
        setActionError(null)
        showToast(t('sd.importSuccess'), 'success')
      }
      if (dirty) {
        setConfirmState({
          title: t('sd.confirmImportTitle', { defaultValue: 'Replace current definition with imported YAML?' }),
          message: t('sd.confirmDiscardDesc', {
            defaultValue: 'Your edited Saga definition has unsaved changes. Discard them and continue?',
          }),
          danger: true,
          confirmLabel: t('sd.importReplace', { defaultValue: 'Discard and import' }),
          onConfirm: applyImport,
        })
      } else {
        applyImport()
      }
    }
    reader.onerror = () => {
      showToast(t('sd.importReadFailed', { defaultValue: 'Failed to read the selected YAML file' }), 'error')
    }
    reader.readAsText(file)
  }

  const handleLoadActiveBaseline = () => {
    const activeYaml = serverDetail?.activeYamlContent
    if (!activeYaml || readOnly) return
    const expected = lockedType || definition.type
    const apply = () => {
      const parsed = parseSagaYaml(activeYaml)
      if (parsed.error || !parsed.definition) {
        showToast(parsed.error || 'Invalid YAML', 'error')
        return
      }
      const nextIssues = validateSagaDefinition(parsed.definition, { expectedType: expected })
      const flow = buildFlow(parsed.definition, nextIssues)
      setDefinition(parsed.definition)
      setYamlText(activeYaml)
      setYamlError(null)
      setIssues(nextIssues)
      setNodes(flow.nodes)
      setEdges(flow.edges)
      setSelectedStepId(null)
      setCanvasKey((key) => key + 1)
      setActionError(null)
    }
    guardDiscard(apply, t('sd.loadActiveBaselineConfirm', { defaultValue: 'Discard changes and load active baseline' }))
  }

  const handleLifecycleConfirm = () => {
    const type = (lockedType || definition.type).trim()
    if (!type) return
    setLifecycleError(null)
    if (lifecycleDialog === 'prepare') prepareMut.mutate(type)
    if (lifecycleDialog === 'activate') activateMut.mutate(type)
  }

  const handleApproved = (result: Record<string, unknown>) => {
    const type = lockedType || definition.type
    const merged = mergeVersionResult(
      serverDetail,
      { ...result, status: typeof result?.status === 'string' ? result.status : 'APPROVED' },
      { sagaType: type },
    )
    merged.status = typeof result?.status === 'string' ? result.status : 'APPROVED'
    setServerDetail(merged)
    setApproveOpen(false)
    invalidateSagaQueries(type)
  }

  const handleRolledBack = (result: Record<string, unknown>) => {
    const type = lockedType || definition.type
    const returnedYaml = typeof result?.yamlContent === 'string' ? result.yamlContent : undefined
    const merged = mergeVersionResult(serverDetail, result, { sagaType: type, yaml: returnedYaml })
    merged.status = 'ACTIVE'
    merged.active = true
    merged.activeVersion =
      typeof result?.activeVersion === 'number'
        ? result.activeVersion
        : typeof merged.version === 'number'
          ? merged.version
          : serverDetail?.activeVersion ?? null
    merged.runtimeSource = typeof result?.runtimeSource === 'string' ? result.runtimeSource : 'DATABASE_ACTIVE_VERSION'
    if (returnedYaml) {
      merged.yamlContent = returnedYaml
      merged.activeYamlContent = returnedYaml
    }
    setServerDetail(merged)
    const yamlToLoad = returnedYaml || (typeof merged.yamlContent === 'string' ? merged.yamlContent : undefined)
    if (yamlToLoad) {
      applyServerYaml(yamlToLoad, type)
    }
    setRollbackOpen(false)
    invalidateSagaQueries(type)
  }

  const handleDeactivated = () => {
    setDeactivateOpen(false)
    const type = (lockedType || definition.type).trim()
    if (!type) return
    void (async () => {
      try {
        const fresh = (await qc.fetchQuery({
          queryKey: ['saga-definition', type],
          queryFn: () => sagaApi.definitionDetail(type),
        })) as Record<string, unknown>
        if (routeType !== type) {
          setSearchParams({ type }, { replace: true })
          setServerDetail((prev) => (prev ? { ...prev, sagaType: type } : prev))
          return
        }
        loadDetailIntoEditor(type, fresh)
      } catch (error) {
        const message = formatSagaError(error, t, 'sd.reloadAfterDeactivateFailed')
        setActionError(message)
        showToast(message, 'error')
      }
    })()
  }

  // ---- modal interactions outside click / escape ----
  useEffect(() => {
    if (!moreOpen) return
    const onPointerDown = (event: MouseEvent) => {
      const target = event.target
      if (moreMenuRef.current && target instanceof globalThis.Node && !moreMenuRef.current.contains(target)) {
        setMoreOpen(false)
      }
    }
    const onKeyDown = (event: KeyboardEvent) => {
      if (event.key === 'Escape') setMoreOpen(false)
    }
    document.addEventListener('mousedown', onPointerDown)
    document.addEventListener('keydown', onKeyDown)
    return () => {
      document.removeEventListener('mousedown', onPointerDown)
      document.removeEventListener('keydown', onKeyDown)
    }
  }, [moreOpen])

  useEffect(() => {
    if (!panelOpen) return
    const onKeyDown = (event: KeyboardEvent) => {
      if (event.key === 'Escape') setPanelOpen(false)
    }
    document.addEventListener('keydown', onKeyDown)
    return () => document.removeEventListener('keydown', onKeyDown)
  }, [panelOpen])

  // ---- derived values ----
  const lifecycleStatus = serverDetail?.status ? String(serverDetail.status).toUpperCase() : null
  const versionNumber =
    typeof serverDetail?.version === 'number'
      ? serverDetail.version
      : typeof serverDetail?.latestVersion === 'number'
        ? serverDetail.latestVersion
        : null
  const activeVersion =
    typeof serverDetail?.activeVersion === 'number' ? serverDetail.activeVersion : null
  const issueCount = issues.length + (yamlError ? 1 : 0)
  const hasBlockingErrors = issueCount > 0
  const isPersisted = Boolean(serverDetail && lockedType)
  const canSave =
    canEdit &&
    !saveMut.isPending &&
    !yamlError &&
    issues.length === 0 &&
    (dirty || !serverDetail) &&
    definition.type.trim().length > 0
  const canApprove = canApprovePermission && isPersisted && lifecycleStatus === 'VALIDATED'
  const canPrepare = canEdit && isPersisted && (lifecycleStatus === 'APPROVED' || lifecycleStatus === 'PREPARED')
  const canActivate = canActivatePermission && isPersisted && lifecycleStatus === 'PREPARED'
  const canRollback = canActivatePermission && Boolean(serverDetail) && activeVersion != null
  const canDiscardDraft = canEdit && isPersisted && (lifecycleStatus === 'DRAFT' || lifecycleStatus === 'VALIDATED')
  const lifecycleFlow = ['DRAFT', 'VALIDATED', 'APPROVED', 'PREPARED', 'ACTIVE']
  const lifecycleRank: Record<string, number> = { DRAFT: 0, VALIDATED: 1, APPROVED: 2, PREPARED: 3, ACTIVE: 4 }
  const dirtyHint = t('sd.saveDraftBeforeAction', {
    defaultValue: 'Save a draft first, then run this action on the saved version.',
  })

  const governanceSummary: SagaGovernanceSummary = {
    version: versionNumber,
    status: lifecycleStatus,
    activeVersion,
    latestVersion: typeof serverDetail?.latestVersion === 'number' ? serverDetail.latestVersion : versionNumber,
    runtimeSource: serverDetail?.runtimeSource || null,
    createdBy: serverDetail?.createdBy || null,
    updatedBy: serverDetail?.updatedBy || null,
    updatedAt: serverDetail?.updatedAt ? formatDateTime(serverDetail.updatedAt) : null,
    activeYamlAvailable: Boolean(serverDetail?.activeYamlContent),
    onLoadActiveBaseline: handleLoadActiveBaseline,
  }

  // ---- loading / error states for route type ----
  const editorPending = loadedRouteType !== routeType
  if (editorPending) {
    const error = detailQuery.error
    const status = (error as { response?: { status?: number } } | null)?.response?.status
    return (
      <div className="min-w-0">
        <div className="bg-surface-card rounded-md border border-surface-border shadow-xs p-4">
          <div className="mb-3">
            <Button size="sm" variant="ghost" onClick={handleBack}>
              <ArrowLeft className="w-4 h-4" aria-hidden="true" />
              {t('sd.backToManagement', { defaultValue: 'Back to Saga management' })}
            </Button>
          </div>
          {routeType && detailQuery.isError ? (
            <PageState
              state={status === 403 ? 'forbidden' : 'error'}
              title={
                status === 404
                  ? t('sd.notFoundTitle', { defaultValue: 'Saga definition not found' })
                  : t('sd.loadDetailFailed', { defaultValue: 'Failed to load Saga definition' })
              }
              description={
                status === 404
                  ? t('sd.notFoundDesc', {
                      type: routeType,
                      defaultValue: 'No Saga definition exists for type "{{type}}". It may have been removed or the link is invalid.',
                    })
                  : formatSagaError(error, t, 'sd.loadFailed')
              }
              onRetry={() => void detailQuery.refetch()}
            />
          ) : (
            <PageState state="loading" title={t('common.loadingTitle')} description={t('common.loadingDesc')} />
          )}
        </div>
      </div>
    )
  }

  const selectedPanelIssues = yamlError ? [] : issues

  const panelTabs = (
    <div className="flex border-b border-surface-border shrink-0" role="tablist" aria-label={t('sd.panelTitle', { defaultValue: 'Saga inspector' })}>
      {[
        { key: 'properties' as const, label: t('sd.properties') },
        { key: 'yaml' as const, label: t('sd.yaml') },
        { key: 'versions' as const, label: t('sd.versions', { defaultValue: 'Versions' }) },
      ].map((tab) => (
        <button
          key={tab.key}
          type="button"
          role="tab"
          aria-selected={rightPanelMode === tab.key}
          onClick={() => setRightPanelMode(tab.key)}
          className={`flex-1 min-h-[40px] px-2 py-2 text-xs font-medium transition-colors focus:outline-none focus-visible:ring-2 focus-visible:ring-inset focus-visible:ring-status-info/50 ${
            rightPanelMode === tab.key
              ? 'text-status-info border-b-2 border-primary-500'
              : 'text-surface-secondary hover:text-surface-ink'
          }`}
        >
          {tab.label}
        </button>
      ))}
    </div>
  )

  const panelBody = (
    <div className="flex-1 min-h-0 overflow-hidden" role="tabpanel">
      {rightPanelMode === 'properties' && (
        <SagaPropertyPanel
          step={selectedStep}
          definition={definition}
          governance={governanceSummary}
          onChangeStep={handleChangeStep}
          onChangeDefinition={handleChangeDefinition}
          onDeleteStep={requestDeleteStep}
          onSelectStep={handleSelectStep}
          issues={selectedPanelIssues}
          serviceOptions={serviceOptions}
          expectedType={lockedType}
          readOnly={readOnly}
        />
      )}
      {rightPanelMode === 'yaml' && (
        <SagaYamlPanel
          yamlText={yamlText}
          yamlError={yamlError}
          issues={selectedPanelIssues}
          onChangeYaml={handleYamlChange}
          readOnly={readOnly}
        />
      )}
      {rightPanelMode === 'versions' && (
        <div className="h-full overflow-y-auto p-3">
          <SagaVersionHistory
            sagaType={lockedType}
            activeVersion={activeVersion}
            selectedVersion={versionNumber}
          />
        </div>
      )}
    </div>
  )

  const renderLoadExisting = () =>
    definitionOptions.length > 0 ? (
      <NativeSelect
        aria-label={t('sd.loadExisting')}
        value={routeType}
        onChange={(event) => handleLoadExisting(event.target.value)}
        className="h-9 max-w-[180px] rounded-md border border-surface-border-strong bg-surface-card px-2 text-xs text-surface-ink focus:outline-none focus-visible:ring-2 focus-visible:ring-status-info/50"
      >
        <option value="" disabled>{t('sd.selectSaga')}</option>
        {definitionOptions.map((option) => (
          <option key={option.sagaType} value={option.sagaType}>
            {option.sagaName || option.sagaType}
          </option>
        ))}
      </NativeSelect>
    ) : null

  const secondaryActions = (
    <>
      {renderLoadExisting()}
      {canEdit && (
        <>
          <Button size="sm" variant="ghost" onClick={handleNew}>
            <FilePlus className="w-3.5 h-3.5" aria-hidden="true" />
            {t('sd.new')}
          </Button>
          <Button
            size="sm"
            variant="ghost"
            onClick={handleDryRun}
            disabled={!isPersisted || dirty}
            title={!isPersisted || dirty ? dirtyHint : undefined}
          >
            <PlayCircle className="w-3.5 h-3.5" aria-hidden="true" />
            {t('sd.dryRun', { defaultValue: 'Dry-run' })}
          </Button>
          {canApprove && (
            <Button
              size="sm"
              variant="ghost"
              onClick={() => {
                setMoreOpen(false)
                setApproveOpen(true)
              }}
              disabled={dirty}
              title={dirty ? dirtyHint : undefined}
            >
              <ShieldCheck className="w-3.5 h-3.5" aria-hidden="true" />
              {t('sd.approve', { defaultValue: 'Approve' })}
            </Button>
          )}
          {canPrepare && (
            <Button
              size="sm"
              variant="ghost"
              onClick={() => openLifecycle('prepare')}
              disabled={dirty}
              title={dirty ? dirtyHint : undefined}
            >
              <Send className="w-3.5 h-3.5" aria-hidden="true" />
              {t('sd.prepare', { defaultValue: 'Prepare' })}
            </Button>
          )}
          {canActivate && (
            <Button
              size="sm"
              variant="ghost"
              onClick={() => openLifecycle('activate')}
              disabled={dirty}
              title={dirty ? dirtyHint : undefined}
            >
              <Rocket className="w-3.5 h-3.5" aria-hidden="true" />
              {t('sd.activate', { defaultValue: 'Activate' })}
            </Button>
          )}
          {canRollback && (
            <Button
              size="sm"
              variant="ghost"
              onClick={() => {
                setMoreOpen(false)
                setRollbackOpen(true)
              }}
              disabled={dirty}
              title={dirty ? dirtyHint : undefined}
            >
              <RotateCcw className="w-3.5 h-3.5" aria-hidden="true" />
              {t('sd.rollback', { defaultValue: 'Rollback' })}
            </Button>
          )}
          {canDiscardDraft && (
            <Button
              size="sm"
              variant="ghost"
              className="text-status-error hover:text-status-error hover:bg-status-error-bg"
              onClick={handleDiscardDraft}
              disabled={dirty || discardDraftMut.isPending}
              title={dirty ? dirtyHint : t('sd.discardDraftTitle', { defaultValue: 'Discard draft version?' })}
            >
              <Trash2 className="w-3.5 h-3.5" aria-hidden="true" />
              {t('sd.discardDraftAction', { defaultValue: 'Discard draft' })}
            </Button>
          )}
        </>
      )}
      <Button size="sm" variant="ghost" onClick={handleExport}>
        <Download className="w-3.5 h-3.5" aria-hidden="true" />
        {t('sd.export')}
      </Button>
      {canEdit && (
        <>
          <Button size="sm" variant="ghost" onClick={() => fileInputRef.current?.click()}>
            <Upload className="w-3.5 h-3.5" aria-hidden="true" />
            {t('sd.import')}
          </Button>
          {isPersisted && canActivatePermission && (
            <Button
              size="sm"
              variant="ghost"
              className="text-status-error hover:text-status-error hover:bg-status-error-bg"
              onClick={() => {
                setMoreOpen(false)
                setDeactivateOpen(true)
              }}
            >
              <Trash2 className="w-3.5 h-3.5" aria-hidden="true" />
              {t('sm.deactivate', { defaultValue: 'Deactivate' })}
            </Button>
          )}
        </>
      )}
    </>
  )

  return (
    <div className="flex flex-col min-w-0 max-w-full h-[calc(100dvh-var(--topbar-h)-2rem)] sm:h-[calc(100dvh-var(--topbar-h)-3rem)] xl:h-[calc(100dvh-var(--topbar-h)-4rem)] min-h-[520px]">
      <div className="flex-1 min-h-0 flex flex-col bg-surface-card rounded-md border border-surface-border shadow-xs overflow-hidden">
        {/* Header / toolbar */}
        <header className="px-3 sm:px-4 py-2.5 border-b border-surface-border flex flex-col gap-2.5 shrink-0">
          <div className="flex flex-wrap items-start justify-between gap-2">
            <div className="flex min-w-[260px] flex-1 items-start gap-2">
              <Button
                size="sm"
                variant="ghost"
                onClick={handleBack}
                aria-label={t('sd.backToManagement', { defaultValue: 'Back to Saga management' })}
                title={t('sd.backToManagement', { defaultValue: 'Back to Saga management' })}
                className="shrink-0 px-2"
              >
                <ArrowLeft className="w-4 h-4" aria-hidden="true" />
                <span className="hidden sm:inline">{t('sd.back', { defaultValue: 'Back' })}</span>
              </Button>
              <div className="min-w-0 flex-1">

                <div className="mt-1 flex flex-wrap items-center gap-1.5 text-xs">
                  <span className="font-mono text-surface-secondary break-all">{definition.type || '—'}</span>
                  {versionNumber != null && <Badge tone="default" size="sm">v{versionNumber}</Badge>}
                  {lifecycleStatus && (
                    <StatusBadge tone={sagaStatusTone(lifecycleStatus)} label={sagaStatusLabel(lifecycleStatus, t)} size="sm" />
                  )}
                  {activeVersion != null && activeVersion !== versionNumber && (
                    <Badge tone="success" size="sm">
                      {t('sd.activeVersionBadge', { version: activeVersion, defaultValue: 'Active v{{version}}' })}
                    </Badge>
                  )}
                  {dirty && (
                    <Badge tone="warning" size="sm">
                      {t('sd.unsaved', { defaultValue: 'Unsaved changes' })}
                    </Badge>
                  )}
                  {readOnly && (
                    <Badge tone="info" size="sm">
                      {t('sd.readOnlyBadge', { defaultValue: 'Read-only' })}
                    </Badge>
                  )}
                  {hasBlockingErrors ? (
                    <Badge tone="danger" size="sm">
                      {t('sd.issueCount', { count: issueCount, defaultValue: '{{count}} issue(s)' })}
                    </Badge>
                  ) : (
                    <Badge tone="success" size="sm">
                      {t('sd.localChecksPassed', { defaultValue: 'Local checks passed' })}
                    </Badge>
                  )}
                </div>
              </div>
            </div>

            <div className="flex flex-wrap items-center justify-end gap-1.5">
              {canEdit && (
                <>
                  <Button
                    size="sm"
                    variant="secondary"
                    onClick={handleValidate}
                    loading={validateMut.isPending}
                    disabled={validateMut.isPending}
                  >
                    <CheckCircle className="w-3.5 h-3.5" aria-hidden="true" />
                    {t('sd.validate')}
                  </Button>
                  <Button
                    size="sm"
                    onClick={handleSave}
                    loading={saveMut.isPending}
                    disabled={!canSave}
                    title={
                      hasBlockingErrors
                        ? t('sd.fixErrorsBeforeSave')
                        : !dirty && serverDetail
                          ? t('sd.noChangesToSave', { defaultValue: 'No changes to save' })
                          : t('sd.saveDraftHint', { defaultValue: 'Save creates a new DRAFT version; the live runtime is not modified' })
                    }
                  >
                    <Save className="w-3.5 h-3.5" aria-hidden="true" />
                    {t('sd.save')}
                  </Button>
                </>
              )}
              <div className="hidden xl:flex flex-wrap items-center justify-end gap-1.5">
                {secondaryActions}
              </div>
              <div className="relative xl:hidden" ref={moreMenuRef}>
                <Button
                  size="sm"
                  variant="secondary"
                  onClick={() => setMoreOpen((open) => !open)}
                  aria-haspopup="menu"
                  aria-expanded={moreOpen}
                  aria-label={t('sd.moreActions', { defaultValue: 'More actions' })}
                >
                  <MoreHorizontal className="w-4 h-4" aria-hidden="true" />
                  <span className="hidden sm:inline">{t('sd.more', { defaultValue: 'More' })}</span>
                  <ChevronDown className="w-3.5 h-3.5" aria-hidden="true" />
                </Button>
                {moreOpen && (
                  <div
                    role="menu"
                    aria-label={t('sd.moreActions', { defaultValue: 'More actions' })}
                    className="absolute right-0 top-full mt-1 z-50 w-64 max-w-[calc(100vw-2rem)] max-h-[70dvh] overflow-y-auto rounded-md border border-surface-border bg-surface-card shadow-lg p-2 flex flex-col gap-1.5"
                  >
                    {secondaryActions}
                  </div>
                )}
              </div>
              <Button
                size="sm"
                variant="secondary"
                className="xl:hidden"
                onClick={() => setPanelOpen((open) => !open)}
                aria-label={t('sd.togglePanel', { defaultValue: 'Toggle inspector panel' })}
                aria-expanded={panelOpen}
                aria-controls="saga-inspector-mobile"
              >
                <SlidersHorizontal className="w-4 h-4" aria-hidden="true" />
                <span className="hidden sm:inline">{t('sd.panel', { defaultValue: 'Panel' })}</span>
              </Button>
            </div>
          </div>

          {(isPersisted || lifecycleStatus) && (
            <ol
              aria-label={t('sd.lifecycleFlow', { defaultValue: 'Definition lifecycle' })}
              className="flex flex-wrap items-center gap-1.5 text-xs"
            >
              {lifecycleFlow.map((step, index) => {
                const currentRank = lifecycleRank[lifecycleStatus || ''] ?? -1
                const stepRank = lifecycleRank[step] || 0
                const done = currentRank >= stepRank && currentRank >= 0
                const current = lifecycleStatus === step
                return (
                  <li key={step} className="flex items-center gap-1.5">
                    {index > 0 && <ChevronRight className="w-3 h-3 text-surface-muted" aria-hidden="true" />}
                    <StatusBadge
                      tone={current ? sagaStatusTone(step) : done ? 'success' : 'default'}
                      label={sagaStatusLabel(step, t)}
                      size="sm"
                      className={current ? 'ring-2 ring-status-info/30' : undefined}
                    />
                  </li>
                )
              })}
            </ol>
          )}

          {actionError && (
            <div
              className="flex items-start justify-between gap-2 rounded-md border border-status-error-border bg-status-error-bg px-3 py-2 text-xs text-status-error"
              role="alert"
            >
              <span className="flex items-start gap-1.5 break-words">
                <AlertTriangle className="w-4 h-4 mt-0.5 shrink-0" aria-hidden="true" />
                {actionError}
              </span>
              <IconButton
                size="sm"
                label={t('common.close')}
                onClick={() => setActionError(null)}
              >
                <X className="w-3.5 h-3.5" aria-hidden="true" />
              </IconButton>
            </div>
          )}

          {yamlError && (
            <div
              className="flex items-start gap-1.5 rounded-md border border-status-error-border bg-status-error-bg px-3 py-2 text-xs text-status-error"
              role="alert"
            >
              <AlertTriangle className="w-4 h-4 mt-0.5 shrink-0" aria-hidden="true" />
              <span className="break-words">
                {t('sd.yamlSyntaxError', { message: yamlError, defaultValue: 'YAML error: {{message}}' })}
              </span>
            </div>
          )}
        </header>

        {/* Content */}
        <div className="flex-1 min-h-0 flex overflow-hidden relative">
          {/* Canvas */}
          <div
            ref={flowWrapperRef}
            className={`flex-1 min-w-0 relative min-h-[320px] ${isDraggingFromPalette ? 'bg-status-info-bg/30' : 'bg-surface-page/40'}`}
            onDragOver={onDragOver}
            onDrop={onDrop}
          >
            <ReactFlow
              key={canvasKey}
              style={{ width: '100%', height: '100%' }}
              nodes={nodes}
              edges={edges}
              onNodesChange={handleNodesChange}
              onEdgesChange={handleEdgesChange}
              onNodeDragStop={handleNodeDragStop}
              onNodeClick={handleNodeClick}
              onPaneClick={handlePaneClick}
              onInit={(instance) => {
                rfInstanceRef.current = instance
              }}
              nodeTypes={nodeTypes}
              fitView
              fitViewOptions={{ padding: 0.2 }}
              attributionPosition="bottom-left"
              deleteKeyCode={canEdit ? ['Backspace', 'Delete'] : null}
              nodesDraggable={!readOnly}
              nodesConnectable={false}
              edgesFocusable={false}
              edgesReconnectable={false}
              className="!bg-transparent"
            >
              <Background gap={16} size={1} color="rgb(var(--surface-border))" />
              <Controls
                showInteractive={false}
                className="[&>button]:!bg-surface-card [&>button]:!border-surface-border [&>button]:!text-surface-ink"
              />
              <MiniMap
                nodeStrokeWidth={3}
                zoomable
                pannable
                nodeColor={() => 'rgb(var(--surface-border-strong))'}
                maskColor="rgb(var(--surface-page) / 0.6)"
                className="!hidden lg:!block !bg-surface-card !border !border-surface-border !rounded-md"
              />

              {canEdit && (
                <Panel position="top-left">
                  <div className="flex flex-wrap items-center gap-2 px-2.5 py-2 bg-surface-card rounded-md shadow-sm border border-surface-border mt-1 ml-1 max-w-[calc(100vw-3rem)]">
                    <span className="text-xs font-medium text-surface-muted">{t('sd.palette')}:</span>
                    <button
                      type="button"
                      draggable
                      onDragStart={(event) => onDragStart(event, 'sync')}
                      onDragEnd={onDragEnd}
                      onClick={() => addStep('sync')}
                      title={t('sd.paletteHint', { defaultValue: 'Click or drag to add a step' })}
                      className="inline-flex items-center gap-1.5 min-h-[44px] sm:min-h-[36px] px-2.5 py-1.5 rounded-md bg-status-info-bg border border-status-info-border text-status-info text-xs font-medium cursor-grab active:cursor-grabbing hover:opacity-90 transition-opacity focus:outline-none focus-visible:ring-2 focus-visible:ring-status-info/50"
                    >
                      <Zap className="w-3.5 h-3.5" aria-hidden="true" />
                      {t('sd.syncStep')}
                    </button>
                    <button
                      type="button"
                      draggable
                      onDragStart={(event) => onDragStart(event, 'async')}
                      onDragEnd={onDragEnd}
                      onClick={() => addStep('async')}
                      title={t('sd.paletteHint', { defaultValue: 'Click or drag to add a step' })}
                      className="inline-flex items-center gap-1.5 min-h-[44px] sm:min-h-[36px] px-2.5 py-1.5 rounded-md bg-status-info-bg border border-status-info-border text-status-info text-xs font-medium cursor-grab active:cursor-grabbing hover:opacity-90 transition-opacity focus:outline-none focus-visible:ring-2 focus-visible:ring-status-info/50"
                    >
                      <Clock className="w-3.5 h-3.5" aria-hidden="true" />
                      {t('sd.asyncStep')}
                    </button>
                    <button
                      type="button"
                      draggable
                      onDragStart={(event) => onDragStart(event, 'branch')}
                      onDragEnd={onDragEnd}
                      onClick={() => addStep('branch')}
                      title={t('sd.paletteHint', { defaultValue: 'Click or drag to add a step' })}
                      className="inline-flex items-center gap-1.5 min-h-[44px] sm:min-h-[36px] px-2.5 py-1.5 rounded-md bg-status-warning-bg border border-status-warning-border text-status-warning text-xs font-medium cursor-grab active:cursor-grabbing hover:opacity-90 transition-opacity focus:outline-none focus-visible:ring-2 focus-visible:ring-status-info/50"
                    >
                      <GitBranch className="w-3.5 h-3.5" aria-hidden="true" />
                      {t('sd.branchGate')}
                    </button>
                  </div>
                </Panel>
              )}

              {isDraggingFromPalette && (
                <Panel position="top-center">
                  <div className="px-3 py-1.5 bg-primary-700 text-white text-xs rounded-full shadow-lg">
                    {t('sd.dropToAddStep')}
                  </div>
                </Panel>
              )}
            </ReactFlow>
          </div>

          {/* Inline right panel (xl+) */}
          <div
            className={`hidden xl:flex border-l border-surface-border bg-surface-card shrink-0 min-h-0 ${
              rightPanelCollapsed ? 'w-12' : 'w-[360px] 2xl:w-[380px]'
            }`}
          >
            <button
              type="button"
              onClick={() => setRightPanelCollapsed((collapsed) => !collapsed)}
              className="w-12 min-h-[44px] flex items-center justify-center border-r border-surface-border hover:bg-surface-subtle transition-colors focus:outline-none focus-visible:ring-2 focus-visible:ring-inset focus-visible:ring-status-info/50"
              aria-label={
                rightPanelCollapsed
                  ? t('sd.expandPanel', { defaultValue: 'Expand inspector panel' })
                  : t('sd.collapsePanel', { defaultValue: 'Collapse inspector panel' })
              }
              aria-expanded={!rightPanelCollapsed}
              aria-controls="saga-inspector-panel"
            >
              {rightPanelCollapsed ? (
                <ChevronLeft className="w-4 h-4 text-surface-muted" aria-hidden="true" />
              ) : (
                <ChevronRight className="w-4 h-4 text-surface-muted" aria-hidden="true" />
              )}
            </button>
            {!rightPanelCollapsed && (
              <div id="saga-inspector-panel" className="flex-1 min-w-0 flex flex-col min-h-0">
                <div className="px-3 py-2 border-b border-surface-border bg-surface-subtle/50 shrink-0">
                  <h2 className="text-xs font-semibold text-surface-secondary">{t('sd.panelTitle', { defaultValue: 'Saga inspector' })}</h2>
                </div>
                {panelTabs}
                {panelBody}
              </div>
            )}
          </div>
        </div>
      </div>

      {/* Bottom sheet on mobile / side drawer on tablet (below xl) */}
      {panelOpen && (
        <div className="fixed inset-0 z-[75] xl:hidden" role="presentation">
          <div
            className="absolute inset-0 bg-black/40"
            onClick={() => setPanelOpen(false)}
            aria-hidden="true"
          />
          <div
            id="saga-inspector-mobile"
            role="dialog"
            aria-modal="true"
            aria-label={t('sd.panelTitle', { defaultValue: 'Saga inspector' })}
            className="absolute inset-x-0 bottom-0 max-h-[80dvh] rounded-t-md border-t border-surface-border bg-surface-card shadow-lg flex flex-col min-h-0 sm:inset-y-0 sm:left-auto sm:right-0 sm:w-[420px] sm:max-h-none sm:rounded-none sm:border-l sm:border-t-0"
          >
            <div className="flex items-center justify-between px-3 py-2 border-b border-surface-border shrink-0">
              <h2 className="text-sm font-semibold text-surface-ink">{t('sd.panelTitle', { defaultValue: 'Saga inspector' })}</h2>
              <IconButton label={t('common.close')} onClick={() => setPanelOpen(false)}>
                <X className="w-4 h-4" aria-hidden="true" />
              </IconButton>
            </div>
            {panelTabs}
            {panelBody}
          </div>
        </div>
      )}

      <input
        ref={fileInputRef}
        type="file"
        accept=".yaml,.yml,text/yaml"
        className="hidden"
        onChange={(event) => {
          const file = event.target.files?.[0]
          if (file) handleImportFile(file)
          event.target.value = ''
        }}
      />

      {/* Validation result */}
      <Dialog
        open={Boolean(validationResult)}
        onClose={() => setValidationResult(null)}
        title={t('sd.validationResultTitle', { defaultValue: 'Validation result' })}
        size="lg"
        footer={
          <Button variant="secondary" onClick={() => setValidationResult(null)}>
            {t('common.close')}
          </Button>
        }
      >
        {validationResult && (
          <div className="space-y-3">
            <div className="flex flex-wrap items-center gap-2">
              <Badge tone={validationResult.valid ? 'success' : 'danger'} size="sm">
                {validationResult.valid
                  ? t('sd.validationPassed')
                  : t('sd.validationFailed', { count: validationResult.errors.length })}
              </Badge>
              {validationResult.preview && (
                <Badge tone="info" size="sm">
                  {t('sd.previewValidation', { defaultValue: 'Current editor YAML' })}
                </Badge>
              )}
            </div>
            {validationResult.message && (
              <p className="text-xs text-surface-secondary break-words">{validationResult.message}</p>
            )}
            {validationResult.errors.length > 0 && (
              <ul className="space-y-1.5">
                {validationResult.errors.map((entry, index) => (
                  <li
                    key={`${entry.field || 'error'}-${index}`}
                    className="flex items-start gap-1.5 rounded-md border border-status-error-border bg-status-error-bg p-2.5 text-xs text-status-error"
                  >
                    <AlertTriangle className="w-3.5 h-3.5 mt-0.5 shrink-0" aria-hidden="true" />
                    <span className="break-words">
                      {entry.field && <span className="font-mono mr-1">{entry.field}:</span>}
                      {entry.message}
                    </span>
                  </li>
                ))}
              </ul>
            )}
          </div>
        )}
      </Dialog>

      {/* Prepare / Activate confirmation */}
      <Dialog
        open={lifecycleDialog !== null}
        onClose={closeLifecycle}
        title={
          lifecycleDialog === 'prepare'
            ? t('sd.prepareTitle', { defaultValue: 'Prepare Saga version' })
            : t('sd.activateTitle', { defaultValue: 'Activate Saga version' })
        }
        description={
          lifecycleDialog === 'prepare'
            ? t('sd.prepareDesc', {
                defaultValue: 'Runs dry-run against the saved version and marks it PREPARED. Activation is a separate step.',
              })
            : t('sd.activateDesc', {
                defaultValue: 'Atomically activates this version for new Saga instances. Existing instances keep their original version snapshot.',
              })
        }
        size="md"
        role={lifecycleDialog === 'activate' ? 'alertdialog' : 'dialog'}
        busy={prepareMut.isPending || activateMut.isPending}
        footer={
          prepareResult ? (
            <Button variant="secondary" onClick={closeLifecycle}>
              {t('common.close')}
            </Button>
          ) : (
            <>
              <Button
                variant="secondary"
                onClick={closeLifecycle}
                disabled={prepareMut.isPending || activateMut.isPending}
              >
                {t('common.cancel')}
              </Button>
              <Button
                variant={lifecycleDialog === 'activate' ? 'primary' : 'primary'}
                onClick={handleLifecycleConfirm}
                loading={prepareMut.isPending || activateMut.isPending}
                disabled={prepareMut.isPending || activateMut.isPending || dirty}
              >
                {lifecycleDialog === 'prepare'
                  ? t('sd.prepare', { defaultValue: 'Prepare' })
                  : t('sd.activate', { defaultValue: 'Activate' })}
              </Button>
            </>
          )
        }
      >
        <div className="space-y-3">
          <dl className="grid grid-cols-1 gap-2 rounded-md border border-surface-border bg-surface-subtle/50 p-3 text-xs">
            <div className="flex gap-2">
              <dt className="text-surface-muted shrink-0">{t('sm.sagaType')}:</dt>
              <dd className="font-mono text-surface-ink break-all">{lockedType || '—'}</dd>
            </div>
            <div className="flex gap-2">
              <dt className="text-surface-muted shrink-0">{t('sm.version')}:</dt>
              <dd className="text-surface-ink">{versionNumber != null ? `v${versionNumber}` : '—'}</dd>
            </div>
            <div className="flex gap-2">
              <dt className="text-surface-muted shrink-0">{t('sd.currentActiveVersion', { defaultValue: 'Current active version' })}:</dt>
              <dd className="text-surface-ink">{activeVersion != null ? `v${activeVersion}` : '—'}</dd>
            </div>
          </dl>

          {dirty && (
            <div className="flex items-start gap-1.5 rounded-md border border-status-warning-border bg-status-warning-bg p-2.5 text-xs text-status-warning">
              <Info className="w-3.5 h-3.5 mt-0.5 shrink-0" aria-hidden="true" />
              {dirtyHint}
            </div>
          )}

          {lifecycleError && (
            <div className="flex items-start gap-1.5 rounded-md border border-status-error-border bg-status-error-bg p-2.5 text-xs text-status-error" role="alert">
              <AlertTriangle className="w-3.5 h-3.5 mt-0.5 shrink-0" aria-hidden="true" />
              <span className="break-words">{lifecycleError}</span>
            </div>
          )}

          {prepareResult && (
            <div className="space-y-2 rounded-md border border-surface-border bg-surface-card p-3" role="status">
              <div className="flex flex-wrap items-center gap-2">
                <Badge tone="success" size="sm">
                  {t('sd.preparedBadge', { defaultValue: 'Prepared' })}
                </Badge>
                <Badge tone={prepareResult.canProceed ? 'success' : 'warning'} size="sm">
                  {prepareResult.canProceed
                    ? t('sd.canProceed', { defaultValue: 'Can proceed' })
                    : t('sd.cannotProceed', { defaultValue: 'Cannot proceed' })}
                </Badge>
              </div>
              {Array.isArray(prepareResult.predictedSteps) && prepareResult.predictedSteps.length > 0 && (
                <div>
                  <div className="text-xs font-medium text-surface-secondary mb-1">
                    {t('sd.predictedSteps', { defaultValue: 'Predicted steps' })}
                  </div>
                  <ol className="list-decimal list-inside space-y-0.5 text-xs text-surface-ink">
                    {prepareResult.predictedSteps.map((step, index) => (
                      <li key={`${step}-${index}`} className="break-words">{step}</li>
                    ))}
                  </ol>
                </div>
              )}
              {Array.isArray(prepareResult.risks) && prepareResult.risks.length > 0 && (
                <div>
                  <div className="text-xs font-medium text-surface-secondary mb-1">
                    {t('sd.risks', { defaultValue: 'Risks' })}
                  </div>
                  <ul className="list-disc list-inside space-y-0.5 text-xs text-status-warning">
                    {prepareResult.risks.map((risk, index) => (
                      <li key={`${risk}-${index}`} className="break-words">{risk}</li>
                    ))}
                  </ul>
                </div>
              )}
            </div>
          )}
        </div>
      </Dialog>

      {/* Controlled discard/delete confirmations */}
      <ConfirmDialog
        open={Boolean(confirmState)}
        title={confirmState?.title || ''}
        message={confirmState?.message || ''}
        confirmLabel={confirmState?.confirmLabel}
        danger={confirmState?.danger}
        onConfirm={() => {
          const action = confirmState?.onConfirm
          setConfirmState(null)
          action?.()
        }}
        onCancel={() => setConfirmState(null)}
      />

      {approveOpen && isPersisted && (
        <SagaApproveDialog
          open
          sagaType={lockedType as string}
          version={serverDetail?.version}
          onClose={() => setApproveOpen(false)}
          onApproved={handleApproved}
        />
      )}
      {dryRunOpen && isPersisted && (
        <SagaDryRunDialog
          open
          sagaType={lockedType as string}
          version={serverDetail?.version}
          onClose={() => setDryRunOpen(false)}
        />
      )}
      {rollbackOpen && isPersisted && (
        <SagaRollbackDialog
          open
          sagaType={lockedType as string}
          activeVersion={activeVersion}
          onClose={() => setRollbackOpen(false)}
          onRolledBack={handleRolledBack}
        />
      )}
      {deactivateOpen && isPersisted && (
        <SagaDeactivateDialog
          open
          sagaType={lockedType as string}
          sagaName={definition.name}
          onClose={() => setDeactivateOpen(false)}
          onDeactivated={handleDeactivated}
        />
      )}
    </div>
  )
}
