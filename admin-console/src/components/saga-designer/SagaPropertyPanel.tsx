// @ts-nocheck
import { useState, useEffect } from 'react'
import { useTranslation } from 'react-i18next'
import { Plus, Trash2, AlertCircle } from 'lucide-react'
import type { SagaStep, SagaDefinition } from '@/types/saga'
import { SAGA_SERVICES, SAGA_STEP_TYPES } from '@/types/saga'
import Input from '@/components/ui/Input'
import Button from '@/components/ui/Button'
import Badge from '@/components/ui/Badge'

interface Props {
  step: SagaStep | null
  definition: SagaDefinition
  onChangeStep: (step: SagaStep) => void
  onChangeDefinition: (def: SagaDefinition) => void
  onDeleteStep: (stepId: string) => void
  errors: string[]
}

export default function SagaPropertyPanel({
  step,
  definition,
  onChangeStep,
  onChangeDefinition,
  onDeleteStep,
  errors,
}: Props) {
  const { t } = useTranslation()
  const [onResultKey, setOnResultKey] = useState('')
  const [onResultValue, setOnResultValue] = useState('')
  const [activeTab, setActiveTab] = useState<'definition' | 'step'>('definition')

  useEffect(() => {
    if (step) setActiveTab('step')
  }, [step?.id])

  const stepErrors = step
    ? errors.filter(e => e.includes(`"${step.name}"`) || e.includes(`Step ${definition.steps.findIndex(s => s.id === step.id) + 1}`))
    : []

  return (
    <div className="h-full flex flex-col">
      {/* Tabs */}
      <div className="flex border-b border-slate-200">
        <button
          onClick={() => setActiveTab('definition')}
          className={`flex-1 px-3 py-2 text-xs font-medium transition-colors ${
            activeTab === 'definition'
              ? 'text-primary-700 border-b-2 border-primary-500'
              : 'text-slate-500 hover:text-slate-700'
          }`}
        >
          {t('sd.sagaProperties')}
        </button>
        <button
          onClick={() => setActiveTab('step')}
          className={`flex-1 px-3 py-2 text-xs font-medium transition-colors ${
            activeTab === 'step'
              ? 'text-primary-700 border-b-2 border-primary-500'
              : 'text-slate-500 hover:text-slate-700'
          }`}
        >
          {t('sd.stepProperties')}
          {stepErrors.length > 0 && (
            <span className="ml-1 inline-flex items-center justify-center w-4 h-4 rounded-full bg-red-500 text-white text-[10px]">
              {stepErrors.length}
            </span>
          )}
        </button>
      </div>

      <div className="flex-1 overflow-y-auto p-4 space-y-4">
        {activeTab === 'definition' && (
          <DefinitionForm definition={definition} onChange={onChangeDefinition} errors={errors} />
        )}

        {activeTab === 'step' && step && (
          <StepForm
            step={step}
            onChange={onChangeStep}
            onDelete={onDeleteStep}
            errors={stepErrors}
            onResultKey={onResultKey}
            onResultValue={onResultValue}
            setOnResultKey={setOnResultKey}
            setOnResultValue={setOnResultValue}
          />
        )}

        {activeTab === 'step' && !step && (
          <div className="text-sm text-slate-400 text-center py-8">{t('sd.selectStepHint')}</div>
        )}
      </div>
    </div>
  )
}

function DefinitionForm({
  definition,
  onChange,
  errors,
}: {
  definition: SagaDefinition
  onChange: (def: SagaDefinition) => void
  errors: string[]
}) {
  const { t } = useTranslation()
  const defErrors = errors.filter(e => !e.includes('Step ') && !e.includes('"'))

  return (
    <div className="space-y-3">
      {defErrors.length > 0 && (
        <div className="space-y-1">
          {defErrors.map((err, i) => (
            <div key={i} className="flex items-center gap-1.5 text-xs text-red-600">
              <AlertCircle className="w-3.5 h-3.5" />
              {err}
            </div>
          ))}
        </div>
      )}

      <div>
        <label className="block text-xs font-medium text-slate-600 mb-1">{t('sd.sagaName')}</label>
        <Input
          value={definition.name}
          onChange={(e) => onChange({ ...definition, name: e.target.value })}
          placeholder="order-placement"
        />
      </div>

      <div>
        <label className="block text-xs font-medium text-slate-600 mb-1">{t('sd.sagaType')}</label>
        <Input
          value={definition.type}
          onChange={(e) => onChange({ ...definition, type: e.target.value })}
          placeholder="custom"
        />
      </div>

      <div>
        <label className="block text-xs font-medium text-slate-600 mb-1">{t('sd.keyField')}</label>
        <Input
          value={definition.key || ''}
          onChange={(e) => onChange({ ...definition, key: e.target.value })}
          placeholder="orderId"
        />
      </div>

      <div>
        <label className="block text-xs font-medium text-slate-600 mb-1">{t('sd.triggerEvents')}</label>
        <Input
          value={(definition.trigger || []).join(', ')}
          onChange={(e) =>
            onChange({
              ...definition,
              trigger: e.target.value.split(',').map((s) => s.trim()).filter(Boolean),
            })
          }
          placeholder="order.created, order.confirmed"
        />
      </div>

      <div>
        <label className="block text-xs font-medium text-slate-600 mb-1">{t('sd.description')}</label>
        <textarea
          value={definition.description || ''}
          onChange={(e) => onChange({ ...definition, description: e.target.value })}
          className="w-full text-sm border border-slate-200 rounded-md px-3 py-2 focus:outline-none focus:ring-2 focus:ring-primary-500 min-h-[60px]"
          placeholder={t('sd.descriptionPlaceholder')}
        />
      </div>

      <div className="pt-2">
        <div className="text-xs font-medium text-slate-600 mb-2">{t('sd.stepOverview')}</div>
        <div className="space-y-1">
          {definition.steps.map((s, idx) => (
            <div key={s.id} className="flex items-center gap-2 text-xs">
              <span className="text-slate-400 w-5">{idx + 1}</span>
              <Badge
                tone={
                  s.type === 'start'
                    ? 'success'
                    : s.type === 'end'
                      ? 'default'
                      : s.type === 'async'
                        ? 'info'
                        : s.type === 'branch'
                          ? 'warning'
                          : 'default'
                }
                className="text-[10px]"
              >
                {s.type}
              </Badge>
              <span className="truncate flex-1">{s.name}</span>
            </div>
          ))}
        </div>
      </div>
    </div>
  )
}

function StepForm({
  step,
  onChange,
  onDelete,
  errors,
  onResultKey,
  onResultValue,
  setOnResultKey,
  setOnResultValue,
}: {
  step: SagaStep
  onChange: (step: SagaStep) => void
  onDelete: (stepId: string) => void
  errors: string[]
  onResultKey: string
  onResultValue: string
  setOnResultKey: (v: string) => void
  setOnResultValue: (v: string) => void
}) {
  const { t } = useTranslation()
  const isFixed = step.type === 'start' || step.type === 'end'

  return (
    <div className="space-y-3">
      {errors.length > 0 && (
        <div className="space-y-1">
          {errors.map((err, i) => (
            <div key={i} className="flex items-center gap-1.5 text-xs text-red-600">
              <AlertCircle className="w-3.5 h-3.5" />
              {err}
            </div>
          ))}
        </div>
      )}

      <div>
        <label className="block text-xs font-medium text-slate-600 mb-1">{t('sd.stepName')}</label>
        <Input value={step.name} onChange={(e) => onChange({ ...step, name: e.target.value })} />
      </div>

      {!isFixed && (
        <>
          <div>
            <label className="block text-xs font-medium text-slate-600 mb-1">{t('sd.stepType')}</label>
            <select
              value={step.type}
              onChange={(e) => onChange({ ...step, type: e.target.value as SagaStep['type'] })}
              className="w-full text-sm border border-slate-200 rounded-md px-3 py-2 bg-white"
            >
              {SAGA_STEP_TYPES.map((t) => (
                <option key={t.value} value={t.value}>
                  {t.label}
                </option>
              ))}
            </select>
          </div>

          <div>
            <label className="block text-xs font-medium text-slate-600 mb-1">{t('sd.service')}</label>
            <select
              value={step.service || ''}
              onChange={(e) => onChange({ ...step, service: e.target.value || undefined })}
              className="w-full text-sm border border-slate-200 rounded-md px-3 py-2 bg-white"
            >
              <option value="">-- {t('sd.selectService')} --</option>
              {SAGA_SERVICES.map((s) => (
                <option key={s} value={s}>
                  {s}
                </option>
              ))}
            </select>
          </div>

          <div>
            <label className="block text-xs font-medium text-slate-600 mb-1">{t('sd.action')}</label>
            <Input
              value={step.action || ''}
              onChange={(e) => onChange({ ...step, action: e.target.value })}
              placeholder="inventory.Reserve"
            />
          </div>

          <div className="grid grid-cols-2 gap-2">
            <div>
              <label className="block text-xs font-medium text-slate-600 mb-1">{t('sd.timeout')}</label>
              <Input
                value={step.timeout || ''}
                onChange={(e) => onChange({ ...step, timeout: e.target.value })}
                placeholder="5s"
              />
            </div>
            <div>
              <label className="block text-xs font-medium text-slate-600 mb-1">{t('sd.retry')}</label>
              <Input
                type="number"
                value={step.retry ?? ''}
                onChange={(e) =>
                  onChange({ ...step, retry: e.target.value ? parseInt(e.target.value, 10) : undefined })
                }
                placeholder="0"
              />
            </div>
          </div>

          <div>
            <label className="block text-xs font-medium text-slate-600 mb-1">{t('sd.compensation')}</label>
            <Input
              value={step.compensation || ''}
              onChange={(e) => onChange({ ...step, compensation: e.target.value })}
              placeholder="inventory.Release"
            />
          </div>

          <div>
            <label className="block text-xs font-medium text-slate-600 mb-1">{t('sd.waitCondition')}</label>
            <Input
              value={step.wait || ''}
              onChange={(e) => onChange({ ...step, wait: e.target.value })}
              placeholder="rpc-response / payment.completed"
            />
          </div>

          {/* on_result */}
          <div>
            <label className="block text-xs font-medium text-slate-600 mb-1">{t('sd.onResult')}</label>
            <div className="space-y-1.5">
              {step.onResult &&
                Object.entries(step.onResult).map(([k, v]) => (
                  <div key={k} className="flex items-center gap-1.5">
                    <Badge tone="info" className="text-[10px]">{k}</Badge>
                    <span className="text-xs text-slate-600 flex-1 truncate">{v}</span>
                    <button
                      onClick={() => {
                        const next = { ...step.onResult }
                        delete next[k]
                        onChange({ ...step, onResult: Object.keys(next).length ? next : undefined })
                      }}
                      className="text-slate-400 hover:text-red-500"
                    >
                      <Trash2 className="w-3 h-3" />
                    </button>
                  </div>
                ))}
              <div className="flex items-center gap-1.5">
                <Input
                  value={onResultKey}
                  onChange={(e) => setOnResultKey(e.target.value)}
                  placeholder="PASS"
                  className="!text-xs"
                />
                <Input
                  value={onResultValue}
                  onChange={(e) => setOnResultValue(e.target.value)}
                  placeholder="next"
                  className="!text-xs"
                />
                <Button
                  size="sm"
                  variant="ghost"
                  onClick={() => {
                    if (!onResultKey.trim()) return
                    onChange({
                      ...step,
                      onResult: { ...(step.onResult || {}), [onResultKey.trim()]: onResultValue.trim() || 'next' },
                    })
                    setOnResultKey('')
                    setOnResultValue('')
                  }}
                >
                  <Plus className="w-3.5 h-3.5" />
                </Button>
              </div>
            </div>
          </div>

          <div>
            <label className="block text-xs font-medium text-slate-600 mb-1">{t('sd.notes')}</label>
            <textarea
              value={step.notes || ''}
              onChange={(e) => onChange({ ...step, notes: e.target.value })}
              className="w-full text-sm border border-slate-200 rounded-md px-3 py-2 focus:outline-none focus:ring-2 focus:ring-primary-500 min-h-[50px]"
            />
          </div>

          <div className="pt-2">
            <Button
              size="sm"
              variant="ghost"
              className="w-full text-red-600 hover:text-red-700 hover:bg-red-50"
              onClick={() => onDelete(step.id)}
            >
              <Trash2 className="w-3.5 h-3.5 mr-1" />
              {t('sd.deleteStep')}
            </Button>
          </div>
        </>
      )}
    </div>
  )
}
