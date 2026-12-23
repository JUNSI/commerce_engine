import { useEffect, useMemo, useState } from 'react'
import { useTranslation } from 'react-i18next'
import { useQuery } from '@tanstack/react-query'
import { AlertTriangle, CheckCircle2, Plus, Trash2 } from 'lucide-react'
import Button from '@/components/ui/Button'
import Dialog from '@/components/ui/Dialog'
import Input from '@/components/ui/Input'
import NativeSelect from '@/components/ui/NativeSelect'
import TextArea from '@/components/ui/TextArea'
import Switch from '@/components/ui/Switch'
import PageState from '@/components/PageState'
import EmptyState from '@/components/EmptyState'
import { integrationApi, type ApiWorkspaceScope } from '@/services/api'
import { apiErrorMessage } from '@/utils/errors'

export interface ConnectorConfigTarget {
  mode: 'edit' | 'create'
  connectorId?: string
  connectorName?: string
  type?: string
}

const CONFIG_TYPES = ['oms', 'logistics', 'sap', 'crm', 'channel'] as const
const AUTH_MODES = ['NONE', 'BEARER', 'API_KEY'] as const
const OMS_PROVIDERS = ['BAISON', 'BAOZUN', 'GENERIC'] as const
const OMS_MAPPINGS = ['BAISON_V1', 'BAOZUN_V1', 'GENERIC_V1'] as const

interface InstanceForm {
  id: string
  environment: string
  endpoint: string
  authMode: string
  credentialRef: string
  provider: string
  mappingProfile: string
  healthPath: string
  timeoutMs: string
  existing: boolean
}

interface ConnectorForm {
  id: string
  name: string
  type: string
  version: string
  status: string
  owner: string
  simulated: boolean
  description: string
  instances: InstanceForm[]
}

function emptyInstance(type: string, environment: string): InstanceForm {
  return {
    id: '',
    environment,
    endpoint: '',
    authMode: 'NONE',
    credentialRef: '',
    provider: type === 'oms' ? 'GENERIC' : '',
    mappingProfile: type === 'oms' ? 'GENERIC_V1' : '',
    healthPath: '/health',
    timeoutMs: '',
    existing: false,
  }
}

function initialForm(type: string, environment: string): ConnectorForm {
  return {
    id: '',
    name: '',
    type,
    version: '1.0.0',
    status: 'unknown',
    owner: 'INTEGRATION',
    simulated: false,
    description: '',
    instances: [emptyInstance(type, environment)],
  }
}

function mapFetched(data: any, environment: string): ConnectorForm {
  const rawInstances = Array.isArray(data?.instances) && data.instances.length > 0 ? data.instances : [{}]
  return {
    id: String(data?.id || ''),
    name: String(data?.name || ''),
    type: String(data?.type || 'oms').toLowerCase(),
    version: String(data?.version || ''),
    status: String(data?.status || 'unknown'),
    owner: String(data?.owner || 'INTEGRATION'),
    simulated: data?.simulated === true,
    description: String(data?.description || ''),
    instances: rawInstances.map((inst: any) => ({
      id: String(inst.id || ''),
      environment: String(inst.environment || environment),
      endpoint: String(inst.endpoint || ''),
      authMode: String(inst.authMode || 'NONE').toUpperCase(),
      credentialRef: String(inst.credentialRef || ''),
      provider: String(inst.provider || ''),
      mappingProfile: String(inst.mappingProfile || ''),
      healthPath: String(inst.healthPath || '/health'),
      timeoutMs: inst.timeoutMs != null ? String(inst.timeoutMs) : '',
      existing: Boolean(inst.id),
    })),
  }
}

function buildPayload(form: ConnectorForm) {
  return {
    connectors: [
      {
        id: form.id.trim(),
        name: form.name.trim(),
        type: form.type,
        version: form.version.trim(),
        status: form.status || 'unknown',
        owner: form.owner.trim() || 'INTEGRATION',
        simulated: form.simulated,
        description: form.description.trim() || undefined,
        instances: form.instances.map((inst) => {
          const instance: Record<string, any> = {
            id: inst.id.trim(),
            environment: inst.environment.trim(),
            endpoint: inst.endpoint.trim(),
            authMode: inst.authMode,
            healthPath: inst.healthPath.trim() || '/health',
          }
          if (inst.authMode !== 'NONE' && inst.credentialRef.trim()) {
            instance.credentialRef = inst.credentialRef.trim()
          }
          if (form.type === 'oms') {
            if (inst.provider.trim()) instance.provider = inst.provider.trim()
            if (inst.mappingProfile.trim()) instance.mappingProfile = inst.mappingProfile.trim()
          }
          if (inst.timeoutMs.trim() !== '') {
            instance.timeoutMs = Number(inst.timeoutMs.trim())
          }
          return instance
        }),
      },
    ],
  }
}

interface ConnectorConfigEditorProps {
  target: ConnectorConfigTarget
  defaultEnvironment?: string
  configApplyEnabled: boolean
  scope?: ApiWorkspaceScope
  onClose: () => void
  onApplied: (result: any) => void
}

/**
 * Governed declarative connector configuration editor (validate → apply).
 * Mirrors the Integration Runtime contract: non-secret credential references only,
 * Payment connectors stay read-only, apply is feature-flagged (CE_INTEGRATION_CONFIG_APPLY_ENABLED)
 * and every applied change is audited.
 */
export default function ConnectorConfigEditor({
  target,
  defaultEnvironment = 'non-prod',
  configApplyEnabled,
  scope,
  onClose,
  onApplied,
}: ConnectorConfigEditorProps) {
  const { t } = useTranslation()
  const isEdit = target.mode === 'edit'
  const environment = defaultEnvironment || 'non-prod'
  const initialType = target.type && (CONFIG_TYPES as readonly string[]).includes(target.type) ? target.type : 'oms'
  const [form, setForm] = useState<ConnectorForm | null>(() => (isEdit ? null : initialForm(initialType, environment)))
  const [validation, setValidation] = useState<{ valid?: boolean; errors?: string[]; changes?: string[]; dryRun?: boolean } | null>(null)
  const [validatedPayload, setValidatedPayload] = useState<string | null>(null)
  const [validateError, setValidateError] = useState<string | null>(null)
  const [applyError, setApplyError] = useState<string | null>(null)
  const [validating, setValidating] = useState(false)
  const [applying, setApplying] = useState(false)
  const [confirmOpen, setConfirmOpen] = useState(false)

  const configQuery = useQuery({
    queryKey: ['ic-connector-config', target.connectorId, scope?.workspaceId ?? ''],
    queryFn: () => integrationApi.connectorConfig(target.connectorId as string, scope),
    enabled: isEdit && Boolean(target.connectorId),
    retry: false,
  })

  useEffect(() => {
    if (isEdit && configQuery.data) {
      setForm(mapFetched(configQuery.data, environment))
    }
  }, [isEdit, configQuery.data, environment])

  const invalidateValidation = () => {
    setValidation(null)
    setValidatedPayload(null)
    setValidateError(null)
    setApplyError(null)
  }

  const updateForm = (updater: (prev: ConnectorForm) => ConnectorForm) => {
    setForm((prev) => (prev ? updater(prev) : prev))
    invalidateValidation()
  }

  const updateInstance = (index: number, patch: Partial<InstanceForm>) => {
    updateForm((prev) => ({
      ...prev,
      instances: prev.instances.map((inst, i) => (i === index ? { ...inst, ...patch } : inst)),
    }))
  }

  const payload = useMemo(() => (form ? buildPayload(form) : null), [form])
  const payloadKey = payload ? JSON.stringify(payload) : ''
  const canApply = configApplyEnabled
    && Boolean(validation?.valid)
    && validatedPayload === payloadKey
    && !validating
    && !applying

  const collectClientErrors = (current: ConnectorForm): string[] => {
    const errors: string[] = []
    const required = (field: string) => t('integration.configErrRequired', { field, defaultValue: '{{field}} is required' })
    if (!current.id.trim()) errors.push(`connector[].id: ${required(t('integration.configFieldId'))}`)
    if (!current.name.trim()) errors.push(`connector[${current.id}].name: ${required(t('integration.configFieldName'))}`)
    if (!current.version.trim()) errors.push(`connector[${current.id}].version: ${required(t('integration.configFieldVersion'))}`)
    current.instances.forEach((inst, index) => {
      const prefix = `connector[${current.id}].instance[${index + 1}]`
      if (!inst.id.trim()) errors.push(`${prefix}.id: ${required(t('integration.configFieldInstanceId'))}`)
      if (!inst.environment.trim()) errors.push(`${prefix}.environment: ${required(t('integration.configFieldEnvironment'))}`)
      if (!inst.endpoint.trim()) errors.push(`${prefix}.endpoint: ${required(t('integration.configFieldEndpoint'))}`)
      if (inst.timeoutMs.trim() !== '' && !/^\d+$/.test(inst.timeoutMs.trim())) {
        errors.push(t('integration.configErrTimeout', {
          defaultValue: 'Timeout must be an integer between 100 and 60000',
        }))
      }
    })
    return errors
  }

  const handleValidate = async () => {
    if (!form) return
    invalidateValidation()
    const clientErrors = collectClientErrors(form)
    if (clientErrors.length > 0) {
      setValidation({ valid: false, errors: clientErrors })
      return
    }
    setValidating(true)
    try {
      const nextPayload = buildPayload(form)
      const result = await integrationApi.validateConnectorConfig(nextPayload, scope)
      setValidation(result)
      setValidatedPayload(result?.valid ? JSON.stringify(nextPayload) : null)
    } catch (error) {
      setValidateError(apiErrorMessage(error, t, 'integration.configValidateFailed'))
    } finally {
      setValidating(false)
    }
  }

  const handleApply = async () => {
    if (!form || !canApply) return
    setConfirmOpen(false)
    setApplying(true)
    setApplyError(null)
    try {
      const result = await integrationApi.applyConnectorConfig(buildPayload(form), scope)
      onApplied(result)
    } catch (error) {
      setApplyError(apiErrorMessage(error, t, 'integration.configApplyFailed'))
    } finally {
      setApplying(false)
    }
  }

  const title = isEdit
    ? t('integration.configEditTitle', {
        name: target.connectorName || target.connectorId || '',
        defaultValue: 'Configure {{name}}',
      })
    : t('integration.configCreateTitle', { defaultValue: 'New connector configuration' })

  const typeLabel = (value: string) => t(`integration.types.${value}`, { defaultValue: value.toUpperCase() })
  const typeLocked = isEdit || Boolean(target.type && (CONFIG_TYPES as readonly string[]).includes(target.type))
  const loadingConfig = isEdit && configQuery.isLoading && !configQuery.data
  const configLoadError = isEdit && configQuery.isError && !configQuery.data

  return (
    <>
      <Dialog
        open
        onClose={onClose}
        title={title}
        description={t('integration.configDesc', {
          defaultValue:
            'Declarative connector configuration: validate first, then apply. Applied changes are audited; credentials accept non-secret references only (env:/config:/secret:).',
        })}
        size="3xl"
        busy={validating || applying}
        footer={(
          <>
            <Button type="button" variant="secondary" onClick={onClose} disabled={validating || applying}>
              {t('common.cancel', { defaultValue: 'Cancel' })}
            </Button>
            <Button
              type="button"
              variant="secondary"
              loading={validating}
              disabled={!form || loadingConfig || applying}
              onClick={() => void handleValidate()}
            >
              {t('integration.configValidate', { defaultValue: 'Validate' })}
            </Button>
            <Button
              type="button"
              variant="primary"
              loading={applying}
              disabled={!canApply}
              title={!configApplyEnabled
                ? t('integration.configApplyDisabledShort', { defaultValue: 'Disabled by feature flag' })
                : undefined}
              onClick={() => setConfirmOpen(true)}
            >
              {t('integration.configApply', { defaultValue: 'Apply' })}
            </Button>
          </>
        )}
      >
        <div className="space-y-4">
          {!configApplyEnabled && (
            <div
              role="status"
              className="flex items-start gap-2 rounded-md border border-status-warning-border bg-status-warning-bg px-3 py-2 text-xs text-status-warning"
            >
              <AlertTriangle className="mt-0.5 h-4 w-4 shrink-0" aria-hidden="true" />
              <span className="min-w-0 break-words">
                {t('integration.configApplyDisabledNotice', {
                  defaultValue:
                    'Declarative configuration apply is disabled by this environment’s feature flag (CE_INTEGRATION_CONFIG_APPLY_ENABLED). You can still validate; apply is unavailable.',
                })}
              </span>
            </div>
          )}

          {loadingConfig && <PageState state="loading" compact />}

          {configLoadError && (
            <EmptyState
              variant="error"
              compact
              description={apiErrorMessage(configQuery.error, t, 'integration.configLoadFailed')}
              onRetry={() => void configQuery.refetch()}
            />
          )}

          {form && (
            <>
              <div className="grid grid-cols-1 gap-3 sm:grid-cols-2">
                <Input
                  id="connector-config-id"
                  label={t('integration.configFieldId', { defaultValue: 'Connector ID' })}
                  value={form.id}
                  disabled={isEdit}
                  onChange={(event) => updateForm((prev) => ({ ...prev, id: event.target.value }))}
                  hint={isEdit ? undefined : t('integration.configIdHint', { defaultValue: 'Lowercase letters, digits and . _ - (2–64 chars)' })}
                />
                <Input
                  id="connector-config-name"
                  label={t('integration.configFieldName', { defaultValue: 'Name' })}
                  value={form.name}
                  onChange={(event) => updateForm((prev) => ({ ...prev, name: event.target.value }))}
                />
                <div>
                  <label htmlFor="connector-config-type" className="mb-1.5 block text-[13px] font-medium text-surface-secondary">
                    {t('integration.configFieldType', { defaultValue: 'Type' })}
                  </label>
                  <NativeSelect
                    id="connector-config-type"
                    value={form.type}
                    disabled={typeLocked}
                    onChange={(event) => updateForm((prev) => ({
                      ...prev,
                      type: event.target.value,
                      instances: prev.instances.map((inst) => ({
                        ...inst,
                        provider: event.target.value === 'oms' ? (inst.provider || 'GENERIC') : '',
                        mappingProfile: event.target.value === 'oms' ? (inst.mappingProfile || 'GENERIC_V1') : '',
                      })),
                    }))}
                    className="w-full"
                  >
                    {CONFIG_TYPES.map((type) => (
                      <option key={type} value={type}>{typeLabel(type)}</option>
                    ))}
                  </NativeSelect>
                </div>
                <Input
                  id="connector-config-version"
                  label={t('integration.configFieldVersion', { defaultValue: 'Version' })}
                  value={form.version}
                  onChange={(event) => updateForm((prev) => ({ ...prev, version: event.target.value }))}
                />
                <Input
                  id="connector-config-owner"
                  label={t('integration.configFieldOwner', { defaultValue: 'Owner' })}
                  value={form.owner}
                  onChange={(event) => updateForm((prev) => ({ ...prev, owner: event.target.value }))}
                />
                <div className="flex items-end pb-2">
                  <Switch
                    checked={form.simulated}
                    onChange={(checked) => updateForm((prev) => ({ ...prev, simulated: checked }))}
                    label={t('integration.configFieldSimulated', { defaultValue: 'Simulated connector' })}
                  />
                </div>
              </div>
              <TextArea
                id="connector-config-description"
                label={t('integration.configFieldDescription', { defaultValue: 'Description' })}
                value={form.description}
                rows={2}
                onChange={(event) => updateForm((prev) => ({ ...prev, description: event.target.value }))}
              />

              <div className="space-y-3">
                <div className="flex flex-wrap items-center justify-between gap-2">
                  <h3 className="text-sm font-semibold text-surface-ink">
                    {t('integration.configInstances', { defaultValue: 'Instances' })}
                  </h3>
                  <Button
                    type="button"
                    size="sm"
                    variant="secondary"
                    onClick={() => updateForm((prev) => ({
                      ...prev,
                      instances: [...prev.instances, emptyInstance(prev.type, environment)],
                    }))}
                  >
                    <Plus className="h-3.5 w-3.5" aria-hidden="true" />
                    {t('integration.configAddInstance', { defaultValue: 'Add instance' })}
                  </Button>
                </div>
                {form.instances.map((inst, index) => (
                  <fieldset
                    key={`${inst.id || 'new'}-${index}`}
                    className="space-y-3 rounded-md border border-surface-border bg-surface-page p-3"
                  >
                    <legend className="px-1 text-xs font-semibold text-surface-secondary">
                      {t('integration.configInstanceN', { n: index + 1, defaultValue: 'Instance {{n}}' })}
                    </legend>
                    <div className="grid grid-cols-1 gap-3 sm:grid-cols-2">
                      <Input
                        id={`connector-config-instance-id-${index}`}
                        label={t('integration.configFieldInstanceId', { defaultValue: 'Instance ID' })}
                        value={inst.id}
                        disabled={isEdit && inst.existing}
                        onChange={(event) => updateInstance(index, { id: event.target.value })}
                      />
                      <Input
                        id={`connector-config-instance-env-${index}`}
                        label={t('integration.configFieldEnvironment', { defaultValue: 'Environment' })}
                        value={inst.environment}
                        onChange={(event) => updateInstance(index, { environment: event.target.value })}
                      />
                      <Input
                        id={`connector-config-instance-endpoint-${index}`}
                        label={t('integration.configFieldEndpoint', { defaultValue: 'Endpoint' })}
                        value={inst.endpoint}
                        onChange={(event) => updateInstance(index, { endpoint: event.target.value })}
                        hint={t('integration.configFieldEndpointHint', { defaultValue: 'http(s):// endpoint or sim:// simulator' })}
                      />
                      <div>
                        <label htmlFor={`connector-config-instance-auth-${index}`} className="mb-1.5 block text-[13px] font-medium text-surface-secondary">
                          {t('integration.configFieldAuthMode', { defaultValue: 'Auth mode' })}
                        </label>
                        <NativeSelect
                          id={`connector-config-instance-auth-${index}`}
                          value={inst.authMode}
                          onChange={(event) => updateInstance(index, { authMode: event.target.value })}
                          className="w-full"
                        >
                          {AUTH_MODES.map((mode) => <option key={mode} value={mode}>{mode}</option>)}
                        </NativeSelect>
                      </div>
                      {inst.authMode !== 'NONE' && (
                        <Input
                          id={`connector-config-instance-credential-${index}`}
                          label={t('integration.configFieldCredentialRef', { defaultValue: 'Credential reference' })}
                          value={inst.credentialRef}
                          onChange={(event) => updateInstance(index, { credentialRef: event.target.value })}
                          hint={t('integration.configFieldCredentialRefHint', {
                            defaultValue: 'Non-secret reference: env:/config:/secret:',
                          })}
                        />
                      )}
                      {form.type === 'oms' && (
                        <>
                          <div>
                            <label htmlFor={`connector-config-instance-provider-${index}`} className="mb-1.5 block text-[13px] font-medium text-surface-secondary">
                              {t('integration.configFieldProvider', { defaultValue: 'OMS provider' })}
                            </label>
                            <NativeSelect
                              id={`connector-config-instance-provider-${index}`}
                              value={inst.provider}
                              onChange={(event) => updateInstance(index, { provider: event.target.value })}
                              className="w-full"
                            >
                              {inst.provider && !(OMS_PROVIDERS as readonly string[]).includes(inst.provider) && (
                                <option value={inst.provider}>{inst.provider}</option>
                              )}
                              {OMS_PROVIDERS.map((provider) => <option key={provider} value={provider}>{provider}</option>)}
                            </NativeSelect>
                          </div>
                          <div>
                            <label htmlFor={`connector-config-instance-mapping-${index}`} className="mb-1.5 block text-[13px] font-medium text-surface-secondary">
                              {t('integration.configFieldMappingProfile', { defaultValue: 'OMS mapping profile' })}
                            </label>
                            <NativeSelect
                              id={`connector-config-instance-mapping-${index}`}
                              value={inst.mappingProfile}
                              onChange={(event) => updateInstance(index, { mappingProfile: event.target.value })}
                              className="w-full"
                            >
                              {inst.mappingProfile && !(OMS_MAPPINGS as readonly string[]).includes(inst.mappingProfile) && (
                                <option value={inst.mappingProfile}>{inst.mappingProfile}</option>
                              )}
                              {OMS_MAPPINGS.map((mapping) => <option key={mapping} value={mapping}>{mapping}</option>)}
                            </NativeSelect>
                          </div>
                        </>
                      )}
                      <Input
                        id={`connector-config-instance-health-${index}`}
                        label={t('integration.configFieldHealthPath', { defaultValue: 'Health path' })}
                        value={inst.healthPath}
                        onChange={(event) => updateInstance(index, { healthPath: event.target.value })}
                      />
                      <Input
                        id={`connector-config-instance-timeout-${index}`}
                        label={t('integration.configFieldTimeoutMs', { defaultValue: 'Timeout (ms)' })}
                        type="number"
                        min={100}
                        max={60000}
                        value={inst.timeoutMs}
                        onChange={(event) => updateInstance(index, { timeoutMs: event.target.value })}
                      />
                    </div>
                    {form.instances.length > 1 && (
                      <div className="flex justify-end">
                        <Button
                          type="button"
                          size="sm"
                          variant="ghost"
                          onClick={() => updateForm((prev) => ({
                            ...prev,
                            instances: prev.instances.filter((_, i) => i !== index),
                          }))}
                        >
                          <Trash2 className="h-3.5 w-3.5" aria-hidden="true" />
                          {t('integration.configRemoveInstance', { defaultValue: 'Remove instance' })}
                        </Button>
                      </div>
                    )}
                  </fieldset>
                ))}
              </div>

              {validateError && (
                <div role="alert" className="rounded-md border border-status-error-border bg-status-error-bg px-3 py-2 text-xs text-status-error">
                  {validateError}
                </div>
              )}
              {applyError && (
                <div role="alert" className="rounded-md border border-status-error-border bg-status-error-bg px-3 py-2 text-xs text-status-error">
                  {applyError}
                </div>
              )}
              {validation && (
                <div
                  role="status"
                  className={`rounded-md border px-3 py-2 text-xs ${
                    validation.valid
                      ? 'border-status-success-border bg-status-success-bg text-status-success'
                      : 'border-status-error-border bg-status-error-bg text-status-error'
                  }`}
                >
                  <div className="flex items-center gap-1.5 font-medium">
                    {validation.valid
                      ? <CheckCircle2 className="h-3.5 w-3.5" aria-hidden="true" />
                      : <AlertTriangle className="h-3.5 w-3.5" aria-hidden="true" />}
                    {validation.valid
                      ? t('integration.configValid', { defaultValue: 'Validation passed (dry run — nothing written yet)' })
                      : t('integration.configInvalid', { defaultValue: 'Validation failed' })}
                  </div>
                  {Array.isArray(validation.errors) && validation.errors.length > 0 && (
                    <ul className="mt-1 list-disc space-y-0.5 pl-5">
                      {validation.errors.map((message, index) => <li key={index} className="break-words">{message}</li>)}
                    </ul>
                  )}
                  {Array.isArray(validation.changes) && validation.changes.length > 0 && (
                    <div className="mt-1">
                      <div className="font-medium">{t('integration.configChanges', { defaultValue: 'Planned changes' })}</div>
                      <ul className="mt-0.5 list-disc space-y-0.5 pl-5">
                        {validation.changes.map((message, index) => <li key={index} className="break-words">{message}</li>)}
                      </ul>
                    </div>
                  )}
                </div>
              )}
            </>
          )}
        </div>
      </Dialog>

      <Dialog
        open={confirmOpen}
        onClose={() => setConfirmOpen(false)}
        title={t('integration.configConfirmTitle', { defaultValue: 'Apply connector configuration?' })}
        description={t('integration.configConfirmDesc', {
          defaultValue: 'This writes the declarative connector definition and instances; the change is audited immediately.',
        })}
        size="md"
        footer={(
          <>
            <Button type="button" variant="secondary" onClick={() => setConfirmOpen(false)}>
              {t('common.cancel', { defaultValue: 'Cancel' })}
            </Button>
            <Button type="button" variant="primary" onClick={() => void handleApply()}>
              {t('integration.configConfirmApply', { defaultValue: 'Apply configuration' })}
            </Button>
          </>
        )}
      >
        <p className="text-sm text-surface-secondary">
          {form && (
            <>
              <span className="font-mono">{form.id}</span>
              {target.connectorName ? ` · ${target.connectorName}` : ''}
            </>
          )}
        </p>
      </Dialog>
    </>
  )
}
