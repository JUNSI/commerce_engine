import { useEffect, useRef, useState } from 'react'
import { useTranslation } from 'react-i18next'
import { CheckCircle, Copy, FileCode, Play } from 'lucide-react'
import Card from '@/components/ui/Card'
import Badge from '@/components/ui/Badge'
import { copyTextToClipboard } from '@/components/business/trace/CopyButton'
import { LabNotice, SampleDataBadge } from './SampleData'

interface Script {
  id: string
  nameKey: string
  nameFallback: string
  language: string
  descriptionKey: string
  descriptionFallback: string
  tags: string[]
  code: string
}

// Safe, read-only illustrative references. No destructive SQL, wildcard
// deletes or unauthenticated internal curl commands are provided.
const MOCK_SCRIPTS: Script[] = [
  {
    id: 'SC-001',
    nameKey: 'av.labData.script001',
    nameFallback: 'Inspect order through admin gateway',
    language: 'http',
    descriptionKey: 'av.labData.script001Desc',
    descriptionFallback: 'Illustrative authenticated request through the console gateway; token and workspace scope entry required.',
    tags: ['order', 'read-only'],
    code: 'GET /admin/api/v1/orders?page=0&size=20\nAuthorization: Bearer <session-token>\nX-CE-Workspace-Id: <workspace-id>',
  },
  {
    id: 'SC-002',
    nameKey: 'av.labData.script002',
    nameFallback: 'Preview inventory cache keys (staging only)',
    language: 'redis',
    descriptionKey: 'av.labData.script002Desc',
    descriptionFallback: 'Read-only cursor scan example for staging. Never run wildcard DELETE or KEYS in production.',
    tags: ['inventory', 'read-only'],
    code: 'SCAN 0 MATCH inventory:* COUNT 100\n# Read-only preview. Do not use wildcard DELETE in production.',
  },
  {
    id: 'SC-003',
    nameKey: 'av.labData.script003',
    nameFallback: 'Inspect unprocessed outbox events',
    language: 'sql',
    descriptionKey: 'av.labData.script003Desc',
    descriptionFallback: 'Bounded read-only query. Do not reset already processed outbox rows in bulk.',
    tags: ['outbox', 'read-only'],
    code: 'SELECT id, event_type, created_at\nFROM outbox_events\nWHERE processed_at IS NULL\nORDER BY created_at ASC\nLIMIT 20;',
  },
]

export default function ScriptLibraryView() {
  const { t } = useTranslation()
  const [copied, setCopied] = useState<string | null>(null)
  const [copyFailed, setCopyFailed] = useState<string | null>(null)
  const timerRef = useRef<number | null>(null)

  useEffect(() => () => {
    if (timerRef.current !== null) window.clearTimeout(timerRef.current)
  }, [])

  const handleCopy = (id: string, code: string) => {
    if (timerRef.current !== null) window.clearTimeout(timerRef.current)
    void copyTextToClipboard(code)
      .then(() => {
        setCopyFailed(null)
        setCopied(id)
        timerRef.current = window.setTimeout(() => setCopied(null), 2000)
      })
      .catch(() => {
        setCopied(null)
        setCopyFailed(id)
        timerRef.current = window.setTimeout(() => setCopyFailed(null), 2000)
      })
  }

  return (
    <div className="space-y-4 sm:space-y-6 min-w-0">
      <LabNotice
        description={t('av.lab.scriptsNotice', {
          defaultValue: 'Script library is a read-only reference of safe sample snippets. Remote execution requires a secure job runner and is not connected; the Run action stays disabled.',
        })}
      />

      <Card
        title={t('av.scriptsTitle', { defaultValue: 'Script Library' })}
        extra={<SampleDataBadge />}
      >
        <div className="space-y-4">
          {MOCK_SCRIPTS.map((script) => (
            <div key={script.id} className="p-3 sm:p-4 bg-surface-subtle rounded-md border border-surface-border">
              <div className="flex flex-col gap-3 sm:flex-row sm:items-start sm:justify-between">
                <div className="min-w-0">
                  <div className="flex flex-wrap items-center gap-2">
                    <FileCode className="w-4 h-4 text-surface-muted shrink-0" aria-hidden="true" />
                    <span className="text-sm font-medium text-surface-ink break-words">
                      {t(script.nameKey, { defaultValue: script.nameFallback })}
                    </span>
                    <Badge tone="default" size="sm">{script.language}</Badge>
                    <SampleDataBadge />
                  </div>
                  <p className="text-xs text-surface-secondary mt-1 break-words">
                    {t(script.descriptionKey, { defaultValue: script.descriptionFallback })}
                  </p>
                </div>
                <div className="flex flex-wrap items-center gap-2 shrink-0">
                  <button
                    type="button"
                    onClick={() => handleCopy(script.id, script.code)}
                    aria-label={t('av.lab.copySample', { defaultValue: 'Copy sample snippet' })}
                    className="inline-flex items-center gap-1.5 min-h-[36px] px-3 py-1.5 rounded-md border border-surface-border bg-surface-card text-xs font-medium text-surface-ink hover:bg-surface-subtle focus:outline-none focus-visible:ring-2 focus-visible:ring-status-info/50"
                  >
                    {copied === script.id ? (
                      <CheckCircle className="w-3.5 h-3.5 text-status-success" aria-hidden="true" />
                    ) : (
                      <Copy className="w-3.5 h-3.5" aria-hidden="true" />
                    )}
                    {copied === script.id
                      ? t('common.copied')
                      : copyFailed === script.id
                        ? t('trace.copyFailed', { defaultValue: 'Copy failed' })
                        : t('common.copy')}
                  </button>
                  <button
                    type="button"
                    disabled
                    title={t('av.lab.scriptsRunDisabled', { defaultValue: 'Remote script execution is not available' })}
                    className="inline-flex items-center gap-1.5 min-h-[36px] px-3 py-1.5 rounded-md border border-surface-border bg-surface-card text-xs font-medium text-surface-muted opacity-70 cursor-not-allowed"
                  >
                    <Play className="w-3.5 h-3.5" aria-hidden="true" />
                    {t('av.lab.runDisabled', { defaultValue: 'Run (disabled)' })}
                  </button>
                  <span className="text-xs text-surface-muted sm:max-w-[180px]">
                    {t('av.lab.scriptsRunDisabled', { defaultValue: 'Remote script execution is not available' })}
                  </span>
                </div>
              </div>
              <span className="sr-only" role="status" aria-live="polite">
                {copied === script.id ? t('common.copied') : ''}
              </span>
              <div className="flex flex-wrap gap-1 mt-2">
                {script.tags.map((tag) => (
                  <Badge key={tag} tone="default" size="sm">{tag}</Badge>
                ))}
              </div>
              <pre className="mt-2 bg-surface-card border border-surface-border text-surface-ink p-3 rounded-md text-xs overflow-x-auto font-mono whitespace-pre">
                {script.code}
              </pre>
            </div>
          ))}
        </div>
      </Card>
    </div>
  )
}
