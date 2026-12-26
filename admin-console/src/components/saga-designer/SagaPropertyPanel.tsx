import { useEffect, useId, useMemo, useState } from 'react'
import { useTranslation } from 'react-i18next'
import { AlertCircle, Plus, Trash2, Info } from 'lucide-react'
import type { SagaDefinition, SagaStep, SagaValidationIssue } from '@/types/saga'
import { SAGA_STEP_TYPES } from '@/types/saga'
import {
  SAGA_CONTROL_TARGETS,
  formatSagaIssue,
  getSagaActionSuggestions,
  sagaStatusLabel,
  sagaStatusTone,
  type TranslateFn,
} from './sagaMeta'
import Input from '@/components/ui/Input'
import Select from '@/components/ui/Select'
import TextArea from '@/components/ui/TextArea'
import Button from '@/components/ui/Button'
import Badge from '@/components/ui/Badge'
import StatusBadge from '@/components/ui/StatusBadge'
import IconButton from '@/components/ui/IconButton'

export interface SagaGovernanceSummary {
  version?: number | null
  status?: string | null
  activeVersion?: number | null
  latestVersion?: number | null
  runtimeSource?: string | null
  createdBy?: string | null
  updatedBy?: string | null
  updatedAt?: string | null
  activeYamlAvailable?: boolean
  onLoadActiveBaseline?: () => void
}

interface Props {
  step: SagaStep | null
  definition: SagaDefinition
  governance?: SagaGovernanceSummary
  onChangeStep: (step: SagaStep) => void
  onChangeDefinition: (def: SagaDefinition) => void
  onDeleteStep: (stepId: string) => void
  onSelectStep?: (stepId: string) => void
  issues: SagaValidationIssue[]
  serviceOptions?: string[]
  expectedType?: string
  readOnly?: boolean
}

function issuesForDefinition(issues: SagaValidationIssue[]): SagaValidationIssue[] {
  return issues.filter((issue) => !issue.field.startsWith('steps['))
}

function issuesForStep(issues: SagaValidationIssue[], stepId: string, stepIndex: number): Array<{ issue: SagaValidationIssue; field: string }> {
  const result: Array<{ issue: SagaValidationIssue; field: string }> = []
  const prefix = `steps[${stepIndex}]`
  issues.forEach((issue) => {
    if (issue.field === prefix) {
      result.push({ issue, field: '' })
      return
    }
    if (issue.field.startsWith(`${prefix}.`)) {
      result.push({ issue, field: issue.field.slice(prefix.length + 1) })
      return
    }
    if (issue.stepIndex === stepIndex && issue.stepId === stepId && issue.field === 'steps') {
      result.push({ issue, field: '' })
    }
  })
  return result
}

function fieldError(
  entries: Array<{ issue: SagaValidationIssue; field: string }>,
  fieldPrefix: string,
  t: TranslateFn,
): string | undefined {
  const matches = entries.filter(({ field }) => field === fieldPrefix || field.startsWith(`${fieldPrefix}.`))
  if (matches.length === 0) return undefined
  return matches.map(({ issue }) => formatSagaIssue(issue, t)).join('; ')
}

export default function SagaPropertyPanel({
  step,
  definition,
  governance,
  onChangeStep,
  onChangeDefinition,
  onDeleteStep,
  onSelectStep,
  issues,
  serviceOptions = [],
  expectedType,
  readOnly = false,
}: Props) {
  const { t } = useTranslation()
  const [onResultKey, setOnResultKey] = useState('')
  const [onResultValue, setOnResultValue] = useState('')
  const [onResultError, setOnResultError] = useState<string | null>(null)
  const [activeTab, setActiveTab] = useState<'definition' | 'step'>('definition')

  const stepId = step?.id
  useEffect(() => {
    setOnResultKey('')
    setOnResultValue('')
    setOnResultError(null)
    if (stepId) setActiveTab('step')
  }, [stepId])

  const definitionIssues = useMemo(() => issuesForDefinition(issues), [issues])
  const stepIndex = step ? definition.steps.findIndex((item) => item.id === step.id) : -1
  const stepEntries = useMemo(
    () => (step && stepIndex >= 0 ? issuesForStep(issues, step.id, stepIndex) : []),
    [issues, step, stepIndex],
  )
  const stepIssueCount = stepEntries.length
  const definitionIssueCount = definitionIssues.length

  return (
    <div className="h-full flex flex-col min-h-0">
      <div className="flex border-b border-surface-border shrink-0" role="tablist" aria-label={t('sd.properties')}>
        <button
          type="button"
          role="tab"
          id="saga-prop-tab-definition"
          aria-selected={activeTab === 'definition'}
          aria-controls="saga-prop-panel-definition"
          onClick={() => setActiveTab('definition')}
          className={`flex-1 min-h-[40px] px-3 py-2 text-xs font-medium transition-colors focus:outline-none focus-visible:ring-2 focus-visible:ring-inset focus-visible:ring-status-info/50 ${
            activeTab === 'definition'
              ? 'text-status-info border-b-2 border-primary-500'
              : 'text-surface-secondary hover:text-surface-ink'
          }`}
        >
          {t('sd.sagaProperties')}
          {definitionIssueCount > 0 && (
            <span className="ml-1 inline-flex items-center justify-center min-w-4 h-4 px-1 rounded-full bg-status-error-solid text-white text-xs">
              {definitionIssueCount}
            </span>
          )}
        </button>
        <button
          type="button"
          role="tab"
          id="saga-prop-tab-step"
          aria-selected={activeTab === 'step'}
          aria-controls="saga-prop-panel-step"
          onClick={() => setActiveTab('step')}
          className={`flex-1 min-h-[40px] px-3 py-2 text-xs font-medium transition-colors focus:outline-none focus-visible:ring-2 focus-visible:ring-inset focus-visible:ring-status-info/50 ${
            activeTab === 'step'
              ? 'text-status-info border-b-2 border-primary-500'
              : 'text-surface-secondary hover:text-surface-ink'
          }`}
        >
          {t('sd.stepProperties')}
          {stepIssueCount > 0 && (
            <span className="ml-1 inline-flex items-center justify-center min-w-4 h-4 px-1 rounded-full bg-status-error-solid text-white text-xs">
              {stepIssueCount}
            </span>
          )}
        </button>
      </div>

      <div className="flex-1 min-h-0 overflow-y-auto p-4">
        {activeTab === 'definition' && (
          <div role="tabpanel" id="saga-prop-panel-definition" aria-labelledby="saga-prop-tab-definition">
            <DefinitionForm
              definition={definition}
              governance={governance}
              issues={definitionIssues}
              onSelectStep={onSelectStep}
              onChange={onChangeDefinition}
              expectedType={expectedType}
              readOnly={readOnly}
            />
          </div>
        )}

        {activeTab === 'step' && step && (
          <div role="tabpanel" id="saga-prop-panel-step" aria-labelledby="saga-prop-tab-step">
            <StepForm
              step={step}
              stepIndex={stepIndex}
              stepEntries={stepEntries}
              definition={definition}
              onChange={onChangeStep}
              onDelete={onDeleteStep}
              serviceOptions={serviceOptions}
              onResultKey={onResultKey}
              onResultValue={onResultValue}
              onResultError={onResultError}
              setOnResultKey={(value) => {
                setOnResultKey(value)
                setOnResultError(null)
              }}
              setOnResultValue={(value) => {
                setOnResultValue(value)
                setOnResultError(null)
              }}
              onAddOnResult={() => {
                const key = onResultKey.trim()
                const value = onResultValue.trim()
                if (!key) {
                  setOnResultError(t('sd.onResultKeyRequired', { defaultValue: 'Result key is required' }))
                  return
                }
                if (step.onResult && Object.prototype.hasOwnProperty.call(step.onResult, key)) {
                  setOnResultError(t('sd.onResultDuplicate', { key, defaultValue: 'Result key "{{key}}" already exists' }))
                  return
                }
                if (!value) {
                  setOnResultError(t('sd.onResultTargetRequired', { defaultValue: 'Select a target step or control action' }))
                  return
                }
                onChangeStep({
                  ...step,
                  onResult: { ...(step.onResult || {}), [key]: value },
                })
                setOnResultKey('')
                setOnResultValue('')
                setOnResultError(null)
              }}
              onChangeOnResult={(key, value) => {
                const next = { ...(step.onResult || {}), [key]: value }
                onChangeStep({ ...step, onResult: next })
              }}
              onRemoveOnResult={(key) => {
                const next = { ...(step.onResult || {}) }
                delete next[key]
                onChangeStep({ ...step, onResult: Object.keys(next).length > 0 ? next : undefined })
              }}
              readOnly={readOnly}
            />
          </div>
        )}

        {activeTab === 'step' && !step && (
          <div className="text-sm text-surface-muted text-center py-8">{t('sd.selectStepHint')}</div>
        )}
      </div>
    </div>
  )
}

function GeneralIssues({
  entries,
  t,
}: {
  entries: Array<{ issue: SagaValidationIssue; field: string }>
  t: TranslateFn
}) {
  if (entries.length === 0) return null
  return (
    <div className="space-y-1 rounded-md border border-status-error-border bg-status-error-bg p-2.5" role="alert">
      {entries.map(({ issue }, index) => (
        <div key={`${issue.code}-${index}`} className="flex items-start gap-1.5 text-xs text-status-error">
          <AlertCircle className="w-3.5 h-3.5 mt-0.5 shrink-0" aria-hidden="true" />
          <span className="break-words">{formatSagaIssue(issue, t)}</span>
        </div>
      ))}
    </div>
  )
}

function DefinitionForm({
  definition,
  governance,
  issues,
  onSelectStep,
  onChange,
  expectedType,
  readOnly,
}: {
  definition: SagaDefinition
  governance?: SagaGovernanceSummary
  issues: SagaValidationIssue[]
  onSelectStep?: (stepId: string) => void
  onChange: (def: SagaDefinition) => void
  expectedType?: string
  readOnly: boolean
}) {
  const { t } = useTranslation()
  const formEntries = issues.map((issue) => ({ issue, field: issue.field }))
  const nameError = fieldError(formEntries, 'name', t)
  const typeError = fieldError(formEntries, 'type', t)
  const stepsError = fieldError(formEntries, 'steps', t)
  const typeLocked = Boolean(expectedType) || readOnly

  return (
    <div className="space-y-3">
      {readOnly && (
        <div className="flex items-start gap-1.5 rounded-md border border-status-info-border bg-status-info-bg p-2.5 text-xs text-status-info" role="status">
          <Info className="w-3.5 h-3.5 mt-0.5 shrink-0" aria-hidden="true" />
          {t('sd.readOnly', { defaultValue: 'Read-only view. You do not have permission to edit Saga definitions.' })}
        </div>
      )}

      {governance && (
        <div className="rounded-md border border-surface-border bg-surface-subtle/60 p-3 space-y-2">
          <div className="flex flex-wrap items-center gap-2">
            <span className="text-xs font-medium text-surface-secondary">{t('sd.governanceInfo', { defaultValue: 'Governance' })}</span>
            {governance.status && (
              <StatusBadge
                tone={sagaStatusTone(governance.status)}
                label={sagaStatusLabel(governance.status, t)}
                size="sm"
              />
            )}
            {governance.version != null && (
              <Badge tone="default" size="sm">v{governance.version}</Badge>
            )}
            {governance.activeVersion != null && (
              <Badge tone="success" size="sm">
                {t('sd.activeVersionBadge', { version: governance.activeVersion, defaultValue: 'Active v{{version}}' })}
              </Badge>
            )}
          </div>
          <dl className="grid grid-cols-1 gap-1 text-xs text-surface-muted">
            {governance.runtimeSource && (
              <div className="flex gap-2">
                <dt className="shrink-0">{t('sd.runtimeSource', { defaultValue: 'Runtime source' })}:</dt>
                <dd className="font-mono break-all text-surface-secondary">{governance.runtimeSource}</dd>
              </div>
            )}
            {governance.updatedBy && (
              <div className="flex gap-2">
                <dt className="shrink-0">{t('sd.updatedBy', { defaultValue: 'Updated by' })}:</dt>
                <dd className="break-all text-surface-secondary">{governance.updatedBy}</dd>
              </div>
            )}
            {governance.updatedAt && (
              <div className="flex gap-2">
                <dt className="shrink-0">{t('sd.updatedAt', { defaultValue: 'Updated at' })}:</dt>
                <dd className="break-all text-surface-secondary">{governance.updatedAt}</dd>
              </div>
            )}
          </dl>
          {governance.activeYamlAvailable && governance.onLoadActiveBaseline && !readOnly && (
            <Button size="sm" variant="secondary" onClick={governance.onLoadActiveBaseline}>
              {t('sd.loadActiveBaseline', { defaultValue: 'Load active baseline into editor' })}
            </Button>
          )}
        </div>
      )}

      <Input
        label={t('sd.sagaName')}
        value={definition.name}
        onChange={(event) => onChange({ ...definition, name: event.target.value })}
        placeholder="order-placement"
        error={nameError}
        readOnly={readOnly}
      />

      <Input
        label={t('sd.sagaType')}
        value={definition.type}
        onChange={(event) => onChange({ ...definition, type: event.target.value })}
        placeholder="custom"
        error={typeError}
        hint={expectedType ? t('sd.typeLockedHint', { type: expectedType, defaultValue: 'Type is fixed to "{{type}}" for an existing definition' }) : undefined}
        readOnly={typeLocked}
      />

      <Input
        label={t('sd.keyField')}
        value={definition.key || ''}
        onChange={(event) => onChange({ ...definition, key: event.target.value })}
        placeholder="orderId"
        readOnly={readOnly}
      />

      <Input
        label={t('sd.triggerEvents')}
        value={(definition.trigger || []).join(', ')}
        onChange={(event) =>
          onChange({
            ...definition,
            trigger: event.target.value
              .split(',')
              .map((item) => item.trim())
              .filter(Boolean),
          })
        }
        placeholder="order.created, order.confirmed"
        readOnly={readOnly}
      />

      <Input
        label={t('sd.metadataVersion', { defaultValue: 'Metadata version' })}
        value={definition.version || ''}
        onChange={(event) => onChange({ ...definition, version: event.target.value })}
        placeholder="1.0"
        hint={t('sd.metadataVersionHint', { defaultValue: 'Designer metadata version (distinct from the integer governance version)' })}
        readOnly={readOnly}
      />

      <TextArea
        label={t('sd.description')}
        value={definition.description || ''}
        onChange={(event) => onChange({ ...definition, description: event.target.value })}
        placeholder={t('sd.descriptionPlaceholder')}
        rows={2}
        readOnly={readOnly}
      />

      <TextArea
        label={t('sd.notes')}
        value={definition.notes || ''}
        onChange={(event) => onChange({ ...definition, notes: event.target.value })}
        rows={2}
        readOnly={readOnly}
      />

      <div className="pt-2">
        <div className="text-xs font-medium text-surface-secondary mb-2">{t('sd.stepOverview')}</div>
        {stepsError && (
          <div className="mb-2 rounded-md border border-status-error-border bg-status-error-bg p-2 text-xs text-status-error" role="alert">
            {stepsError}
          </div>
        )}
        <div className="space-y-1">
          <div className="flex items-center gap-2 text-xs text-surface-muted">
            <span className="w-5 text-right">—</span>
            <Badge tone="success" size="sm">{t('sd.startNode', { defaultValue: 'Start' })}</Badge>
            <span className="truncate flex-1">{t('sd.startNodeDesc', { defaultValue: 'Saga entry point' })}</span>
          </div>
          {definition.steps.map((item, index) => {
            const itemIssueCount = issues.filter((issue) => issue.stepIndex === index).length
            const typeMeta = SAGA_STEP_TYPES.find((option) => option.value === item.type)
            const typeLabel = typeMeta
              ? t(typeMeta.labelKey, { defaultValue: typeMeta.label })
              : item.type
            return (
              <button
                key={item.id}
                type="button"
                onClick={() => onSelectStep?.(item.id)}
                disabled={!onSelectStep}
                className="w-full flex items-center gap-2 text-xs text-left rounded-md px-1 py-1 hover:bg-surface-subtle disabled:hover:bg-transparent focus:outline-none focus-visible:ring-2 focus-visible:ring-status-info/50"
              >
                <span className="text-surface-muted w-5 text-right">{index + 1}</span>
                <Badge
                  tone={
                    item.type === 'async'
                      ? 'info'
                      : item.type === 'branch'
                        ? 'warning'
                        : 'default'
                  }
                  size="sm"
                >
                  {typeLabel}
                </Badge>
                <span className="truncate flex-1 text-surface-ink">{item.name || item.id}</span>
                {itemIssueCount > 0 && (
                  <span className="text-status-error" title={t('sd.issueCount', { count: itemIssueCount, defaultValue: '{{count}} issue(s)' })}>
                    <AlertCircle className="w-3.5 h-3.5" aria-hidden="true" />
                  </span>
                )}
              </button>
            )
          })}
          <div className="flex items-center gap-2 text-xs text-surface-muted">
            <span className="w-5 text-right">—</span>
            <Badge tone="default" size="sm">{t('sd.endNode', { defaultValue: 'End' })}</Badge>
            <span className="truncate flex-1">{t('sd.endNodeDesc', { defaultValue: 'Saga completion' })}</span>
          </div>
        </div>
      </div>
    </div>
  )
}

function StepForm({
  step,
  stepIndex,
  stepEntries,
  definition,
  onChange,
  onDelete,
  serviceOptions,
  onResultKey,
  onResultValue,
  onResultError,
  setOnResultKey,
  setOnResultValue,
  onAddOnResult,
  onChangeOnResult,
  onRemoveOnResult,
  readOnly,
}: {
  step: SagaStep
  stepIndex: number
  stepEntries: Array<{ issue: SagaValidationIssue; field: string }>
  definition: SagaDefinition
  onChange: (step: SagaStep) => void
  onDelete: (stepId: string) => void
  serviceOptions: string[]
  onResultKey: string
  onResultValue: string
  onResultError: string | null
  setOnResultKey: (value: string) => void
  setOnResultValue: (value: string) => void
  onAddOnResult: () => void
  onChangeOnResult: (key: string, value: string) => void
  onRemoveOnResult: (key: string) => void
  readOnly: boolean
}) {
  const { t } = useTranslation()
  const serviceListId = useId()
  const actionListId = useId()
  const isFixed = step.type === 'start' || step.type === 'end'

  const boundFields = new Set(['name', 'type', 'service', 'action', 'timeout', 'retry'])
  const generalEntries = stepEntries.filter(
    ({ field }) => !boundFields.has(field) && !field.startsWith('onResult'),
  )
  const onResultEntries = stepEntries.filter(({ field }) => field.startsWith('onResult'))
  const nameError = fieldError(stepEntries, 'name', t)
  const typeError = fieldError(stepEntries, 'type', t)
  const serviceError = fieldError(stepEntries, 'service', t)
  const actionError = fieldError(stepEntries, 'action', t)
  const timeoutError = fieldError(stepEntries, 'timeout', t)
  const retryError = fieldError(stepEntries, 'retry', t)
  const onResultSectionError = onResultEntries.find(({ field }) => field === 'onResult')
  const mergedActionSuggestions = getSagaActionSuggestions(step.service)
  const mergedServiceSuggestions = Array.from(
    new Set([...(step.service ? [step.service] : []), ...serviceOptions]),
  )

  const targetOptions = useMemo(() => {
    const controlLabels: Record<string, string> = {
      next: t('sd.controlNext', { defaultValue: 'next (next step)' }),
      pause: t('sd.controlPause', { defaultValue: 'pause (pause saga)' }),
      fallback: t('sd.controlFallback', { defaultValue: 'fallback (fallback path)' }),
      'compensate-all': t('sd.controlCompensateAll', { defaultValue: 'compensate-all' }),
    }
    const options: Array<{ value: string; label: string }> = [
      { value: '', label: t('sd.selectTarget', { defaultValue: 'Select target...' }) },
      ...SAGA_CONTROL_TARGETS.map((value) => ({
        value,
        label: controlLabels[value] || value,
      })),
      ...definition.steps
        .filter((item) => item.id !== step.id)
        .map((item) => ({
          value: item.id,
          label: `${item.name || item.id} (${item.id})`,
        })),
    ]
    const existingValues = new Set(options.map((option) => option.value))
    Object.values(step.onResult || {}).forEach((value) => {
      if (value && !existingValues.has(value)) {
        options.push({ value, label: value })
        existingValues.add(value)
      }
    })
    return options
  }, [definition.steps, step.id, step.onResult, t])

  if (isFixed) {
    const isStart = step.type === 'start'
    const fixedLabel = isStart ? t('sd.startNode', { defaultValue: 'Start' }) : t('sd.endNode', { defaultValue: 'End' })
    return (
      <div className="space-y-3">
        <div className="flex items-center gap-2">
          <Badge tone={isStart ? 'success' : 'default'} size="sm">{fixedLabel}</Badge>
          <span className="text-sm font-medium text-surface-ink">{fixedLabel}</span>
        </div>
        <div>
          <div className="block text-xs font-medium text-surface-secondary mb-1.5">
            {t('sd.description')}
          </div>
          <p className="rounded-md border border-surface-border bg-surface-subtle/60 px-3 py-2 text-sm text-surface-secondary">
            {isStart ? t('sd.startNodeDesc', { defaultValue: 'Saga entry point' }) : t('sd.endNodeDesc', { defaultValue: 'Saga completion' })}
          </p>
        </div>
        <div className="flex items-start gap-1.5 rounded-md border border-surface-border bg-surface-subtle/60 p-2.5 text-xs text-surface-muted" role="note">
          <Info className="w-3.5 h-3.5 mt-0.5 shrink-0" aria-hidden="true" />
          {t('sd.fixedStepReadOnly', { defaultValue: 'Start and End are fixed flow anchors; they cannot be edited or deleted.' })}
        </div>
      </div>
    )
  }

  return (
    <div className="space-y-3">
      {readOnly && (
        <div className="flex items-start gap-1.5 rounded-md border border-status-info-border bg-status-info-bg p-2.5 text-xs text-status-info" role="status">
          <Info className="w-3.5 h-3.5 mt-0.5 shrink-0" aria-hidden="true" />
          {t('sd.readOnly', { defaultValue: 'Read-only view. You do not have permission to edit Saga definitions.' })}
        </div>
      )}

      <GeneralIssues entries={generalEntries} t={t} />

      <Input
        label={t('sd.stepName')}
        value={step.name}
        onChange={(event) => onChange({ ...step, name: event.target.value })}
        error={nameError}
        readOnly={readOnly}
        required
      />

      <Select
        label={t('sd.stepType')}
        value={step.type}
        onChange={(value) =>
          onChange({ ...step, type: value as SagaStep['type'], async: undefined })
        }
        options={SAGA_STEP_TYPES.map((item) => ({
          value: item.value,
          label: t(item.labelKey, { defaultValue: item.label }),
        }))}
        error={typeError}
        disabled={readOnly}
      />

      <div>
        <Input
          label={t('sd.service')}
          value={step.service || ''}
          onChange={(event) => onChange({ ...step, service: event.target.value || undefined })}
          placeholder={t('sd.selectService')}
          list={serviceListId}
          error={serviceError}
          hint={t('sd.serviceHint', { defaultValue: 'Choose a registered service or type a custom service name' })}
          readOnly={readOnly}
        />
        <datalist id={serviceListId}>
          {mergedServiceSuggestions.map((service) => (
            <option key={service} value={service} />
          ))}
        </datalist>
      </div>

      <div>
        <Input
          label={t('sd.action')}
          value={step.action || ''}
          onChange={(event) => onChange({ ...step, action: event.target.value })}
          placeholder="inventory.Reserve"
          list={actionListId}
          error={actionError}
          hint={t('sd.actionHint', { defaultValue: 'Use a service action (e.g. confirmOrder) or a composer action; service-prefixed actions like inventory.Reserve are allowed' })}
          readOnly={readOnly}
        />
        <datalist id={actionListId}>
          {mergedActionSuggestions.map((action) => (
            <option key={action} value={action} />
          ))}
        </datalist>
      </div>

      <div className="grid grid-cols-1 sm:grid-cols-2 gap-3">
        <Input
          label={t('sd.timeout')}
          value={step.timeout || ''}
          onChange={(event) => onChange({ ...step, timeout: event.target.value || undefined })}
          placeholder="5s"
          error={timeoutError}
          hint={t('sd.timeoutHint', { defaultValue: 'Format: 500ms, 5s, 2m, 6h or none' })}
          readOnly={readOnly}
        />
        <Input
          label={t('sd.retry')}
          type="number"
          min={0}
          step={1}
          value={step.retry ?? ''}
          onChange={(event) => {
            const value = event.target.value
            onChange({ ...step, retry: value === '' ? undefined : Number(value) })
          }}
          placeholder="0"
          error={retryError}
          hint={t('sd.retryHint', { defaultValue: 'Non-negative integer' })}
          readOnly={readOnly}
        />
      </div>

      <Input
        label={t('sd.compensation')}
        value={step.compensation || ''}
        onChange={(event) => onChange({ ...step, compensation: event.target.value || undefined })}
        placeholder="inventory.Release"
        readOnly={readOnly}
      />

      <Input
        label={t('sd.waitCondition')}
        value={step.wait || ''}
        onChange={(event) => onChange({ ...step, wait: event.target.value || undefined })}
        placeholder="rpc-response / payment.completed"
        readOnly={readOnly}
      />

      <div>
        <div className="block text-xs font-medium text-surface-secondary mb-1">
          {t('sd.onResult')}
        </div>
        <p className="text-xs text-surface-muted mb-1.5">
          {t('sd.onResultHint', {
            defaultValue: 'Routing is persisted as on_result mappings; use next, pause, fallback, compensate-all or another step as the target.',
          })}
        </p>
        <div className="space-y-1.5">
          {step.onResult &&
            Object.entries(step.onResult).map(([key, value]) => {
              const rowError = fieldError(stepEntries, `onResult.${key}`, t)
              return (
                <div key={key} className="space-y-1">
                  <div className="flex items-center gap-1.5">
                    <Badge tone="info" size="sm" className="max-w-[120px] truncate">{key}</Badge>
                    <div className="flex-1 min-w-0">
                      <Select
                        value={value}
                        onChange={(nextValue) => onChangeOnResult(key, nextValue)}
                        options={targetOptions}
                        disabled={readOnly}
                        aria-label={t('sd.onResultTargetFor', { key, defaultValue: 'Target for result {{key}}' })}
                        error={rowError}
                        className="!min-h-[34px] !py-1 !text-xs"
                      />
                    </div>
                    {!readOnly && (
                      <IconButton
                        size="sm"
                        tone="danger"
                        label={t('sd.removeOnResult', { key, defaultValue: 'Remove result mapping {{key}}' })}
                        onClick={() => onRemoveOnResult(key)}
                      >
                        <Trash2 className="w-3.5 h-3.5" aria-hidden="true" />
                      </IconButton>
                    )}
                  </div>
                </div>
              )
            })}

          {!readOnly && (
            <div className="rounded-md border border-dashed border-surface-border-strong p-2 space-y-1.5">
              <div className="flex flex-col sm:flex-row gap-1.5">
                <Input
                  value={onResultKey}
                  onChange={(event) => setOnResultKey(event.target.value)}
                  placeholder={t('sd.onResultKeyPlaceholder', { defaultValue: 'Result key (e.g. PASS)' })}
                  aria-label={t('sd.onResultKey', { defaultValue: 'Result key' })}
                  className="!text-xs !min-h-[36px]"
                />
                <Select
                  value={onResultValue}
                  onChange={setOnResultValue}
                  options={targetOptions}
                  aria-label={t('sd.onResultTarget', { defaultValue: 'Result target' })}
                  className="!text-xs !min-h-[36px]"
                />
                <Button
                  size="sm"
                  variant="secondary"
                  onClick={onAddOnResult}
                  aria-label={t('sd.addOnResult', { defaultValue: 'Add result mapping' })}
                  className="shrink-0"
                >
                  <Plus className="w-3.5 h-3.5" aria-hidden="true" />
                </Button>
              </div>
              {onResultError && (
                <p className="text-xs text-status-error" role="alert">{onResultError}</p>
              )}
            </div>
          )}

          {onResultSectionError && (
            <p className="text-xs text-status-error" role="alert">
              {formatSagaIssue(onResultSectionError.issue, t)}
            </p>
          )}
        </div>
      </div>

      <TextArea
        label={t('sd.description')}
        value={step.description || ''}
        onChange={(event) => onChange({ ...step, description: event.target.value || undefined })}
        rows={2}
        readOnly={readOnly}
      />

      <TextArea
        label={t('sd.notes')}
        value={step.notes || ''}
        onChange={(event) => onChange({ ...step, notes: event.target.value || undefined })}
        rows={2}
        readOnly={readOnly}
      />

      {!readOnly && (
        <div className="pt-1">
          <Button
            size="sm"
            variant="ghost"
            className="w-full text-status-error hover:text-status-error hover:bg-status-error-bg"
            onClick={() => onDelete(step.id)}
            disabled={stepIndex < 0}
          >
            <Trash2 className="w-3.5 h-3.5" aria-hidden="true" />
            {t('sd.deleteStep')}
          </Button>
        </div>
      )}
    </div>
  )
}
