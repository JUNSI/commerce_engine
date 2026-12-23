import type { ReactNode } from 'react'
import { useTranslation } from 'react-i18next'
import { AlertTriangle } from 'lucide-react'
import type { RuntimeMetricsTarget } from '@/services/api'
import {
  formatAgeSeconds,
  formatBytes,
  formatInteger,
  formatMs,
  formatPercent,
  formatUptime,
  isNum,
} from './monitoringFormat'

interface Tile {
  label: string
  value: string
  hint?: string
  missing: boolean
  tone?: 'default' | 'danger' | 'warning'
}

function MetricTile({ tile }: { tile: Tile }) {
  const { t } = useTranslation()
  const valueTone = tile.tone === 'danger' && !tile.missing
    ? 'text-status-error'
    : tile.tone === 'warning' && !tile.missing
      ? 'text-status-warning'
      : 'text-surface-ink'
  return (
    <div className="rounded-md border border-surface-border bg-surface-card p-3">
      <div className="text-xs text-surface-muted">{tile.label}</div>
      <div
        className={`mt-1 break-words text-lg font-semibold tabular-nums ${tile.missing ? 'text-surface-muted' : valueTone}`}
        title={tile.missing ? t('monitoring.notCollected', { defaultValue: 'Not collected' }) : undefined}
      >
        {tile.missing ? '—' : tile.value}
      </div>
      {tile.hint && !tile.missing && <div className="mt-0.5 text-xs text-surface-muted">{tile.hint}</div>}
    </div>
  )
}

function Tile({ label, value, hint, missing, tone }: Tile) {
  return <MetricTile tile={{ label, value, hint, missing: Boolean(missing), tone }} />
}

function Section({
  id,
  title,
  hint,
  tiles,
  headingLevel,
}: {
  id: string
  title: string
  hint: string
  tiles: Tile[]
  headingLevel: 2 | 3
}) {
  const { t } = useTranslation()
  const HeadingTag = (headingLevel === 2 ? 'h2' : 'h3') as 'h2' | 'h3'
  const hasAny = tiles.some((tile) => !tile.missing)
  const headingClass = headingLevel === 2
    ? 'text-base font-semibold text-surface-ink'
    : 'text-sm font-semibold text-surface-ink'
  return (
    <section
      aria-labelledby={id}
      className="space-y-3 rounded-md border border-surface-border bg-surface-card p-4 text-surface-ink sm:p-5"
    >
      <div>
        <HeadingTag id={id} className={headingClass}>{title}</HeadingTag>
        <p className="mt-1 text-xs leading-relaxed text-surface-muted">{hint}</p>
      </div>
      {hasAny ? (
        <div className="grid grid-cols-2 gap-3 lg:grid-cols-4">
          {tiles.map((tile) => <Tile key={tile.label} {...tile} />)}
        </div>
      ) : (
        <p className="rounded-md border border-dashed border-surface-border bg-surface-page px-3 py-2 text-xs text-surface-muted">
          {t('monitoring.sectionUnavailable', {
            defaultValue: 'Not collected — this runtime does not expose these metrics.',
          })}
        </p>
      )}
    </section>
  )
}

/**
 * Renders the ops monitoring key points of one runtime from real actuator metrics:
 * resources, HTTP traffic/errors, DB pool, messaging backlog/DLQ and log errors.
 * Missing values stay "—" (not collected) and an unreachable runtime reports its
 * failure reason instead of fabricated zeros.
 */
export function RuntimeMetricsSections({
  target,
  headingLevel = 2,
  idPrefix = 'runtime-metrics',
}: {
  target: RuntimeMetricsTarget | null | undefined
  headingLevel?: 2 | 3
  idPrefix?: string
}) {
  const { t } = useTranslation()
  if (!target) return null
  if (!target.available) {
    return (
      <div
        role="status"
        className="flex items-start gap-2 rounded-md border border-status-warning-border bg-status-warning-bg p-4 text-xs text-status-warning"
      >
        <AlertTriangle className="mt-0.5 h-4 w-4 shrink-0" aria-hidden="true" />
        <div className="min-w-0">
          <p className="text-sm font-medium">
            {t('monitoring.metricsUnavailable', {
              reason: target.error || 'UNAVAILABLE',
              defaultValue: 'Runtime metrics unavailable: {{reason}}',
            })}
          </p>
          <p className="mt-0.5 leading-relaxed">
            {t('monitoring.metricsUnavailableHint', {
              defaultValue: 'The runtime did not respond to actuator metrics; values are omitted instead of shown as zero.',
            })}
          </p>
        </div>
      </div>
    )
  }

  const res = target.resources || {}
  const traf = target.traffic || {}
  const db = target.database || {}
  const msg = target.messaging || {}
  const logs = target.logs || {}

  const diskUsageRatio = isNum(res.diskTotalBytes) && res.diskTotalBytes > 0 && isNum(res.diskFreeBytes)
    ? (res.diskTotalBytes - res.diskFreeBytes) / res.diskTotalBytes
    : null

  const resourceTiles: Tile[] = [
    { label: t('monitoring.cpuUsage', { defaultValue: 'CPU usage' }), value: formatPercent(res.cpuUsage), missing: !isNum(res.cpuUsage) },
    { label: t('monitoring.systemCpu', { defaultValue: 'System CPU' }), value: formatPercent(res.systemCpuUsage), missing: !isNum(res.systemCpuUsage) },
    {
      label: t('monitoring.heapUsage', { defaultValue: 'Heap usage' }),
      value: formatPercent(res.heapUsageRatio),
      hint: `${formatBytes(res.heapUsedBytes)} / ${formatBytes(res.heapMaxBytes)}`,
      missing: !isNum(res.heapUsageRatio),
    },
    { label: t('monitoring.threads', { defaultValue: 'Live threads' }), value: formatInteger(res.threadsLive), missing: !isNum(res.threadsLive) },
    { label: t('monitoring.uptime', { defaultValue: 'Uptime' }), value: formatUptime(res.uptimeSeconds), missing: !isNum(res.uptimeSeconds) },
    {
      label: t('monitoring.diskUsage', { defaultValue: 'Disk usage' }),
      value: formatPercent(diskUsageRatio),
      hint: `${formatBytes(res.diskFreeBytes)} / ${formatBytes(res.diskTotalBytes)}`,
      missing: diskUsageRatio === null,
    },
  ]

  const trafficTiles: Tile[] = [
    { label: t('monitoring.totalRequests', { defaultValue: 'Total requests' }), value: formatInteger(traf.totalRequests), missing: !isNum(traf.totalRequests) },
    { label: t('monitoring.successRequests', { defaultValue: 'Successful requests' }), value: formatInteger(traf.successCount), missing: !isNum(traf.successCount) },
    { label: t('monitoring.clientErrors', { defaultValue: '4xx responses' }), value: formatInteger(traf.clientErrorCount), missing: !isNum(traf.clientErrorCount) },
    {
      label: t('monitoring.serverErrors', { defaultValue: '5xx responses' }),
      value: formatInteger(traf.serverErrorCount),
      missing: !isNum(traf.serverErrorCount),
      tone: isNum(traf.serverErrorCount) && traf.serverErrorCount > 0 ? 'danger' : 'default',
    },
    {
      label: t('monitoring.serverErrorRate', { defaultValue: '5xx rate' }),
      value: formatPercent(traf.serverErrorRate, 2),
      missing: !isNum(traf.serverErrorRate),
      tone: isNum(traf.serverErrorRate) && traf.serverErrorRate > 0 ? 'danger' : 'default',
    },
    { label: t('monitoring.avgLatency', { defaultValue: 'Average latency' }), value: formatMs(traf.avgLatencyMs), missing: !isNum(traf.avgLatencyMs) },
    { label: t('monitoring.maxLatency', { defaultValue: 'Max latency' }), value: formatMs(traf.maxLatencyMs), missing: !isNum(traf.maxLatencyMs) },
    { label: t('monitoring.activeRequests', { defaultValue: 'In-flight requests' }), value: formatInteger(traf.activeRequests), missing: !isNum(traf.activeRequests) },
  ]

  const databaseTiles: Tile[] = [
    { label: t('monitoring.dbActive', { defaultValue: 'Active connections' }), value: formatInteger(db.active), missing: !isNum(db.active) },
    { label: t('monitoring.dbIdle', { defaultValue: 'Idle connections' }), value: formatInteger(db.idle), missing: !isNum(db.idle) },
    {
      label: t('monitoring.dbPending', { defaultValue: 'Pending acquisitions' }),
      value: formatInteger(db.pending),
      missing: !isNum(db.pending),
      tone: isNum(db.pending) && db.pending > 0 ? 'warning' : 'default',
    },
    { label: t('monitoring.dbMax', { defaultValue: 'Pool max' }), value: formatInteger(db.max), missing: !isNum(db.max) },
    {
      label: t('monitoring.dbTimeout', { defaultValue: 'Acquisition timeouts' }),
      value: formatInteger(db.timeoutCount),
      missing: !isNum(db.timeoutCount),
      tone: isNum(db.timeoutCount) && db.timeoutCount > 0 ? 'danger' : 'default',
    },
  ]

  const inboxIdle = isNum(msg.inboxPending) && msg.inboxPending === 0
  const outboxIdle = isNum(msg.outboxPending) && msg.outboxPending === 0
  const messagingTiles: Tile[] = [
    {
      label: t('monitoring.inboxPending', { defaultValue: 'Inbox pending' }),
      value: formatInteger(msg.inboxPending),
      missing: !isNum(msg.inboxPending),
      tone: isNum(msg.inboxPending) && msg.inboxPending > 0 ? 'warning' : 'default',
    },
    {
      label: t('monitoring.inboxOldest', { defaultValue: 'Inbox oldest age' }),
      value: formatAgeSeconds(msg.inboxOldestAgeSeconds),
      missing: !isNum(msg.inboxOldestAgeSeconds) || inboxIdle,
      tone: isNum(msg.inboxOldestAgeSeconds) && msg.inboxOldestAgeSeconds > 300 ? 'danger' : 'default',
    },
    {
      label: t('monitoring.outboxPending', { defaultValue: 'Outbox pending' }),
      value: formatInteger(msg.outboxPending),
      missing: !isNum(msg.outboxPending),
      tone: isNum(msg.outboxPending) && msg.outboxPending > 0 ? 'warning' : 'default',
    },
    {
      label: t('monitoring.outboxOldest', { defaultValue: 'Outbox oldest age' }),
      value: formatAgeSeconds(msg.outboxOldestAgeSeconds),
      missing: !isNum(msg.outboxOldestAgeSeconds) || outboxIdle,
      tone: isNum(msg.outboxOldestAgeSeconds) && msg.outboxOldestAgeSeconds > 300 ? 'danger' : 'default',
    },
    {
      label: t('monitoring.dlqUnresolved', { defaultValue: 'Unresolved DLQ' }),
      value: formatInteger(msg.dlqUnresolved),
      missing: !isNum(msg.dlqUnresolved),
      tone: isNum(msg.dlqUnresolved) && msg.dlqUnresolved > 0 ? 'danger' : 'default',
    },
    {
      label: t('monitoring.logErrors', { defaultValue: 'Error logs' }),
      value: formatInteger(logs.errorCount),
      missing: !isNum(logs.errorCount),
      tone: isNum(logs.errorCount) && logs.errorCount > 0 ? 'warning' : 'default',
    },
    {
      label: t('monitoring.logWarns', { defaultValue: 'Warn logs' }),
      value: formatInteger(logs.warnCount),
      missing: !isNum(logs.warnCount),
    },
  ]

  return (
    <div className="space-y-4">
      <Section
        id={`${idPrefix}-resources`}
        title={t('monitoring.resources', { defaultValue: 'Resources' })}
        hint={t('monitoring.resourcesHint', { defaultValue: 'JVM heap/threads, process & system CPU and disk usage since runtime start.' })}
        tiles={resourceTiles}
        headingLevel={headingLevel}
      />
      <Section
        id={`${idPrefix}-traffic`}
        title={t('monitoring.traffic', { defaultValue: 'Traffic & errors' })}
        hint={t('monitoring.trafficHint', { defaultValue: 'HTTP server request counters since runtime start; 5xx count and rate expose failures.' })}
        tiles={trafficTiles}
        headingLevel={headingLevel}
      />
      <Section
        id={`${idPrefix}-database`}
        title={t('monitoring.database', { defaultValue: 'Database pool' })}
        hint={t('monitoring.databaseHint', { defaultValue: 'HikariCP connection pool saturation and acquisition timeouts.' })}
        tiles={databaseTiles}
        headingLevel={headingLevel}
      />
      <Section
        id={`${idPrefix}-messaging`}
        title={t('monitoring.messaging', { defaultValue: 'Messaging & failures' })}
        hint={t('monitoring.messagingHint', { defaultValue: 'Inbox/outbox backlog, oldest pending age, unresolved DLQ events and log error/warn counts.' })}
        tiles={messagingTiles}
        headingLevel={headingLevel}
      />
    </div>
  )
}

export function MetricValue({ children }: { children: ReactNode }) {
  return <span className="tabular-nums">{children}</span>
}
