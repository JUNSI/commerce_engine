import { useTranslation } from 'react-i18next'
import { AlertTriangle, Info, Loader2, RefreshCw, Radio } from 'lucide-react'
import Button from '@/components/ui/Button'

export type CatalogSourceNoticeKind = 'loading' | 'backend-static' | 'registry' | 'static-fallback'

interface CatalogSourceNoticeProps {
  kind: CatalogSourceNoticeKind
  resource: 'event' | 'grpc'
  endpoint?: string
  errorMessage?: string
  onRetry?: () => void
  retrying?: boolean
}

export default function CatalogSourceNotice({
  kind,
  resource,
  endpoint,
  errorMessage,
  onRetry,
  retrying = false,
}: CatalogSourceNoticeProps) {
  const { t } = useTranslation()

  const tone =
    kind === 'registry'
      ? 'border-status-success-border bg-status-success-bg text-status-success'
      : kind === 'backend-static'
        ? 'border-status-info-border bg-status-info-bg text-status-info'
        : kind === 'static-fallback'
          ? 'border-status-warning-border bg-status-warning-bg text-status-warning'
          : 'border-surface-border bg-surface-subtle text-surface-secondary'

  const Icon =
    kind === 'loading'
      ? Loader2
      : kind === 'registry'
        ? Radio
        : kind === 'static-fallback'
          ? AlertTriangle
          : Info

  let label: string
  if (kind === 'loading') {
    label = t('devportal.sourceLoading', { defaultValue: '正在加载后端参考定义…' })
  } else if (kind === 'backend-static') {
    label =
      resource === 'event'
        ? t('devportal.backendStaticEventNotice', {
            defaultValue: '后端内置参考定义（静态），非实时注册表',
          })
        : t('devportal.backendStaticGrpcNotice', {
            defaultValue: '后端内置 gRPC 参考定义（静态），非实时注册表',
          })
  } else if (kind === 'registry') {
    label = t('devportal.registryNotice', { defaultValue: '数据来自实时运行时注册表' })
  } else {
    label = t('devportal.staticFallbackNoticeV2', {
      defaultValue: '后端接口不可用，当前显示静态回退版本',
    })
  }

  const endpointLabel =
    kind === 'backend-static' && endpoint
      ? t('devportal.sourceEndpoint', { endpoint, defaultValue: `来源接口：${endpoint}` })
      : ''

  return (
    <div
      role={kind === 'static-fallback' ? 'alert' : 'status'}
      aria-live={kind === 'static-fallback' ? 'assertive' : 'polite'}
      className={`flex flex-wrap items-center gap-2 px-3 py-2 rounded-md border text-xs ${tone}`}
    >
      <Icon
        className={`w-4 h-4 shrink-0 ${kind === 'loading' ? 'animate-spin' : ''}`}
        aria-hidden="true"
      />
      <span className="min-w-0 break-words">{label}</span>
      {endpointLabel && <span className="min-w-0 break-all opacity-90">· {endpointLabel}</span>}
      {kind === 'static-fallback' && errorMessage && (
        <span className="basis-full sm:basis-auto min-w-0 break-words">
          {t('devportal.sourceErrorReason', { message: errorMessage, defaultValue: `原因：${errorMessage}` })}
        </span>
      )}
      {kind === 'static-fallback' && onRetry && (
        <Button
          variant="secondary"
          size="sm"
          loading={retrying}
          onClick={onRetry}
          className="ml-auto shrink-0"
        >
          <RefreshCw className="w-3.5 h-3.5" aria-hidden="true" />
          {t('common.retry', { defaultValue: '重试' })}
        </Button>
      )}
    </div>
  )
}
