import { useMemo } from 'react'
import { useTranslation } from 'react-i18next'
import { useQuery } from '@tanstack/react-query'
import {
  ReactFlow,
  Background,
  Controls,
  type Edge,
  type Node,
} from '@xyflow/react'
import '@xyflow/react/dist/style.css'
import { usePermission } from '@/hooks/usePermission'
import { sagaApi } from '@/services/api'
import type { SagaDefinition, SagaDefinitionVersionRow } from '@/types/saga'
import { definitionToFlow, parseSagaYaml } from '@/utils/sagaYaml'
import { nodeTypes } from '@/components/saga-designer/SagaNodes'
import Badge from '@/components/ui/Badge'
import StatusBadge from '@/components/ui/StatusBadge'
import PageState from '@/components/PageState'
import { formatSagaError, sagaStatusLabel, sagaStatusTone } from './sagaMeta'

interface SagaFlowViewerProps {
  yaml?: string
  definition?: SagaDefinition
  sagaType?: string
  height?: number | string
}

export default function SagaFlowViewer({ yaml, definition, sagaType, height = 300 }: SagaFlowViewerProps) {
  const { t } = useTranslation()
  const canView = usePermission('sc:config:view')
  const shouldFetch = Boolean(sagaType && !yaml && !definition)

  const detailQuery = useQuery({
    queryKey: ['saga-definition-viewer', sagaType],
    queryFn: () => sagaApi.definitionDetail(sagaType as string) as Promise<SagaDefinitionVersionRow>,
    enabled: shouldFetch && canView,
    retry: false,
  })

  const detail = detailQuery.data
  const sourceYaml = yaml ?? detail?.yamlContent ?? detail?.activeYamlContent ?? undefined

  const parsed = useMemo<{ definition: SagaDefinition | null; error: string | null }>(() => {
    if (definition) return { definition, error: null }
    if (sourceYaml) return parseSagaYaml(sourceYaml)
    return { definition: null, error: null }
  }, [definition, sourceYaml])

  const flow = useMemo(() => {
    if (!parsed.definition) return { nodes: [] as Node[], edges: [] as Edge[] }
    const { nodes, edges } = definitionToFlow(parsed.definition)
    return {
      nodes: nodes as unknown as Node[],
      edges: edges as unknown as Edge[],
    }
  }, [parsed.definition])

  const containerStyle = { height: typeof height === 'number' ? `${height}px` : height }

  if (shouldFetch && !canView) {
    return (
      <div style={containerStyle} className="rounded-md border border-surface-border bg-surface-card overflow-hidden">
        <PageState
          state="forbidden"
          title={t('common.unauthorizedTitle')}
          description={t('sd.flowViewerNoPermission', { defaultValue: 'Viewing Saga definitions requires sc:config:view permission.' })}
          compact
        />
      </div>
    )
  }

  if (shouldFetch && detailQuery.isLoading) {
    return (
      <div style={containerStyle} className="rounded-md border border-surface-border bg-surface-card overflow-hidden">
        <PageState state="loading" title={t('common.loadingTitle')} description={t('common.loadingDesc')} compact />
      </div>
    )
  }

  if (shouldFetch && detailQuery.isError) {
    return (
      <div style={containerStyle} className="rounded-md border border-surface-border bg-surface-card overflow-hidden">
        <PageState
          state="error"
          title={t('common.errorTitle')}
          description={formatSagaError(detailQuery.error, t, 'sd.loadFailed')}
          onRetry={() => void detailQuery.refetch()}
          compact
        />
      </div>
    )
  }

  if (parsed.error) {
    return (
      <div style={containerStyle} className="rounded-md border border-surface-border bg-surface-card overflow-hidden">
        <PageState
          state="error"
          title={t('sd.yamlParseFailed', { defaultValue: 'Definition YAML could not be parsed' })}
          description={parsed.error}
          compact
        />
      </div>
    )
  }

  if (!parsed.definition) {
    return (
      <div style={containerStyle} className="rounded-md border border-surface-border bg-surface-card overflow-hidden">
        <PageState
          state="empty"
          title={t('sd.noDefinitionTitle', { defaultValue: 'No Saga definition available' })}
          description={t('sd.noDefinitionDesc', { defaultValue: 'Select a saga definition or provide YAML to preview its flow.' })}
          compact
        />
      </div>
    )
  }

  const steps = parsed.definition.steps || []
  const status = detail?.status
  const versionNumber = detail?.version ?? detail?.latestVersion
  const metadataVersion = parsed.definition.version

  return (
    <div
      style={containerStyle}
      className="relative rounded-md border border-surface-border overflow-hidden bg-surface-card"
      role="region"
      aria-label={t('sd.flowViewerLabel', {
        type: parsed.definition.type || sagaType || 'saga',
        defaultValue: 'Saga flow preview for {{type}}',
      })}
    >
      <div className="sr-only">
        <p>
          {t('sd.flowViewerSummary', {
            count: steps.length,
            defaultValue: 'Read-only flow with {{count}} business step(s). Step order: ',
          })}
          {steps.map((step) => step.name || step.id).join(' → ') || '—'}
        </p>
      </div>

      <div className="absolute top-2 left-2 z-10 flex flex-wrap items-center gap-1.5 pointer-events-none max-w-[calc(100%-1rem)]">
        {typeof versionNumber === 'number' && (
          <Badge tone="default" size="sm">v{versionNumber}</Badge>
        )}
        {metadataVersion && (
          <Badge tone="default" size="sm">{t('sd.metadataVersionShort', { version: metadataVersion, defaultValue: 'meta {{version}}' })}</Badge>
        )}
        {status && (
          <StatusBadge tone={sagaStatusTone(status)} label={sagaStatusLabel(status, t)} size="sm" />
        )}
        {detail?.runtimeSource && (
          <Badge tone="info" size="sm" className="max-w-[220px] truncate">{detail.runtimeSource}</Badge>
        )}
      </div>

      <ReactFlow
        nodes={flow.nodes}
        edges={flow.edges}
        nodeTypes={nodeTypes}
        fitView
        fitViewOptions={{ padding: 0.2 }}
        nodesDraggable={false}
        nodesConnectable={false}
        edgesFocusable={false}
        edgesReconnectable={false}
        elementsSelectable={false}
        panOnDrag
        zoomOnScroll
        zoomOnPinch
        attributionPosition="bottom-left"
      >
        <Background gap={16} size={1} color="rgb(var(--surface-border))" />
        <Controls
          showInteractive={false}
          className="[&>button]:!bg-surface-card [&>button]:!border-surface-border [&>button]:!text-surface-ink"
        />
      </ReactFlow>
    </div>
  )
}
