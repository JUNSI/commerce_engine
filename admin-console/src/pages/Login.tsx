import NativeSelect from '@/components/ui/NativeSelect'
import { useEffect, useMemo, useRef, useState } from 'react'
import { useTranslation } from 'react-i18next'
import { Navigate, useLocation, useNavigate } from 'react-router-dom'
import { ShoppingBag, ShieldCheck, Eye, EyeOff, AlertCircle } from 'lucide-react'
import Input from '@/components/ui/Input'
import Button from '@/components/ui/Button'
import { setAuth, getToken, isTokenExpired, clearAuth } from '@/services/auth'
import { authApi, resetApiGeneration } from '@/services/api'
import { useQuery } from '@tanstack/react-query'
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
  const clearFailedBootstrap = () => {
    clearAuth()
    resetApiGeneration()
  }
  const oidcCode = searchParams.get('code')
  const oidcState = searchParams.get('state')
  const callbackHandled = useRef(false)
  const [oidcLoading, setOidcLoading] = useState(false)
  const oidcStatusQuery = useQuery({
    queryKey: ['admin-oidc-status'],
    queryFn: () => authApi.oidcStatus(),
    retry: false,
    enabled: !oidcCode && !oidcState,
  })

  useEffect(() => {
    if (!oidcCode || !oidcState || callbackHandled.current) return
    callbackHandled.current = true
    setLoading(true)
    setError(null)
    authApi.oidcCallback({ code: oidcCode, state: oidcState })
      .then(async (result) => {
        if (!result?.token) {
          setError(t('login.oidcFailed', { defaultValue: 'OIDC login failed: no access token returned' }))
          return
        }
        setAuth(result.token, result.roles || [], result.userId || result.username || 'oidc')
        if (result.refreshToken) {
          try { sessionStorage.setItem('ce_oidc_refresh_token', result.refreshToken) } catch { /* ignore */ }
        }
        const ok = await refreshWorkspaces()
        if (!ok) {
          clearFailedBootstrap()
          setError(t('errors.workspaceFailed', { defaultValue: 'Failed to load workspaces. Please retry or contact an administrator.' }))
          return
        }
        navigate(fromPath || '/dashboard', { replace: true })
      })
      .catch((err: any) => {
        setError(apiErrorMessage(err, t, 'login.oidcFailed'))
      })
      .finally(() => setLoading(false))
  }, [oidcCode, oidcState, fromPath, navigate, refreshWorkspaces, t])

  const onOidcLogin = async () => {
    setOidcLoading(true)
    setError(null)
    try {
      const auth = await authApi.oidcAuthorize()
      if (!auth?.authorizationUrl) {
        setError(t('login.oidcUnavailable', { defaultValue: 'OIDC authorization endpoint did not return a redirect URL' }))
        return
      }
      try { sessionStorage.setItem('ce_oidc_state', auth.state || '') } catch { /* ignore */ }
      window.location.assign(auth.authorizationUrl)
    } catch (err: any) {
      setError(apiErrorMessage(err, t, 'login.oidcFailed'))
    } finally {
      setOidcLoading(false)
    }
  }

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
        clearFailedBootstrap()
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
    <div className="login-shell relative min-h-screen flex items-center justify-center px-4 py-10">
      <div className="relative w-full max-w-[460px]">
        <div className="relative overflow-hidden bg-surface-card rounded-md shadow-lg border border-surface-border p-7 sm:p-9">
          <span className="pointer-events-none absolute inset-x-0 top-0 h-px bg-gradient-to-r from-transparent via-gold-400/80 to-transparent" aria-hidden="true" />
          <div className="flex flex-col items-center mb-7">
            <div className="relative w-16 h-16 rounded-md bg-gradient-to-br from-primary-800 to-primary-900 ring-1 ring-gold-400/50 shadow-sm flex items-center justify-center mb-5">
              <span className="absolute inset-1.5 rounded-md border border-gold-300/25" aria-hidden="true" />
              <ShoppingBag className="relative w-7 h-7 text-sidebar-gold" aria-hidden="true" />
            </div>
            <div className="text-xs font-medium uppercase tracking-[0.24em] text-gold-700 mb-2">
              {t('login.brandEyebrow', { defaultValue: 'RICHEMONT GROUP' })}
            </div>
            <h1 className="font-display text-[26px] font-semibold leading-[1.25] tracking-normal text-surface-ink sm:text-[30px]">{t('login.title')}</h1>
            <p className="text-sm text-surface-secondary mt-1.5">{t('login.subtitle')}</p>
          </div>

          {reason && (
            <div role="status" className="mb-4 flex items-start gap-2 text-xs text-status-warning bg-status-warning-bg border border-status-warning-border rounded-md px-3 py-2">
              <AlertCircle className="w-4 h-4 shrink-0 mt-0.5" aria-hidden="true" />
              <span>{reason === 'timeout' ? t('login.sessionTimeout', { defaultValue: 'Your session expired due to inactivity. Please sign in again.' }) : t('login.sessionExpired', { defaultValue: 'Your session has expired. Please sign in again.' })}</span>
            </div>
          )}

          {oidcStatusQuery.data?.ready && (
            <div className="mb-4 space-y-2">
              <Button
                type="button"
                variant="secondary"
                size="lg"
                className="w-full"
                loading={oidcLoading}
                disabled={loading || oidcLoading}
                onClick={() => void onOidcLogin()}
              >
                <ShieldCheck className="w-4 h-4" aria-hidden="true" />
                {t('login.ssoSignIn', { defaultValue: 'Sign in with SSO (OIDC)' })}
              </Button>
              <div className="flex items-center gap-2 text-xs uppercase tracking-wider text-surface-muted">
                <span className="h-px flex-1 bg-surface-border" />
                {t('login.orDevLogin', { defaultValue: 'or sign in below' })}
                <span className="h-px flex-1 bg-surface-border" />
              </div>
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
                className="absolute right-1.5 top-[29px] inline-flex h-9 w-9 items-center justify-center rounded-md text-surface-muted hover:bg-gold-50 hover:text-primary-800"
              >
                {showPassword ? <EyeOff className="w-4 h-4" aria-hidden="true" /> : <Eye className="w-4 h-4" aria-hidden="true" />}
              </button>
            </div>
            {!isDev && (
              <div className="flex items-start gap-2 text-xs text-surface-muted bg-surface-subtle border border-surface-border rounded-md px-3 py-2">
                <ShieldCheck className="w-4 h-4 flex-shrink-0 mt-0.5" aria-hidden="true" />
                <span>{t('login.ssoNotice')}</span>
              </div>
            )}
            {isDev && (
              <div className="border border-gold-200/70 rounded-md p-4 bg-gold-50/50">
                <label className="block text-xs font-medium text-surface-secondary mb-1.5" htmlFor="dev-role">
                  {t('login.devAccess')}
                </label>
                <NativeSelect
                  id="dev-role"
                  aria-describedby="dev-role-hint"
                  className="w-full min-h-[40px] rounded-md border border-surface-border-strong bg-surface-card px-3 py-2 text-sm text-surface-ink focus:outline-none focus:ring-2 focus:ring-gold-600/70 focus:border-gold-600"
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
                </NativeSelect>
                <p id="dev-role-hint" className="text-xs text-surface-muted mt-1.5">{t('login.devRoleHint')}</p>
              </div>
            )}
            {error && (
              <div role="alert" className="text-xs text-status-error bg-status-error-bg border border-status-error-border rounded-md px-3 py-2">
                {error}
              </div>
            )}
            <Button type="submit" size="lg" className="w-full mt-2" loading={loading} disabled={loading}>
              {loading ? t('login.signingIn') : t('login.signIn')}
            </Button>
          </form>
        </div>
        <p className="text-center text-xs text-surface-muted mt-5 tracking-wide">Commerce Engine · Richemont Group</p>
      </div>
    </div>
  )
}
