// @ts-nocheck
import { useState, useCallback, useEffect, useRef } from 'react'
import { useTranslation } from 'react-i18next'
import { useSearchParams, useNavigate } from 'react-router-dom'
import {
  ReactFlow,
  Background,
  Controls,
  MiniMap,
  useNodesState,
  useEdgesState,
  addEdge,
  Panel,
  type Connection,
  type Edge,
  type Node,
} from '@xyflow/react'
import '@xyflow/react/dist/style.css'
import {
  Save,
  FilePlus,
  CheckCircle,
  AlertTriangle,
  Play,
  Zap,
  Clock,
  GitBranch,
  Download,
  Upload,
  Trash2,
  Plus,
  ChevronLeft,
  ChevronRight,
  ArrowLeft,
} from 'lucide-react'
import { useQuery, useMutation, useQueryClient } from '@tanstack/react-query'
import type { SagaDefinition, SagaStep, SagaFlowNode, SagaFlowEdge } from '@/types/saga'
import { DEFAULT_SAGA_YAML, SAGA_STEP_TYPES } from '@/types/saga'
import {
  parseSagaYaml,
  definitionToFlow,
  flowToDefinition,
  validateSagaDefinition,
  stringifySagaYaml,
} from '@/utils/sagaYaml'
import { nodeTypes } from '@/components/saga-designer/SagaNodes'
import SagaPropertyPanel from '@/components/saga-designer/SagaPropertyPanel'
import SagaYamlPanel from '@/components/saga-designer/SagaYamlPanel'
import Card from '@/components/ui/Card'
import Button from '@/components/ui/Button'
import Badge from '@/components/ui/Badge'
import Modal from '@/components/ui/Modal'
import { sagaApi } from '@/services/api'
import { toast } from '@/utils/toast'
import { confirmDialog } from '@/utils/confirm'

const defaultDefinition: SagaDefinition = {
  name: 'new-saga',
  type: 'custom',
  trigger: [],
  key: 'orderId',
  steps: [
    { id: 'start', name: 'Start', type: 'start', description: 'Saga entry point' },
    { id: 'end', name: 'End', type: 'end', description: 'Saga completion' },
  ],
  description: '',
  version: '1.0',
}

export default function SagaDesignerPage() {
  const { t } = useTranslation()
  const navigate = useNavigate()
  const qc = useQueryClient()
  const [searchParams, setSearchParams] = useSearchParams()
  const initialType = searchParams.get('type') || ''

  // ---- core state ----
  const [definition, setDefinition] = useState<SagaDefinition>(defaultDefinition)
  const [yamlText, setYamlText] = useState(DEFAULT_SAGA_YAML)
  const [yamlError, setYamlError] = useState<string | null>(null)
  const [validationErrors, setValidationErrors] = useState<string[]>([])
  const [selectedStepId, setSelectedStepId] = useState<string | null>(null)
  const [rightPanelMode, setRightPanelMode] = useState<'properties' | 'yaml'>('properties')
  const [rightPanelCollapsed, setRightPanelCollapsed] = useState(false)
  const [isDraggingFromPalette, setIsDraggingFromPalette] = useState(false)
  const flowWrapperRef = useRef<HTMLDivElement>(null)

  // ---- react flow state ----
  const [nodes, setNodes, onNodesChange] = useNodesState([])
  const [edges, setEdges, onEdgesChange] = useEdgesState([])

  // ---- load existing saga ----
  const { data: existingDefs } = useQuery({
    queryKey: ['saga-definitions-list'],
    queryFn: () => sagaApi.definitions(),
    enabled: !initialType,
  })

  const { data: existingDef } = useQuery({
    queryKey: ['saga-definition', initialType],
    queryFn: () => sagaApi.definitionDetail(initialType),
    enabled: !!initialType,
  })

  // ---- init from query param or default ----
  useEffect(() => {
    if (existingDef) {
      const data = existingDef as any
      if (data.yamlContent) {
        handleYamlChange(data.yamlContent)
      } else {
        loadDefinition(data as SagaDefinition)
      }
    }
  }, [existingDef])

  function loadDefinition(def: SagaDefinition) {
    setDefinition(def)
    const yaml = stringifySagaYaml(def)
    setYamlText(yaml)
    const { error } = parseSagaYaml(yaml)
    setYamlError(error)
    const { nodes: flowNodes, edges: flowEdges } = definitionToFlow(def)
    setNodes(flowNodes as any)
    setEdges(flowEdges as any)
    setValidationErrors(validateSagaDefinition(def))
  }

  // ---- sync: definition -> yaml / flow ----
  const syncFromDefinition = useCallback(
    (def: SagaDefinition) => {
      setDefinition(def)
      const yaml = stringifySagaYaml(def)
      setYamlText(yaml)
      setValidationErrors(validateSagaDefinition(def))
      const { nodes: flowNodes, edges: flowEdges } = definitionToFlow(def)
      setNodes(flowNodes as any)
      setEdges(flowEdges as any)
    },
    [setNodes, setEdges]
  )

  // ---- sync: yaml -> definition / flow ----
  const handleYamlChange = useCallback(
    (text: string) => {
      setYamlText(text)
      const { definition: def, error } = parseSagaYaml(text)
      setYamlError(error)
      if (def) {
        setDefinition(def)
        setValidationErrors(validateSagaDefinition(def))
        const { nodes: flowNodes, edges: flowEdges } = definitionToFlow(def)
        setNodes(flowNodes as any)
        setEdges(flowEdges as any)
      }
    },
    [setNodes, setEdges]
  )

  // ---- sync: flow nodes change -> definition ----
  const handleNodesChange = useCallback(
    (changes: any) => {
      onNodesChange(changes)
      // Debounced sync back to definition for position updates
      const timer = setTimeout(() => {
        setNodes((currentNodes) => {
          const currentEdges = edges as SagaFlowEdge[]
          const def = flowToDefinition(currentNodes as SagaFlowNode[], currentEdges, definition)
          setDefinition(def)
          setYamlText(stringifySagaYaml(def))
          setValidationErrors(validateSagaDefinition(def))
          return currentNodes
        })
      }, 300)
      return () => clearTimeout(timer)
    },
    [onNodesChange, setNodes, edges, definition]
  )

  // ---- connections ----
  const onConnect = useCallback(
    (connection: Connection) => {
      setEdges((eds) => addEdge({ ...connection, type: 'smoothstep' }, eds))
    },
    [setEdges]
  )

  // ---- node selection ----
  const onNodeClick = useCallback((_event: any, node: Node) => {
    setSelectedStepId(node.id)
    setRightPanelMode('properties')
  }, [])

  const selectedStep = selectedStepId ? definition.steps.find((s) => s.id === selectedStepId) || null : null

  // ---- step CRUD ----
  const handleChangeStep = useCallback(
    (updatedStep: SagaStep) => {
      const nextSteps = definition.steps.map((s) => (s.id === updatedStep.id ? updatedStep : s))
      const nextDef = { ...definition, steps: nextSteps }
      syncFromDefinition(nextDef)
    },
    [definition, syncFromDefinition]
  )

  const handleDeleteStep = useCallback(
    (stepId: string) => {
      if (stepId === 'start' || stepId === 'end') {
        toast.error(t('sd.cannotDeleteFixedStep'))
        return
      }
      confirmDialog({
        title: t('sd.confirmDeleteStep'),
        content: t('sd.confirmDeleteStepDesc'),
        onOk: () => {
          const nextSteps = definition.steps.filter((s) => s.id !== stepId)
          const nextDef = { ...definition, steps: nextSteps }
          setSelectedStepId(null)
          syncFromDefinition(nextDef)
        },
      })
    },
    [definition, syncFromDefinition, t]
  )

  const handleChangeDefinition = useCallback(
    (nextDef: SagaDefinition) => {
      syncFromDefinition(nextDef)
    },
    [syncFromDefinition]
  )

  // ---- palette: drag & drop new step ----
  const onDragStart = (event: React.DragEvent, stepType: string) => {
    event.dataTransfer.setData('application/saga-step-type', stepType)
    setIsDraggingFromPalette(true)
  }

  const onDragOver = (event: React.DragEvent) => {
    event.preventDefault()
    event.dataTransfer.dropEffect = 'move'
  }

  const onDrop = (event: React.DragEvent) => {
    event.preventDefault()
    setIsDraggingFromPalette(false)
    const stepType = event.dataTransfer.getData('application/saga-step-type')
    if (!stepType || !flowWrapperRef.current) return

    const rect = flowWrapperRef.current.getBoundingClientRect()
    const x = event.clientX - rect.left
    const y = event.clientY - rect.top

    const newStep: SagaStep = {
      id: `step-${Date.now()}`,
      name: stepType === 'sync' ? 'NewSyncStep' : stepType === 'async' ? 'NewAsyncStep' : 'NewBranch',
      type: stepType as SagaStep['type'],
      service: undefined,
      action: undefined,
      position: { x, y },
    }

    // Insert before End
    const endIdx = definition.steps.findIndex((s) => s.type === 'end')
    const insertIdx = endIdx >= 0 ? endIdx : definition.steps.length
    const nextSteps = [...definition.steps]
    nextSteps.splice(insertIdx, 0, newStep)

    const nextDef = { ...definition, steps: nextSteps }
    syncFromDefinition(nextDef)
    setSelectedStepId(newStep.id)
  }

  // ---- toolbar actions ----
  const handleNew = () => {
    confirmDialog({
      title: t('sd.confirmNew'),
      content: t('sd.confirmNewDesc'),
      onOk: () => {
        loadDefinition(defaultDefinition)
        setSelectedStepId(null)
        setSearchParams({})
      },
    })
  }

  const handleValidate = () => {
    const errors = validateSagaDefinition(definition)
    setValidationErrors(errors)
    if (errors.length === 0) {
      toast.success(t('sd.validationPassed'))
    } else {
      toast.error(t('sd.validationFailed', { count: errors.length }))
    }
  }

  const saveMut = useMutation({
    mutationFn: (payload: { type: string; yaml: string }) =>
      sagaApi.saveDefinition(payload.type, payload.yaml),
    onSuccess: () => {
      qc.invalidateQueries({ queryKey: ['saga-definitions-list'] })
      toast.success(t('sd.saveSuccess'))
    },
    onError: (e: any) => toast.error(e.response?.data?.message || t('sd.saveFailed')),
  })

  const handleSave = () => {
    const errors = validateSagaDefinition(definition)
    if (errors.length > 0) {
      setValidationErrors(errors)
      toast.error(t('sd.fixErrorsBeforeSave'))
      return
    }
    saveMut.mutate({ type: definition.type, yaml: yamlText })
  }

  const deleteMut = useMutation({
    mutationFn: (type: string) => sagaApi.deleteDefinition(type),
    onSuccess: () => {
      qc.invalidateQueries({ queryKey: ['saga-definitions-list'] })
      loadDefinition(defaultDefinition)
      setSelectedStepId(null)
      setSearchParams({})
      toast.success(t('sd.deleteSuccess'))
    },
    onError: (e: any) => toast.error(e.response?.data?.message || t('sd.deleteFailed')),
  })

  const handleDelete = () => {
    if (!definition.type || definition.type === 'custom') {
      toast.error(t('sd.cannotDeleteUnnamed'))
      return
    }
    confirmDialog({
      title: t('sd.confirmDeleteSaga'),
      content: t('sd.confirmDeleteSagaDesc', { type: definition.type }),
      onOk: () => deleteMut.mutate(definition.type),
    })
  }

  const handleExport = () => {
    const blob = new Blob([yamlText], { type: 'text/yaml' })
    const url = URL.createObjectURL(blob)
    const a = document.createElement('a')
    a.href = url
    a.download = `${definition.type || 'saga'}.yaml`
    a.click()
    URL.revokeObjectURL(url)
    toast.success(t('sd.exportSuccess'))
  }

  const handleImport = (file: File) => {
    const reader = new FileReader()
    reader.onload = (e) => {
      const text = e.target?.result as string
      if (text) {
        handleYamlChange(text)
        toast.success(t('sd.importSuccess'))
      }
    }
    reader.readAsText(file)
  }

  const handleLoadFromList = (type: string) => {
    setSearchParams({ type })
  }

  // ---- render helpers ----
  const hasErrors = validationErrors.length > 0 || yamlError !== null

  return (
    <div className="h-[calc(100vh-64px)] flex flex-col p-4 bg-slate-50/50">
      <div className="flex-1 flex flex-col bg-white rounded-xl shadow-sm border border-slate-200 overflow-hidden">
        {/* Header - unified card title style */}
        <div className="px-6 py-4 border-b border-slate-100 flex items-center justify-between">
          <div className="flex items-center gap-2">
            <Button size="sm" variant="ghost" onClick={() => navigate('/sc/services?tab=saga')} title="返回">
              <ArrowLeft className="w-4 h-4 mr-1" />返回
            </Button>
            <h1 className="text-base font-semibold text-slate-800">{t('sd.title')}</h1>
            <Badge tone={hasErrors ? 'danger' : 'success'} className="text-[10px]">
              {hasErrors ? `${validationErrors.length + (yamlError ? 1 : 0)} ${t('sd.errors')}` : t('sd.valid')}
            </Badge>
          </div>

          <div className="flex items-center gap-1.5">
            {/* Existing definitions dropdown */}
            {existingDefs?.data && (existingDefs.data as any[]).length > 0 && (
              <div className="flex items-center gap-1.5 mr-2 pr-2 border-r border-slate-200">
                <span className="text-xs text-slate-400">{t('sd.loadExisting')}:</span>
                <select
                  value={initialType}
                  onChange={(e) => e.target.value && handleLoadFromList(e.target.value)}
                  className="text-xs border border-slate-200 rounded-md px-2 py-1 bg-white"
                >
                  <option value="">-- {t('sd.selectSaga')} --</option>
                  {(existingDefs.data as any[]).map((d: any) => (
                    <option key={d.sagaType} value={d.sagaType}>
                      {d.sagaName || d.sagaType}
                    </option>
                  ))}
                </select>
              </div>
            )}

            <Button size="sm" variant="ghost" onClick={handleNew}>
              <FilePlus className="w-3.5 h-3.5 mr-1" />{t('sd.new')}
            </Button>
            <Button size="sm" variant="ghost" onClick={handleValidate}>
              <CheckCircle className="w-3.5 h-3.5 mr-1" />{t('sd.validate')}
            </Button>
            <Button size="sm" variant="ghost" onClick={handleExport}>
              <Download className="w-3.5 h-3.5 mr-1" />{t('sd.export')}
            </Button>
            <label className="cursor-pointer">
              <input
                type="file"
                accept=".yaml,.yml"
                className="hidden"
                onChange={(e) => e.target.files?.[0] && handleImport(e.target.files[0])}
              />
              <span className="inline-flex items-center gap-1 px-2.5 py-1.5 text-xs font-medium text-slate-600 hover:bg-slate-50 rounded-md transition-colors">
                <Upload className="w-3.5 h-3.5" />{t('sd.import')}
              </span>
            </label>
            {definition.type && definition.type !== 'custom' && (
              <Button size="sm" variant="ghost" className="text-red-600 hover:text-red-700 hover:bg-red-50" onClick={handleDelete} disabled={deleteMut.isPending}>
                <Trash2 className="w-3.5 h-3.5 mr-1" />{t('sd.delete')}
              </Button>
            )}
            <Button size="sm" onClick={handleSave} disabled={saveMut.isPending || hasErrors}>
              <Save className="w-3.5 h-3.5 mr-1" />{t('sd.save')}
            </Button>
          </div>
        </div>

        {/* Content */}
        <div className="flex-1 flex overflow-hidden">
          {/* Canvas */}
          <div
            ref={flowWrapperRef}
            className={`flex-1 relative ${isDraggingFromPalette ? 'bg-primary-50/30' : 'bg-slate-50'}`}
            onDragOver={onDragOver}
            onDrop={onDrop}
          >
            <ReactFlow
              nodes={nodes}
              edges={edges}
              onNodesChange={handleNodesChange}
              onEdgesChange={onEdgesChange}
              onConnect={onConnect}
              onNodeClick={onNodeClick}
              nodeTypes={nodeTypes}
              fitView
              fitViewOptions={{ padding: 0.2 }}
              attributionPosition="bottom-left"
              deleteKeyCode={['Backspace', 'Delete']}
            >
              <Background gap={16} size={1} color="#e2e8f0" />
              <Controls />
              <MiniMap
                nodeStrokeWidth={3}
                zoomable
                pannable
                className="!bg-white !border !border-slate-200 !rounded-lg"
              />

              {/* Floating palette inside canvas */}
              <Panel position="top-left">
                <div className="flex items-center gap-2 px-3 py-2 bg-white rounded-lg shadow-sm border border-slate-200 mt-2 ml-2">
                  <span className="text-xs font-medium text-slate-500 mr-1">{t('sd.palette')}:</span>
                  <div
                    draggable
                    onDragStart={(e) => onDragStart(e, 'sync')}
                    className="flex items-center gap-1.5 px-2.5 py-1.5 rounded-lg bg-blue-50 border border-blue-200 text-blue-700 text-xs font-medium cursor-grab active:cursor-grabbing hover:bg-blue-100 transition-colors"
                  >
                    <Zap className="w-3 h-3" />{t('sd.syncStep')}
                  </div>
                  <div
                    draggable
                    onDragStart={(e) => onDragStart(e, 'async')}
                    className="flex items-center gap-1.5 px-2.5 py-1.5 rounded-lg bg-violet-50 border border-violet-200 text-violet-700 text-xs font-medium cursor-grab active:cursor-grabbing hover:bg-violet-100 transition-colors"
                  >
                    <Clock className="w-3 h-3" />{t('sd.asyncStep')}
                  </div>
                  <div
                    draggable
                    onDragStart={(e) => onDragStart(e, 'branch')}
                    className="flex items-center gap-1.5 px-2.5 py-1.5 rounded-lg bg-amber-50 border border-amber-200 text-amber-700 text-xs font-medium cursor-grab active:cursor-grabbing hover:bg-amber-100 transition-colors"
                  >
                    <GitBranch className="w-3 h-3" />{t('sd.branchGate')}
                  </div>
                </div>
              </Panel>

              {isDraggingFromPalette && (
                <Panel position="top-center">
                  <div className="px-3 py-1.5 bg-primary-600 text-white text-xs rounded-full shadow-lg">
                    {t('sd.dropToAddStep')}
                  </div>
                </Panel>
              )}
            </ReactFlow>
          </div>

          {/* Right panel */}
          <div className={`flex border-l border-slate-200 bg-white transition-all duration-200 ${rightPanelCollapsed ? 'w-8' : 'w-[380px]'}`}>
            {/* Collapse toggle */}
            <button
              onClick={() => setRightPanelCollapsed(!rightPanelCollapsed)}
              className="w-8 flex items-center justify-center border-r border-slate-100 hover:bg-slate-50 transition-colors"
            >
              {rightPanelCollapsed ? (
                <ChevronLeft className="w-4 h-4 text-slate-400" />
              ) : (
                <ChevronRight className="w-4 h-4 text-slate-400" />
              )}
            </button>

            {!rightPanelCollapsed && (
              <div className="flex-1 flex flex-col min-w-0">
                {/* Panel header title */}
                <div className="px-4 py-2.5 border-b border-slate-100 bg-slate-50/50">
                  <h3 className="text-sm font-semibold text-slate-700">Saga 属性</h3>
                </div>

                {/* Right panel tabs */}
                <div className="flex border-b border-slate-200">
                  <button
                    onClick={() => setRightPanelMode('properties')}
                    className={`flex-1 px-3 py-2 text-xs font-medium transition-colors ${
                      rightPanelMode === 'properties'
                        ? 'text-primary-700 border-b-2 border-primary-500'
                        : 'text-slate-500 hover:text-slate-700'
                    }`}
                  >
                    {t('sd.properties')}
                  </button>
                  <button
                    onClick={() => setRightPanelMode('yaml')}
                    className={`flex-1 px-3 py-2 text-xs font-medium transition-colors ${
                      rightPanelMode === 'yaml'
                        ? 'text-primary-700 border-b-2 border-primary-500'
                        : 'text-slate-500 hover:text-slate-700'
                    }`}
                  >
                    {t('sd.yaml')}
                  </button>
                </div>

                <div className="flex-1 min-h-0 overflow-hidden">
                  {rightPanelMode === 'properties' && (
                    <SagaPropertyPanel
                      step={selectedStep}
                      definition={definition}
                      onChangeStep={handleChangeStep}
                      onChangeDefinition={handleChangeDefinition}
                      onDeleteStep={handleDeleteStep}
                      errors={validationErrors}
                    />
                  )}
                  {rightPanelMode === 'yaml' && (
                    <SagaYamlPanel
                      definition={definition}
                      yamlError={yamlError}
                      onChangeYaml={handleYamlChange}
                    />
                  )}
                </div>
              </div>
            )}
          </div>
        </div>
      </div>
    </div>
  )
}
