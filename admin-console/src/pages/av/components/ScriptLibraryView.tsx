import { useState } from 'react'
import { Play, CheckCircle2, Clock, Lock, AlertTriangle, Code2, FileText } from 'lucide-react'
import Card from '@/components/ui/Card'
import Badge from '@/components/ui/Badge'
import Button from '@/components/ui/Button'

const scripts = [
  {
    id: 'S1',
    title: 'A Full Order Lifecycle',
    gates: ['G2'],
    mode: 'demo',
    fixtures: 'order-lifecycle-full',
    steps: 8,
    narrate: 'Order acceptance → risk review → manual approval → payment → handoff → delivery → reconciliation',
    status: 'ready' as const,
  },
  {
    id: 'S2',
    title: 'Adapter Boundary Gallery',
    gates: ['G2'],
    mode: 'demo',
    fixtures: 'adapter-boundary',
    steps: 5,
    narrate: 'Weight switching → rerouting → rollback; mapping gray release 1%→100%',
    status: 'ready' as const,
  },
  {
    id: 'S3',
    title: 'Decoupling & Blast Radius',
    gates: ['G2'],
    mode: 'demo',
    fixtures: 'dependency-graph',
    steps: 4,
    narrate: 'Select payment → highlight all upstream/downstream; contract CI gate demonstration',
    status: 'ready' as const,
  },
  {
    id: 'S4',
    title: 'Governance Theater',
    gates: ['G2'],
    mode: 'demo',
    fixtures: 'governance-audit',
    steps: 6,
    narrate: 'Self-approval interception; full evidence chain replay of one plaintext view',
    status: 'ready' as const,
  },
  {
    id: 'S5',
    title: 'Resilience Live',
    gates: ['G3'],
    mode: 'sandbox-troubleshoot',
    fixtures: 'chaos-redis',
    steps: 5,
    narrate: 'Disconnect Redis → inventory read-only degradation banner → recovery → banner disappears',
    status: 'pending' as const,
  },
  {
    id: 'S6',
    title: 'Before & After Comparison',
    gates: ['G3'],
    mode: 'demo',
    fixtures: 'theater-baseline',
    steps: 3,
    narrate: 'Review meeting main narrative page: old 5 diagrams vs new architecture + metrics',
    status: 'ready' as const,
  },
]

const envGate: string = 'G2'

function yamlForScript(s: typeof scripts[0]): string {
  return `# contracts/av-scripts/${s.id.toLowerCase()}.yaml
id: ${s.id}
title: ${s.title}
gates: [${s.gates.join(', ')}]
mode: ${s.mode}
fixtures: ${s.fixtures}
steps:
${Array.from({ length: s.steps }).map((_, i) => `  - action: step_${i + 1}\n    assert: ok\n    narrate: "Step ${i + 1}"`).join('\n')}`
}

function gateCheck(scriptGates: string[]): { ok: boolean; msg: string } {
  const required: string = scriptGates[0] || ''
  const envLevel = envGate === 'G3' ? 3 : envGate === 'G2' ? 2 : 1
  const reqLevel = required === 'G3' ? 3 : required === 'G2' ? 2 : 1
  if (envLevel >= reqLevel) return { ok: true, msg: `Gate check passed (env=${envGate} >= required=${required})` }
  return { ok: false, msg: `Gate check BLOCKED: env=${envGate} < required=${required}` }
}

export default function ScriptLibraryView() {
  const [running, setRunning] = useState<string | null>(null)
  const [expandedId, setExpandedId] = useState<string | null>(null)

  const handlePlay = (s: typeof scripts[0]) => {
    const check = gateCheck(s.gates)
    if (!check.ok) {
      alert(check.msg)
      return
    }
    setRunning(s.id)
    setTimeout(() => setRunning(null), 2000)
  }

  return (
    <div className="space-y-6">
      <div>
        <h2 className="text-lg font-semibold text-slate-800">Script Library</h2>
        <p className="text-sm text-slate-500 mt-1">Pre-built demonstration scripts with gate metadata and fixture binding</p>
      </div>

      <div className="grid grid-cols-1 lg:grid-cols-2 gap-4">
        {scripts.map(s => (
          <Card key={s.id} className={s.status === 'pending' ? 'opacity-70' : ''}>
            <div className="flex items-start justify-between mb-3">
              <div className="flex items-center gap-2">
                <span className="text-xs font-mono text-slate-400">{s.id}</span>
                <h3 className="text-sm font-semibold text-slate-800">{s.title}</h3>
              </div>
              <div className="flex items-center gap-1.5">
                <Badge tone={s.mode === 'demo' ? 'info' : 'warning'}>{s.mode}</Badge>
                <Badge tone={s.status === 'ready' ? 'success' : 'default'}>{s.status}</Badge>
              </div>
            </div>

            <p className="text-xs text-slate-500 mb-3">{s.narrate}</p>

            <div className="flex items-center gap-4 text-xs text-slate-400 mb-3">
              <span className="flex items-center gap-1"><Clock className="w-3 h-3" />{s.steps} steps</span>
              <span className="flex items-center gap-1"><Lock className="w-3 h-3" />Gate {s.gates.join(', ')}</span>
              <span className="flex items-center gap-1"><CheckCircle2 className="w-3 h-3" />{s.fixtures}</span>
            </div>

            <div className="flex items-center justify-between">
              {s.status === 'pending' ? (
                <div className="flex items-center gap-1.5 text-xs text-amber-600">
                  <AlertTriangle className="w-3 h-3" />
                  <span>Requires G3 gate</span>
                </div>
              ) : (
                <div className="text-xs text-slate-400">CI checks gate before playback</div>
              )}
              <div className="flex items-center gap-2">
                <button
                  onClick={() => setExpandedId(expandedId === s.id ? null : s.id)}
                  className="text-xs text-slate-500 hover:text-slate-700 flex items-center gap-0.5"
                >
                  <Code2 className="w-3 h-3" />
                  {expandedId === s.id ? 'Hide YAML' : 'YAML'}
                </button>
                <Button
                  size="sm"
                  disabled={s.status !== 'ready' || running === s.id}
                  onClick={() => handlePlay(s)}
                >
                {running === s.id ? (
                  <span className="flex items-center gap-1"><Clock className="w-3 h-3 animate-spin" />Running...</span>
                ) : (
                  <span className="flex items-center gap-1"><Play className="w-3 h-3" />Play</span>
                )}
              </Button>
              </div>
            </div>
            {expandedId === s.id && (
              <div className="mt-3 pt-3 border-t border-slate-100">
                <div className="flex items-center justify-between mb-1">
                  <span className="text-xs font-medium text-slate-500 flex items-center gap-1"><FileText className="w-3 h-3" />Script YAML</span>
                  {(() => {
                    const check = gateCheck(s.gates)
                    return <Badge tone={check.ok ? 'success' : 'danger'}>{check.msg}</Badge>
                  })()}
                </div>
                <pre className="text-[10px] bg-slate-100 p-2 rounded overflow-x-auto text-slate-600 font-mono">{yamlForScript(s)}</pre>
              </div>
            )}
          </Card>
        ))}
      </div>
    </div>
  )
}
