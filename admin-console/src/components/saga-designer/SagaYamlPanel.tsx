// @ts-nocheck
import { useCallback, useRef } from 'react'
import { useTranslation } from 'react-i18next'
import Editor from '@monaco-editor/react'
import type { SagaDefinition } from '@/types/saga'
import { stringifySagaYaml, parseSagaYaml } from '@/utils/sagaYaml'

interface Props {
  definition: SagaDefinition
  yamlError: string | null
  onChangeYaml: (yaml: string) => void
  readOnly?: boolean
}

export default function SagaYamlPanel({ definition, yamlError, onChangeYaml, readOnly }: Props) {
  const { t } = useTranslation()
  const editorRef = useRef<any>(null)

  const yamlText = stringifySagaYaml(definition)

  const handleEditorChange = useCallback(
    (value: string | undefined) => {
      if (value === undefined) return
      onChangeYaml(value)
    },
    [onChangeYaml]
  )

  const handleEditorDidMount = (editor: any) => {
    editorRef.current = editor
  }

  return (
    <div className="h-full flex flex-col">
      <div className="flex items-center justify-between px-3 py-2 border-b border-slate-200 bg-slate-50">
        <span className="text-xs font-medium text-slate-600">{t('sd.yamlEditor')}</span>
        {yamlError ? (
          <span className="text-[10px] text-red-600 flex items-center gap-1">
            <span className="w-1.5 h-1.5 rounded-full bg-red-500" />
            {yamlError}
          </span>
        ) : (
          <span className="text-[10px] text-emerald-600 flex items-center gap-1">
            <span className="w-1.5 h-1.5 rounded-full bg-emerald-500" />
            {t('sd.yamlValid')}
          </span>
        )}
      </div>

      <div className="flex-1 min-h-0">
        <Editor
          height="100%"
          language="yaml"
          value={yamlText}
          onChange={handleEditorChange}
          onMount={handleEditorDidMount}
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
          theme="vs"
        />
      </div>
    </div>
  )
}
