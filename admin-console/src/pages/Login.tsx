import { useMemo, useState } from 'react'
import { useTranslation } from 'react-i18next'
import { Navigate, useLocation, useNavigate } from 'react-router-dom'
import { ShoppingBag, ShieldCheck, Eye, EyeOff, AlertCircle } from 'lucide-react'
import Input from '@/components/ui/Input'
import Button from '@/components/ui/Button'
import { setAuth, getToken, isTokenExpired } from '@/services/auth'
import { authApi } from '@/services/api'
import { useConsole } from '@/contexts/ConsoleContext'
import { apiErrorMessage } from '@/utils/errors'

const DEV_ROLE_KEYS = [
  'sys_admin',
  'ops',
  'ops_lead',
  'cs',
  'cs_ext',
  'fin',
  'ecom_mgr',
  'risk_rev',
  'integrator',
  'security',
  'auditor',
  'store_manager',
  'fraud_analyst',
  'sa',
  'viewer',
]

export default function Login() {
  const { t } = useTranslation()
  const navigate = useNavigate()
  const location = useLocation()
  const { refreshWorkspaces } = useConsole()
  const [username, setUsername] = useState('')
  const [password, setPassword] = useState('')
  const [showPassword, setShowPassword] = useState(false)
  const [loading, setLoading] = useState(false)
  const [error, setError] = useState<string | null>(null)
  const [fieldErrors, setFieldErrors] = useState<{ username?: string; password?: string }>({})
  const [selectedRole, setSelectedRole] = useState('')
  const isDev = (import.meta as any).env?.DEV === true
  const searchParams = useMemo(() => new URLSearchParams(location.search), [location.search])
  const reason = searchParams.get('reason')
  const fromState = (location.state as any)?.from
  const fromPath = typeof fromState?.pathname === 'string' && !fromState.pathname.startsWith('/login')
    ? `${fromState.pathname}${fromState.search || ''}${fromState.hash || ''}`
    : null
  const existingToken = getToken()

  if (existingToken && !isTokenExpired(existingToken)) {
    return <Navigate to={fromPath || '/dashboard'} replace />
  }

  const validate = () => {
    const next: { username?: string; password?: string } = {}
    if (!username.trim()) next.username = t('login.usernameRequired', { defaultValue: 'Please enter your username' })
    if (!password) next.password = t('login.passwordRequired', { defaultValue: 'Please enter your password' })
    setFieldErrors(next)
    return Object.keys(next).length === 0
  }

  const onSubmit = async (e: React.FormEvent) => {
    e.preventDefault()
    if (!validate()) return
    setLoading(true)
    setError(null)
    try {
      const result = await authApi.login(username.trim(), password)
      if (!result?.success || !result?.token) {
        setError(t('login.errorInvalid'))
        return
      }
      setAuth(result.token, result.roles, result.userId)
      const ok = await refreshWorkspaces()
      if (!ok) {
        setError(t('errors.workspaceFailed', { defaultValue: 'Failed to load workspaces. Please retry or contact an administrator.' }))
        return
      }
      if (fromPath) {
        navigate(fromPath, { replace: true })
        return
      }
      const primaryRole = result.roles?.[0]
      let landing = '/dashboard'
      if (primaryRole === 'fraud_analyst') landing = '/oc/orders?status=RISK_REVIEW'
      else if (primaryRole === 'sa') landing = '/commerce'
      else if (primaryRole === 'store_manager') landing = '/oc/stores'
      navigate(landing, { replace: true })
    } catch (err: any) {
      setError(apiErrorMessage(err, t, 'login.errorBackend'))
    } finally {
      setLoading(false)
    }
  }

  return (
    <div className="min-h-screen flex items-center justify-center bg-surface-page px-4 py-6">
      <div className="w-full max-w-md">
        <div className="bg-surface-card rounded-xl shadow-lg border border-surface-border p-6 sm:p-8">
          <div className="flex flex-col items-center mb-6">
            <div className="w-14 h-14 rounded-xl bg-primary-700 flex items-center justify-center mb-4">
              <ShoppingBag className="w-7 h-7 text-white" aria-hidden="true" />
            </div>
            <h1 className="text-xl font-bold text-surface-ink">{t('login.title')}</h1>
            <p className="text-sm text-surface-muted mt-1">{t('login.subtitle')}</p>
          </div>

          {reason && (
            <div role="status" className="mb-4 flex items-start gap-2 text-xs text-status-warning bg-status-warning-bg border border-status-warning-border rounded-lg px-3 py-2">
              <AlertCircle className="w-4 h-4 shrink-0 mt-0.5" aria-hidden="true" />
              <span>{reason === 'timeout' ? t('login.sessionTimeout', { defaultValue: 'Your session expired due to inactivity. Please sign in again.' }) : t('login.sessionExpired', { defaultValue: 'Your session has expired. Please sign in again.' })}</span>
            </div>
          )}

          <form onSubmit={onSubmit} className="space-y-4" noValidate>
            <Input
              label={t('login.username')}
              placeholder={t('login.usernamePlaceholder')}
              value={username}
              onChange={(e) => {
                setUsername(e.target.value)
                if (fieldErrors.username) setFieldErrors((prev) => ({ ...prev, username: undefined }))
              }}
              autoComplete="username"
              required
              error={fieldErrors.username}
            />
            <div className="relative">
              <Input
                label={t('login.password')}
                type={showPassword ? 'text' : 'password'}
                placeholder={t('login.passwordPlaceholder')}
                value={password}
                onChange={(e) => {
                  setPassword(e.target.value)
                  if (fieldErrors.password) setFieldErrors((prev) => ({ ...prev, password: undefined }))
                }}
                autoComplete="current-password"
                required
                error={fieldErrors.password}
                className="pr-12"
              />
              <button
                type="button"
                onClick={() => setShowPassword((prev) => !prev)}
                aria-label={showPassword ? t('login.hidePassword', { defaultValue: 'Hide password' }) : t('login.showPassword', { defaultValue: 'Show password' })}
                className="absolute right-1.5 top-[30px] inline-flex h-9 w-9 items-center justify-center rounded-lg text-surface-muted hover:bg-surface-subtle"
              >
                {showPassword ? <EyeOff className="w-4 h-4" aria-hidden="true" /> : <Eye className="w-4 h-4" aria-hidden="true" />}
              </button>
            </div>
            {!isDev && (
              <div className="flex items-start gap-2 text-xs text-surface-muted bg-surface-subtle border border-surface-border rounded-lg px-3 py-2">
                <ShieldCheck className="w-4 h-4 flex-shrink-0 mt-0.5" aria-hidden="true" />
                <span>{t('login.ssoNotice')}</span>
              </div>
            )}
            {isDev && (
              <div className="border border-surface-border rounded-lg p-3 bg-surface-subtle/60">
                <label className="block text-xs font-medium text-surface-secondary mb-1.5" htmlFor="dev-role">
                  {t('login.devAccess')}
                </label>
                <select
                  id="dev-role"
                  aria-describedby="dev-role-hint"
                  className="w-full min-h-[40px] rounded-lg border border-surface-border-strong bg-surface-card px-3 py-2 text-sm text-surface-ink focus:outline-none focus:ring-2 focus:ring-primary-500"
                  value={selectedRole}
                  onChange={(e) => {
                    const role = e.target.value
                    setSelectedRole(role)
                    if (role) setUsername(role)
                  }}
                >
                  <option value="">{t('login.selectRole')}</option>
                  {DEV_ROLE_KEYS.map((key) => (
                    <option key={key} value={key}>{t(`roles.${key}`)}</option>
                  ))}
                </select>
                <p id="dev-role-hint" className="text-xs text-surface-muted mt-1.5">{t('login.devRoleHint')}</p>
              </div>
            )}
            {error && (
              <div role="alert" className="text-xs text-status-error bg-status-error-bg border border-status-error-border rounded-lg px-3 py-2">
                {error}
              </div>
            )}
            <Button type="submit" size="lg" className="w-full mt-2" loading={loading} disabled={loading}>
              {loading ? t('login.signingIn') : t('login.signIn')}
            </Button>
          </form>
        </div>
        <p className="text-center text-xs text-surface-muted mt-4">Commerce Engine Admin Console</p>
      </div>
    </div>
  )
}
