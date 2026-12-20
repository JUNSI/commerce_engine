import { useCallback, useEffect, useMemo, useRef, useState } from 'react'
import { useTranslation } from 'react-i18next'
import { useMutation, useQuery, useQueryClient } from '@tanstack/react-query'
import {
  AlertCircle,
  CheckCircle,
  Download,
  FileText,
  History,
  Lock,
  RotateCcw,
  Save,
} from 'lucide-react'
import Card from '@/components/ui/Card'
import Button from '@/components/ui/Button'
import Badge from '@/components/ui/Badge'
import TextArea from '@/components/ui/TextArea'
import Drawer from '@/components/ui/Drawer'
import Modal from '@/components/ui/Modal'
import PageState from '@/components/PageState'
import EmptyState from '@/components/EmptyState'
import { usePermission } from '@/hooks/usePermission'
import { serviceRegistryApi } from '@/services/api'
import { apiErrorMessage } from '@/utils/errors'
import { toast } from '@/utils/toast'
import { confirmDialog } from '@/utils/confirm'
import { formatDateTime } from '@/utils/format'
import {
  basename,
  computeLineDiff,
  formatBytes,
  safeSourcePath,
  unwrapList,
} from './utils'

interface YamlTabProps {
  onDirtyChange: (dirty: boolean) => void
}

type ValidationStatus = 'idle' | 'valid' | 'invalid' | 'error'

interface YamlPayload {
  yaml?: string
  path?: string
}

function backupTimestamp(backup: any): string {
  const raw = backup?.modifiedAt ?? backup?.timestamp
  const numeric = Number(raw)
  if (Number.isFinite(numeric) && numeric > 0) {
    return new Date(numeric).toISOString()
  }
  return ''
}

export default function YamlTab({ onDirtyChange }: YamlTabProps) {
  const { t } = useTranslation()
  const qc = useQueryClient()
  const canEdit = usePermission('sc:config:edit')

  const yamlQuery = useQuery({
    queryKey: ['service-registry-yaml'],
    queryFn: () => serviceRegistryApi.getDependenciesYaml(),
  })

  const [hydrated, setHydrated] = useState(false)
  const [yamlText, setYamlText] = useState('')
  const [savedYaml, setSavedYaml] = useState('')
  const [yamlPath, setYamlPath] = useState('')
  const [validationStatus, setValidationStatus] = useState<ValidationStatus>('idle')
  const [validatedText, setValidatedText] = useState<string | null>(null)
  const [yamlError, setYamlError] = useState<string | null>(null)
  const [saveModalOpen, setSaveModalOpen] = useState(false)
  const [saveError, setSaveError] = useState<string | null>(null)
  const [backupsOpen, setBackupsOpen] = useState(false)
  const [restoringFile, setRestoringFile] = useState<string | null>(null)

  const savedRef = useRef('')
  const yamlTextRef = useRef('')
  const initializedRef = useRef(false)
  const forceSyncRef = useRef(false)

  const dirty = canEdit && hydrated && yamlText !== savedYaml

  useEffect(() => {
    yamlTextRef.current = yamlText
  }, [yamlText])

  useEffect(() => {
    onDirtyChange(dirty)
  }, [dirty, onDirtyChange])

  useEffect(() => {
    if (!dirty) return
    const handler = (event: BeforeUnloadEvent) => {
      event.preventDefault()
      event.returnValue = ''
      return ''
    }
    window.addEventListener('beforeunload', handler)
    return () => window.removeEventListener('beforeunload', handler)
  }, [dirty])

  const applyServerYaml = useCallback((data: YamlPayload | undefined) => {
    if (!data) return
    const incoming = typeof data.yaml === 'string' ? data.yaml : ''
    initializedRef.current = true
    forceSyncRef.current = false
    savedRef.current = incoming
    yamlTextRef.current = incoming
    setYamlPath(String(data.path || ''))
    setSavedYaml(incoming)
    setYamlText(incoming)
    setValidationStatus('idle')
    setValidatedText(null)
    setYamlError(null)
    setSaveError(null)
    setHydrated(true)
  }, [])

  useEffect(() => {
    const data = yamlQuery.data
    if (!data) return
    if (!initializedRef.current || yamlTextRef.current === savedRef.current || forceSyncRef.current) {
      applyServerYaml(data)
    } else {
      setYamlPath(String(data.path || ''))
    }
  }, [yamlQuery.data, applyServerYaml])

  const invalidateRegistryQueries = () => {
    void qc.invalidateQueries({ queryKey: ['service-registry-services'] })
    void qc.invalidateQueries({ queryKey: ['service-registry-all-services'] })
    void qc.invalidateQueries({ queryKey: ['service-registry-dependencies'] })
    void qc.invalidateQueries({ queryKey: ['service-registry-all-dependencies'] })
    void qc.invalidateQueries({ queryKey: ['service-registry-backups'] })
  }

  const validateMut = useMutation({
    mutationFn: (yaml: string) => serviceRegistryApi.validateDependenciesYaml(yaml),
    onSuccess: (res, submitted) => {
      if (yamlTextRef.current !== submitted) return
      if (res?.valid) {
        setValidationStatus('valid')
        setValidatedText(submitted)
        setYamlError(null)
        toast.success(t('common.yamlValidationPassed', { defaultValue: 'YAML validation passed' }))
      } else {
        setValidationStatus('invalid')
        setValidatedText(null)
        const message = res?.message || t('common.validationFailed', { defaultValue: 'Validation failed' })
        setYamlError(message)
        toast.error(message)
      }
    },
    onError: (error, submitted) => {
      if (yamlTextRef.current !== submitted) return
      setValidationStatus('error')
      setValidatedText(null)
      const message = apiErrorMessage(error, t, 'sc.actionFailed')
      setYamlError(message)
      toast.error(message)
    },
  })

  const saveMut = useMutation({
    mutationFn: (yaml: string) => serviceRegistryApi.saveDependenciesYaml(yaml),
    onSuccess: (_res, submitted) => {
      savedRef.current = submitted
      setSavedYaml(submitted)
      setValidationStatus('idle')
      setValidatedText(null)
      setSaveModalOpen(false)
      setSaveError(null)
      qc.setQueryData(['service-registry-yaml'], (old: any) => ({
        ...(old || {}),
        yaml: submitted,
        path: old?.path ?? yamlPath,
      }))
      invalidateRegistryQueries()
      toast.success(t('common.yamlSaved', { defaultValue: 'dependencies.yaml saved' }))
    },
    onError: (error) => {
      const message = apiErrorMessage(error, t, 'sc.actionFailed')
      setSaveError(message)
      toast.error(message)
    },
  })

  const backupsQuery = useQuery({
    queryKey: ['service-registry-backups'],
    queryFn: () => serviceRegistryApi.listBackups(),
    enabled: backupsOpen,
  })
  const backups = useMemo<any[]>(() => unwrapList<any>(backupsQuery.data), [backupsQuery.data])

  const restoreMut = useMutation({
    mutationFn: (fileName: string) => serviceRegistryApi.restoreBackup(fileName),
    onMutate: (fileName) => {
      setRestoringFile(fileName)
    },
    onSuccess: async () => {
      setRestoringFile(null)
      toast.success(t('sc.registry.yaml.restoreSuccess', { defaultValue: 'Backup restored' }))
      forceSyncRef.current = true
      try {
        const fresh = await yamlQuery.refetch()
        if (fresh.data && !fresh.error) {
          applyServerYaml(fresh.data)
        }
      } catch {
        // The query error state surfaces refetch failures; keep the current editor state.
      }
      invalidateRegistryQueries()
    },
    onError: (error) => {
      setRestoringFile(null)
      const message = `${t('sc.registry.yaml.restoreFailed', { defaultValue: 'Failed to restore backup' })}: ${apiErrorMessage(error, t, 'sc.actionFailed')}`
      toast.error(message)
    },
  })

  const sourceName = basename(yamlPath) || 'dependencies.yaml'
  const sourceDisplay = safeSourcePath(yamlPath)
  const isEmptyFile = hydrated && dirty === false && yamlText.length === 0
  const showInitialLoading = yamlQuery.isLoading || (Boolean(yamlQuery.data) && !hydrated)
  const showInitialError = yamlQuery.isError && !yamlQuery.data

  const canSave = canEdit
    && hydrated
    && dirty
    && validationStatus === 'valid'
    && validatedText === yamlText
    && !validateMut.isPending
    && !saveMut.isPending

  let saveDisabledReason: string | undefined
  if (canEdit && hydrated) {
    if (!dirty) {
      saveDisabledReason = t('sc.registry.yaml.noChanges', { defaultValue: 'No unsaved changes.' })
    } else if (validationStatus !== 'valid' || validatedText !== yamlText) {
      saveDisabledReason = t('sc.registry.yaml.saveRequiresValidation', {
        defaultValue: 'Validate the current content successfully before saving.',
      })
    }
  }

  const diff = useMemo(
    () => (saveModalOpen ? computeLineDiff(savedYaml, yamlText) : null),
    [saveModalOpen, savedYaml, yamlText],
  )
  const previewLines = useMemo(
    () => (diff ? diff.lines.filter((line) => line.kind !== 'same').slice(0, 80) : []),
    [diff],
  )

  const handleChange = (value: string) => {
    if (!canEdit) return
    setYamlText(value)
    yamlTextRef.current = value
    if (validationStatus !== 'idle' || validatedText !== null) {
      setValidationStatus('idle')
      setValidatedText(null)
    }
    if (yamlError) setYamlError(null)
    if (saveError) setSaveError(null)
  }

  const handleValidate = () => {
    if (!canEdit || !yamlText) return
    setValidationStatus('idle')
    setValidatedText(null)
    setYamlError(null)
    validateMut.mutate(yamlText)
  }

  const handleOpenSave = () => {
    if (!canSave) return
    setSaveError(null)
    setSaveModalOpen(true)
  }

  const handleExport = () => {
    const exportName = dirty
      ? sourceName.endsWith('.yaml')
        ? `${sourceName.slice(0, -5)}.draft.yaml`
        : `${sourceName}.draft.yaml`
      : sourceName
    const blob = new Blob([yamlText], { type: 'text/yaml;charset=utf-8' })
    const url = URL.createObjectURL(blob)
    const link = document.createElement('a')
    link.href = url
    link.download = exportName
    document.body.appendChild(link)
    link.click()
    document.body.removeChild(link)
    window.setTimeout(() => URL.revokeObjectURL(url), 0)
    toast.success(
      dirty
        ? t('sc.registry.yaml.exportDraft', {
            fileName: exportName,
            defaultValue: 'Exported current draft as {{fileName}}',
          })
        : t('common.yamlExported', { defaultValue: 'Exported dependencies.yaml' }),
    )
  }

  const handleRestore = (backup: any) => {
    const fileName = String(backup?.fileName || '')
    if (!fileName) return
    confirmDialog({
      title: t('sc.registry.yaml.restoreTitle', { defaultValue: 'Restore backup' }),
      content: t('sc.registry.yaml.restoreContent', {
        fileName,
        defaultValue: 'Restore {{fileName}}? Unsaved edits will be discarded.',
      }),
      okText: t('sc.registry.yaml.restore', { defaultValue: 'Restore' }),
      cancelText: t('common.cancel', { defaultValue: 'Cancel' }),
      okButtonProps: { danger: true },
      onOk: () => {
        restoreMut.mutate(fileName)
      },
    })
  }

  const readyForActions = hydrated && !showInitialLoading && !showInitialError

  const cardActions = readyForActions ? (
    <div className="flex w-full flex-wrap items-center gap-2 sm:w-auto">
      <Button size="sm" variant="secondary" onClick={() => setBackupsOpen(true)}>
        <History className="w-3.5 h-3.5" aria-hidden="true" />
        {t('sc.registry.yaml.backups', { defaultValue: 'Backups' })}
      </Button>
      <Button size="sm" variant="secondary" onClick={handleExport}>
        <Download className="w-3.5 h-3.5" aria-hidden="true" />
        {t('common.export', { defaultValue: 'Export' })}
      </Button>
      {canEdit ? (
        <>
          <Button
            size="sm"
            variant="secondary"
            loading={validateMut.isPending}
            disabled={!yamlText || saveMut.isPending}
            onClick={handleValidate}
          >
            <CheckCircle className="w-3.5 h-3.5" aria-hidden="true" />
            {t('sc.registry.yaml.validate', { defaultValue: 'Validate' })}
          </Button>
          <Button
            size="sm"
            loading={saveMut.isPending}
            disabled={!canSave}
            title={saveDisabledReason}
            aria-describedby="yaml-validation-status"
            onClick={handleOpenSave}
          >
            <Save className="w-3.5 h-3.5" aria-hidden="true" />
            {t('common.save', { defaultValue: 'Save' })}
          </Button>
        </>
      ) : (
        <Badge tone="info" size="md">
          <Lock className="w-3 h-3" aria-hidden="true" />
          {t('sc.registry.yaml.readOnlyBadge', { defaultValue: 'Read-only' })}
        </Badge>
      )}
    </div>
  ) : undefined

  const renderValidationBanner = () => {
    if (!canEdit) return null
    if (validationStatus === 'valid' && validatedText === yamlText) {
      return (
        <div
          id="yaml-validation-status"
          role="status"
          className="flex items-start gap-2 rounded-md border border-status-success-border bg-status-success-bg px-3 py-2 text-xs text-status-success"
        >
          <CheckCircle className="w-4 h-4 shrink-0 mt-0.5" aria-hidden="true" />
          <span>
            {t('sc.registry.yaml.validationResultValid', {
              defaultValue: 'Validation passed. You can save now.',
            })}
          </span>
        </div>
      )
    }
    if (validationStatus === 'invalid' || validationStatus === 'error') {
      return (
        <div
          id="yaml-validation-status"
          role="alert"
          className="flex items-start gap-2 rounded-md border border-status-error-border bg-status-error-bg px-3 py-2 text-xs text-status-error"
        >
          <AlertCircle className="w-4 h-4 shrink-0 mt-0.5" aria-hidden="true" />
          <div className="min-w-0">
            <div className="font-medium">
              {t('common.validationFailed', { defaultValue: 'Validation failed' })}
            </div>
            {yamlError && <p className="mt-1 break-words">{yamlError}</p>}
          </div>
        </div>
      )
    }
    return (
      <div
        id="yaml-validation-status"
        role="status"
        className="rounded-md border border-surface-border bg-surface-subtle px-3 py-2 text-xs text-surface-secondary"
      >
        {dirty
          ? t('sc.registry.yaml.saveRequiresValidation', {
              defaultValue: 'Validate the current content successfully before saving.',
            })
          : t('sc.registry.yaml.noChanges', { defaultValue: 'No unsaved changes.' })}
      </div>
    )
  }

  return (
    <>
      <Card
        title={
          <span className="inline-flex min-w-0 items-center gap-2">
            <FileText className="w-4 h-4 text-surface-muted shrink-0" aria-hidden="true" />
            <span className="break-all">{sourceName}</span>
          </span>
        }
        extra={cardActions}
      >
        {showInitialLoading ? (
          <PageState state="loading" compact />
        ) : showInitialError ? (
          <EmptyState
            variant="error"
            title={t('sc.registry.yaml.loadFailed', { defaultValue: 'Failed to load dependencies YAML' })}
            description={apiErrorMessage(yamlQuery.error, t, 'sc.loadFailed')}
            onRetry={() => void yamlQuery.refetch()}
            compact
          />
        ) : isEmptyFile ? (
          <EmptyState
            variant="empty"
            compact
            title={t('common.emptyTitle', { defaultValue: 'No data' })}
            description={t('sc.registry.yaml.emptyDesc', { defaultValue: 'The registry file is empty.' })}
          />
        ) : (
          <div className="space-y-3">
            <div className="flex flex-wrap items-center gap-2 text-xs text-surface-muted">
              <span className="break-all">
                {t('sc.registry.yaml.source', { defaultValue: 'Source' })}:{' '}
                <span className="font-mono text-surface-secondary">{sourceDisplay}</span>
              </span>
              {dirty && (
                <Badge tone="warning" size="sm">
                  {t('sc.registry.yaml.dirty', { defaultValue: 'Unsaved changes' })}
                </Badge>
              )}
              {canEdit && validationStatus === 'valid' && validatedText === yamlText && (
                <Badge tone="success" size="sm">
                  {t('sc.registry.yaml.validated', { defaultValue: 'Validated' })}
                </Badge>
              )}
            </div>

            {!canEdit && (
              <div
                id="yaml-readonly-notice"
                role="note"
                className="flex items-start gap-2 rounded-md border border-status-info-border bg-status-info-bg px-3 py-2 text-xs text-status-info"
              >
                <Lock className="w-4 h-4 shrink-0 mt-0.5" aria-hidden="true" />
                <span>
                  {t('sc.registry.yaml.readOnlyNotice', {
                    defaultValue: 'Read-only: you do not have permission to edit the dependency registry.',
                  })}
                </span>
              </div>
            )}

            {renderValidationBanner()}

            {yamlQuery.isError && hydrated && (
              <div
                role="status"
                className="rounded-md border border-status-warning-border bg-status-warning-bg px-3 py-2 text-xs text-status-warning"
              >
                {apiErrorMessage(yamlQuery.error, t, 'sc.loadFailed')}
              </div>
            )}

            <TextArea
              label={t('sc.registry.yaml.editorLabel', { defaultValue: 'Registry YAML content' })}
              value={yamlText}
              onChange={(event) => handleChange(event.target.value)}
              readOnly={!canEdit}
              aria-readonly={!canEdit || undefined}
              aria-describedby={canEdit ? 'yaml-validation-status' : 'yaml-readonly-notice'}
              aria-invalid={
                canEdit && (validationStatus === 'invalid' || validationStatus === 'error') ? true : undefined
              }
              spellCheck={false}
              rows={24}
              className="font-mono text-xs leading-relaxed read-only:bg-surface-subtle"
            />
          </div>
        )}
      </Card>

      <Modal
        open={saveModalOpen}
        title={t('sc.registry.yaml.saveTitle', { defaultValue: 'Save dependency registry' })}
        onClose={() => {
          if (saveMut.isPending) return
          setSaveModalOpen(false)
          setSaveError(null)
        }}
        size="xl"
        busy={saveMut.isPending}
        footer={
          <>
            <Button
              size="sm"
              variant="secondary"
              disabled={saveMut.isPending}
              onClick={() => {
                setSaveModalOpen(false)
                setSaveError(null)
              }}
            >
              {t('common.cancel', { defaultValue: 'Cancel' })}
            </Button>
            <Button
              size="sm"
              loading={saveMut.isPending}
              onClick={() => {
                setSaveError(null)
                saveMut.mutate(yamlText)
              }}
            >
              <Save className="w-3.5 h-3.5" aria-hidden="true" />
              {t('common.save', { defaultValue: 'Save' })}
            </Button>
          </>
        }
      >
        <div className="space-y-3">
          <div className="rounded-md border border-status-warning-border bg-status-warning-bg px-3 py-2 text-xs text-status-warning">
            {t('sc.registry.yaml.saveDesc', {
              defaultValue: 'This overwrites the registry file. A backup is created automatically.',
            })}
          </div>
          {diff && (
            <div className="text-xs text-surface-secondary">
              {t('sc.registry.yaml.changesSummary', {
                added: diff.added,
                removed: diff.removed,
                defaultValue: '{{added}} lines added, {{removed}} lines removed',
              })}
            </div>
          )}
          {previewLines.length > 0 ? (
            <pre className="max-h-64 overflow-auto rounded-md border border-surface-border bg-surface-subtle p-3 text-xs font-mono whitespace-pre-wrap break-all">
              {previewLines.map((line, index) => (
                <div
                  key={`${index}-${line.kind}`}
                  className={
                    line.kind === 'add'
                      ? 'text-status-success'
                      : line.kind === 'remove'
                        ? 'text-status-error'
                        : 'text-surface-muted'
                  }
                >
                  {line.kind === 'add' ? '+ ' : line.kind === 'remove' ? '- ' : '  '}
                  {line.text || ' '}
                </div>
              ))}
            </pre>
          ) : (
            <p className="text-xs text-surface-muted">
              {t('sc.registry.yaml.noChanges', { defaultValue: 'No unsaved changes.' })}
            </p>
          )}
          {saveError && (
            <div
              role="alert"
              className="rounded-md border border-status-error-border bg-status-error-bg px-3 py-2 text-xs text-status-error break-words"
            >
              {saveError}
            </div>
          )}
        </div>
      </Modal>

      <Drawer
        open={backupsOpen}
        onClose={() => setBackupsOpen(false)}
        title={t('sc.registry.yaml.backupsTitle', { defaultValue: 'Registry backups' })}
        description={t('sc.registry.yaml.backupsDesc', {
          defaultValue:
            'Restore a previous version of the dependency registry. A backup of the current file is kept before restoring.',
        })}
        width={520}
        footer={
          <Button size="sm" variant="secondary" onClick={() => setBackupsOpen(false)}>
            {t('common.close', { defaultValue: 'Close' })}
          </Button>
        }
      >
        {backupsQuery.isLoading ? (
          <PageState state="loading" compact />
        ) : backupsQuery.isError ? (
          <EmptyState
            variant="error"
            description={apiErrorMessage(backupsQuery.error, t, 'sc.loadFailed')}
            onRetry={() => void backupsQuery.refetch()}
            compact
          />
        ) : backups.length === 0 ? (
          <EmptyState
            variant="empty"
            compact
            title={t('sc.registry.yaml.backupsEmpty', { defaultValue: 'No backups available' })}
            description={t('sc.registry.yaml.backupsEmptyDesc', {
              defaultValue: 'Backups are created automatically when the registry is saved.',
            })}
          />
        ) : (
          <ul className="space-y-2">
            {backups.map((backup, index) => {
              const fileName = String(backup?.fileName || '')
              const timestamp = backupTimestamp(backup)
              const displayTime = timestamp
                ? formatDateTime(timestamp)
                : String(backup?.timestamp || '—')
              const isRestoring = restoringFile === fileName && restoreMut.isPending
              return (
                <li
                  key={fileName || `${index}`}
                  className="rounded-md border border-surface-border bg-surface-card p-3 flex flex-col sm:flex-row sm:items-center gap-2 justify-between"
                >
                  <div className="min-w-0 space-y-1">
                    <div className="font-mono text-xs text-surface-ink break-all">{fileName || '—'}</div>
                    <div className="flex flex-wrap gap-x-3 gap-y-1 text-xs text-surface-muted">
                      <span>{displayTime}</span>
                      <span>{formatBytes(backup?.size)}</span>
                    </div>
                  </div>
                  {canEdit && (
                    <Button
                      size="sm"
                      variant="secondary"
                      loading={isRestoring}
                      disabled={restoreMut.isPending}
                      onClick={() => handleRestore(backup)}
                    >
                      <RotateCcw className="w-3.5 h-3.5" aria-hidden="true" />
                      {t('sc.registry.yaml.restore', { defaultValue: 'Restore' })}
                    </Button>
                  )}
                </li>
              )
            })}
          </ul>
        )}
      </Drawer>
    </>
  )
}
