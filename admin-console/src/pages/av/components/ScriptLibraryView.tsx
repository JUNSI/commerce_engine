import { useState } from 'react'
import { useTranslation } from 'react-i18next'
import { FileCode, Copy, CheckCircle, Play, Construction } from 'lucide-react'
import Card from '@/components/ui/Card'
import Badge from '@/components/ui/Badge'
import Button from '@/components/ui/Button'

interface Script {
  id: string
  name: string
  language: string
  description: string
  tags: string[]
  code: string
}

const MOCK_SCRIPTS: Script[] = [
  {
    id: 'SC-001',
    name: 'Check order consistency',
    language: 'bash',
    description: 'Verifies order totals match line items across services',
    tags: ['order', 'validation'],
    code: '#!/bin/bash\ncurl -s http://order-service:8080/api/v1/orders | jq ".data[] | {no,total,lines}"',
  },
  {
    id: 'SC-002',
    name: 'Reset inventory cache',
    language: 'python',
    description: 'Clears Redis inventory cache and warms from DB',
    tags: ['inventory', 'cache'],
    code: 'import redis\nr = redis.Redis()\nr.delete("inventory:*")\nprint("Cache cleared")',
  },
  {
    id: 'SC-003',
    name: 'Replay outbox events',
    language: 'sql',
    description: 'Marks stuck outbox events for reprocessing',
    tags: ['outbox', 'recovery'],
    code: "UPDATE outbox_events SET processed_at = NULL WHERE processed_at IS NOT NULL AND created_at < NOW() - INTERVAL 1 DAY;",
  },
]

export default function ScriptLibraryView() {
  const { t } = useTranslation()
  const [scripts] = useState<Script[]>(MOCK_SCRIPTS)
  const [copied, setCopied] = useState<string | null>(null)

  const handleCopy = (id: string, code: string) => {
    navigator.clipboard.writeText(code)
    setCopied(id)
    setTimeout(() => setCopied(null), 2000)
  }

  return (
    <div className="space-y-6">
      <div className="flex items-center gap-2 p-3 bg-amber-50 border border-amber-200 rounded-lg text-amber-800 text-sm">
        <Construction className="w-4 h-4 flex-shrink-0" />
        <span>Script library is a read-only reference. Remote execution requires a secure job runner (e.g., Argo Workflows). Planned for Phase 2.</span>
      </div>

      <Card title={t('av.scriptsTitle') || 'Script Library'}>
        <div className="space-y-4">
          {scripts.map(script => (
            <div key={script.id} className="p-4 bg-slate-50 rounded-lg border border-slate-200">
              <div className="flex items-center justify-between mb-2">
                <div className="flex items-center gap-2">
                  <FileCode className="w-4 h-4 text-slate-500" />
                  <span className="font-medium text-slate-800">{script.name}</span>
                  <Badge tone="default">{script.language}</Badge>
                </div>
                <div className="flex gap-2">
                  <Button size="sm" variant="ghost" onClick={() => handleCopy(script.id, script.code)}>
                    {copied === script.id ? <CheckCircle className="w-3 h-3 mr-1 text-emerald-600" /> : <Copy className="w-3 h-3 mr-1" />}
                    {copied === script.id ? 'Copied' : 'Copy'}
                  </Button>
                  <Button size="sm" disabled title="Remote execution not available"><Play className="w-3 h-3 mr-1" />Run</Button>
                </div>
              </div>
              <p className="text-sm text-slate-500 mb-2">{script.description}</p>
              <div className="flex gap-1 mb-2">
                {script.tags.map(tag => <Badge key={tag} tone="default" size="sm">{tag}</Badge>)}
              </div>
              <pre className="bg-slate-800 text-slate-200 p-3 rounded text-xs overflow-x-auto font-mono">{script.code}</pre>
            </div>
          ))}
        </div>
      </Card>
    </div>
  )
}
