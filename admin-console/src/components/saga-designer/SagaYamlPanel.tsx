import { useCallback } from 'react'
import { useTranslation } from 'react-i18next'
import Editor from '@monaco-editor/react'
import { AlertCircle, CheckCircle2, AlertTriangle } from 'lucide-react'
import type { SagaValidationIssue } from '@/types/saga'
import { useTheme } from '@/hooks/useTheme'
import { formatSagaIssue } from './sagaMeta'

interface Props {
  yamlText: string
  yamlError: string | null
  issues?: SagaValidationIssue[]
  onChangeYaml: (yaml: string) => void
  readOnly?: boolean
}

export default function SagaYamlPanel({ yamlText, yamlError, issues = [], onChangeYaml, readOnly }: Props) {
  const { t } = useTranslation()
  const { isDark } = useTheme()

  const handleEditorChange = useCallback(
    (value: string | undefined) => {
      if (value === undefined) return
      onChangeYaml(value)
    },
    [onChangeYaml],
  )

  return (
    <div className="h-full flex flex-col min-h-0">
      <div className="flex flex-wrap items-center justify-between gap-2 px-3 py-2 border-b border-surface-border bg-surface-subtle shrink-0">
        <span className="text-xs font-medium text-surface-secondary">{t('sd.yamlEditor')}</span>
        {yamlError ? (
          <span className="text-[11px] text-status-error flex items-center gap-1 min-w-0" role="alert">
            <AlertCircle className="w-3.5 h-3.5 shrink-0" aria-hidden="true" />
            <span className="break-words">{yamlError}</span>
          </span>
        ) : issues.length > 0 ? (
          <span className="text-[11px] text-status-warning flex items-center gap-1">
            <AlertTriangle className="w-3.5 h-3.5" aria-hidden="true" />
            {t('sd.validationIssueCount', { count: issues.length, defaultValue: '{{count}} validation issue(s)' })}
          </span>
        ) : (
          <span className="text-[11px] text-status-success flex items-center gap-1">
            <CheckCircle2 className="w-3.5 h-3.5" aria-hidden="true" />
            {t('sd.yamlValid')}
          </span>
        )}
      </div>

      {!yamlError && issues.length > 0 && (
        <div className="max-h-32 overflow-y-auto border-b border-surface-border bg-surface-card px-3 py-2 space-y-1 shrink-0">
          {issues.slice(0, 8).map((issue, index) => (
            <div key={`${issue.field}-${issue.code}-${index}`} className="text-[11px] text-status-warning flex items-start gap-1.5">
              <AlertCircle className="w-3 h-3 mt-0.5 shrink-0" aria-hidden="true" />
              <span className="break-words">
                <span className="font-mono text-surface-muted">{issue.field}</span>: {formatSagaIssue(issue, t)}
              </span>
            </div>
          ))}
          {issues.length > 8 && (
            <div className="text-[11px] text-surface-muted">
              {t('sd.moreIssues', { count: issues.length - 8, defaultValue: '+{{count}} more issue(s)' })}
            </div>
          )}
        </div>
      )}

      <div className="flex-1 min-h-0">
        <Editor
          height="100%"
          language="yaml"
          value={yamlText}
          onChange={handleEditorChange}
          theme={isDark ? 'vs-dark' : 'vs'}
          options={{
            readOnly: readOnly ?? false,
            minimap: { enabled: false },
            lineNumbers: 'on',
            folding: true,
            scrollBeyondLastLine: false,
            wordWrap: 'on',
            tabSize: 2,
            fontSize: 13,
            automaticLayout: true,
            quickSuggestions: true,
            suggestOnTriggerCharacters: true,
          }}
        />
      </div>
    </div>
  )
}
