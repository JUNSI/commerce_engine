import { useState } from 'react'
import { useTranslation } from 'react-i18next'
import { useNavigate } from 'react-router-dom'
import { ShoppingBag, ShieldCheck } from 'lucide-react'
import Input from '@/components/ui/Input'
import Button from '@/components/ui/Button'
import { setAuth } from '@/services/auth'
import { authApi } from '@/services/api'
import { useConsole } from '@/contexts/ConsoleContext'
import { apiErrorMessage } from '@/utils/errors'

const DEV_ROLES = [
  { key: 'sys_admin', label: 'System Admin' },
  { key: 'ops', label: 'OC Operator' },
  { key: 'ops_lead', label: 'OC Team Lead' },
  { key: 'cs', label: 'Customer Service' },
  { key: 'fin', label: 'Finance' },
  { key: 'ecom_mgr', label: 'E-commerce Manager' },
  { key: 'risk_rev', label: 'Risk Reviewer' },
  { key: 'integrator', label: 'Integrator' },
  { key: 'security', label: 'Security Officer' },
  { key: 'auditor', label: 'Auditor' },
  { key: 'store_manager', label: 'Store Manager' },
  { key: 'sa', label: 'Sales Associate' },
]

export default function Login() {
  const { t } = useTranslation()
  const navigate = useNavigate()
  const { refreshWorkspaces } = useConsole()
  const [username, setUsername] = useState('')
  const [password, setPassword] = useState('')
  const [loading, setLoading] = useState(false)
  const [error, setError] = useState<string | null>(null)
  const [selectedRole, setSelectedRole] = useState('')
  const isDev = (import.meta as any).env?.DEV === true

  const onSubmit = async (e: React.FormEvent) => {
    e.preventDefault()
    if (!username || !password) return
    setLoading(true)
    setError(null)
    try {
      const result = await authApi.login(username, password)
      if (!result?.success || !result?.token) {
        setError(t('login.errorInvalid'))
        return
      }
      setAuth(result.token, result.roles, result.userId)
      await refreshWorkspaces()
      const primaryRole = result.roles?.[0]
      let landing = '/dashboard'
      if (primaryRole === 'fraud_analyst') landing = '/oc/orders?status=RISK_REVIEW'
      else if (primaryRole === 'sa') landing = '/commerce'
      else if (primaryRole === 'store_manager') landing = '/oc/stores'
      navigate(landing)
    } catch (err: any) {
      setError(apiErrorMessage(err, t, 'login.errorBackend'))
    } finally {
      setLoading(false)
    }
  }

  return (
    <div className="min-h-screen flex items-center justify-center bg-surface-page dark:bg-slate-950 transition-colors px-4">
      <div className="w-full max-w-md">
        <div className="bg-white dark:bg-slate-800 rounded-2xl shadow-lg border border-surface-border dark:border-slate-700 p-8 transition-colors">
          <div className="flex flex-col items-center mb-8">
            <div className="w-14 h-14 rounded-xl bg-primary-700 flex items-center justify-center mb-4">
              <ShoppingBag className="w-7 h-7 text-white" />
            </div>
            <h1 className="text-xl font-bold text-surface-ink dark:text-slate-100">{t('login.title')}</h1>
            <p className="text-sm text-surface-muted dark:text-slate-400 mt-1">{t('login.subtitle')}</p>
          </div>

          <form onSubmit={onSubmit} className="space-y-4">
            <Input
              label={t('login.username')}
              placeholder={t('login.usernamePlaceholder')}
              value={username}
              onChange={(e) => setUsername(e.target.value)}
              autoComplete="username"
              required
            />
            <Input
              label={t('login.password')}
              type="password"
              placeholder={t('login.passwordPlaceholder')}
              value={password}
              onChange={(e) => setPassword(e.target.value)}
              autoComplete="current-password"
              required
            />
            {!isDev && (
              <div className="flex items-start gap-2 text-xs text-surface-muted bg-surface-page dark:bg-slate-900/50 border border-surface-border dark:border-slate-700 rounded-lg px-3 py-2">
                <ShieldCheck className="w-4 h-4 flex-shrink-0 mt-0.5" />
                <span>{t('login.ssoNotice')}</span>
              </div>
            )}
            {isDev && (
              <div className="border border-surface-border dark:border-slate-700 rounded-lg p-3 bg-surface-page dark:bg-slate-800/50">
                <label className="block text-xs font-medium text-surface-muted mb-1.5" htmlFor="dev-role">
                  {t('login.devAccess')}
                </label>
                <select
                  id="dev-role"
                  className="w-full rounded-lg border border-surface-border dark:border-slate-600 bg-white dark:bg-slate-800 px-3 py-2 text-sm text-surface-ink dark:text-slate-200 focus:outline-none focus:ring-2 focus:ring-primary-500"
                  value={selectedRole}
                  onChange={(e) => {
                    const role = e.target.value
                    setSelectedRole(role)
                    if (role) {
                      setUsername(role)
                    }
                  }}
                >
                  <option value="">{t('login.selectRole')}</option>
                  {DEV_ROLES.map((r) => (
                    <option key={r.key} value={r.key}>{r.label}</option>
                  ))}
                </select>
                <p className="text-[10px] text-surface-muted mt-1.5">{t('login.devRoleHint')}</p>
              </div>
            )}
            {error && (
              <div role="alert" className="text-xs text-status-error bg-rose-50 border border-rose-200 rounded-lg px-3 py-2">
                {error}
              </div>
            )}
            <Button type="submit" size="lg" className="w-full mt-2" disabled={loading}>
              {loading ? t('login.signingIn') : t('login.signIn')}
            </Button>
          </form>
        </div>
      </div>
    </div>
  )
}
