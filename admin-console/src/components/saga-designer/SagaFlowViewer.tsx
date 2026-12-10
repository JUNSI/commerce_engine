// @ts-nocheck
import { useState, useEffect, useMemo } from 'react'
import {
  ReactFlow,
  Background,
  Controls,
  type Node,
  type Edge,
} from '@xyflow/react'
import '@xyflow/react/dist/style.css'
import type { SagaDefinition } from '@/types/saga'
import { parseSagaYaml, definitionToFlow } from '@/utils/sagaYaml'
import { nodeTypes } from '@/components/saga-designer/SagaNodes'

interface SagaFlowViewerProps {
  yaml?: string
  definition?: SagaDefinition
  sagaType?: string
  height?: number | string
}

export default function SagaFlowViewer({ yaml, definition, sagaType, height = 300 }: SagaFlowViewerProps) {
  const [nodes, setNodes] = useState<Node[]>([])
  const [edges, setEdges] = useState<Edge[]>([])

  const def = useMemo(() => {
    if (definition) return definition
    if (yaml) {
      const { definition: parsed } = parseSagaYaml(yaml)
      return parsed
    }
    return null
  }, [yaml, definition])

  useEffect(() => {
    if (def) {
      const { nodes: flowNodes, edges: flowEdges } = definitionToFlow(def)
      setNodes(flowNodes as any)
      setEdges(flowEdges as any)
    }
  }, [def])

  useEffect(() => {
    if (sagaType && !yaml && !definition) {
      fetch(`/saga-definitions/${sagaType}.yaml`)
        .then(r => {
          if (!r.ok) throw new Error(`Saga definition not found: ${sagaType}`)
          return r.text()
        })
        .then(text => {
          const { definition: parsed } = parseSagaYaml(text)
          if (parsed) {
            const { nodes: flowNodes, edges: flowEdges } = definitionToFlow(parsed)
            setNodes(flowNodes as any)
            setEdges(flowEdges as any)
          }
        })
        .catch(() => {
          setNodes([])
          setEdges([])
        })
    }
  }, [sagaType, yaml, definition])

  if (!def && !sagaType) {
    return (
      <div className="flex items-center justify-center h-full text-sm text-slate-400 bg-slate-50 rounded-lg border border-slate-200">
        No saga definition provided
      </div>
    )
  }

  return (
    <div style={{ height }} className="rounded-lg border border-slate-200 overflow-hidden">
      <ReactFlow
        nodes={nodes}
        edges={edges}
        nodeTypes={nodeTypes}
        fitView
        fitViewOptions={{ padding: 0.15 }}
        nodesDraggable={false}
        nodesConnectable={false}
        edgesUpdatable={false}
        panOnDrag
        zoomOnScroll
        zoomOnPinch
        attributionPosition="bottom-left"
      >
        <Background gap={16} size={1} color="#e2e8f0" />
        <Controls showInteractive={false} />
      </ReactFlow>
    </div>
  )
}
