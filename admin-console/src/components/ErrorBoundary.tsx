import { Component, type ErrorInfo, type ReactNode } from 'react'
import { AlertTriangle, RefreshCw } from 'lucide-react'
import i18n from '@/i18n'

interface ErrorBoundaryProps {
 children: ReactNode
}

interface ErrorBoundaryState {
 hasError: boolean
}

/**
 * Last-resort UI boundary. It never exposes raw stack traces or sensitive data,
 * and provides a localized reload action so a rendering failure does not leave
 * the console on a blank screen.
 */
export default class ErrorBoundary extends Component<ErrorBoundaryProps, ErrorBoundaryState> {
 state: ErrorBoundaryState = { hasError: false }

 static getDerivedStateFromError(): ErrorBoundaryState {
 return { hasError: true }
 }

 componentDidCatch(error: Error, info: ErrorInfo) {
 // Keep diagnostics in the browser console only; no user/transaction payload is rendered.
 console.error('[admin-console] render error', error?.name, error?.message, info?.componentStack)
 }

 componentDidMount() {
 i18n.on('languageChanged', this.onLanguageChanged)
 }

 componentWillUnmount() {
 i18n.off('languageChanged', this.onLanguageChanged)
 }

 private onLanguageChanged = () => this.forceUpdate()

 render() {
 if (!this.state.hasError) return this.props.children
 const title = i18n.t('errors.uiCrashTitle', { defaultValue: 'Something went wrong' })
 const description = i18n.t('errors.uiCrashDescription', {
 defaultValue: 'The console could not render this view. Reload to continue; no transaction data was changed.',
 })
 const reload = i18n.t('common.reload', { defaultValue: 'Reload' })
 return (
 <div className="min-h-screen flex items-center justify-center bg-surface-page p-6 text-surface-ink">
 <div role="alert" className="w-full max-w-md rounded-md border border-status-error-border bg-surface-card p-6 shadow-sm">
 <div className="flex items-start gap-3">
 <span className="mt-0.5 inline-flex h-9 w-9 shrink-0 items-center justify-center rounded-full bg-status-error-bg text-status-error">
 <AlertTriangle className="h-4 w-4" aria-hidden="true" />
 </span>
 <div className="min-w-0 space-y-2">
 <h1 className="text-base font-semibold text-surface-ink">{title}</h1>
 <p className="text-sm text-surface-secondary">{description}</p>
 <button
 type="button"
 onClick={() => window.location.reload()}
 className="inline-flex min-h-[44px] items-center gap-2 rounded-md bg-primary-700 px-4 py-2 text-sm font-medium text-white hover:bg-primary-800 focus:outline-none focus-visible:ring-2 focus-visible:ring-status-info/50"
 >
 <RefreshCw className="h-4 w-4" aria-hidden="true" />
 {reload}
 </button>
 </div>
 </div>
 </div>
 </div>
 )
 }
}
