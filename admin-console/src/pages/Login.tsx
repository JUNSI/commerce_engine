import { useState } from 'react'
import { useTranslation } from 'react-i18next'
import { useNavigate } from 'react-router-dom'
import { ShoppingBag, ShieldCheck } from 'lucide-react'
import Input from '@/components/ui/Input'
import Button from '@/components/ui/Button'
import { createToken, setAuth } from '@/services/auth'
import { authApi } from '@/services/api'

/**
 * Role-to-permission mapping aligned with backend Role enum.
 *
 * NOTE: This is a development-mode login. In production, replace with
 * Keycloak/OIDC authentication flow. The auth-forwarder-service validates
 * JWT tokens against Keycloak JWKS. See auth-forwarder-service TokenValidator.
 */
const ALL_ROLES = [
  { key: 'ops', label: 'OC Operator' },
  { key: 'ops_lead', label: 'OC Team Lead' },
  { key: 'cs', label: 'Customer Service' },
  { key: 'cs_ext', label: 'External CS' },
  { key: 'fin', label: 'Finance' },
  { key: 'ecom_mgr', label: 'E-commerce Manager' },
  { key: 'risk_rev', label: 'Risk Reviewer' },
  { key: 'integrator', label: 'Integrator' },
  { key: 'sys_admin', label: 'System Admin' },
  { key: 'security', label: 'Security Officer' },
  { key: 'auditor', label: 'Auditor' },
  { key: 'store_manager', label: 'Store Manager' },
  { key: 'fraud_analyst', label: 'Fraud Analyst' },
  { key: 'sa', label: 'Sales Associate' },
]

const ROLE_MAP: Record<string, string[]> = {
  ops: ['ops'],
  ops_lead: ['ops_lead'],
  cs: ['cs'],
  cs_ext: ['cs_ext'],
  fin: ['fin'],
  ecom_mgr: ['ecom_mgr'],
  risk_rev: ['risk_rev'],
  integrator: ['integrator'],
  sys_admin: ['sys_admin'],
  security: ['security'],
  auditor: ['auditor'],
  store_manager: ['store_manager'],
  fraud_analyst: ['fraud_analyst'],
  sa: ['sa'],
}

function inferRoles(username: string): string[] {
  const key = username.toLowerCase()
  if (ROLE_MAP[key]) return ROLE_MAP[key]
  // Default fallback for demo accounts
  if (key.includes('admin')) return ['sys_admin']
  if (key.includes('ops')) return key.includes('lead') ? ['ops_lead'] : ['ops']
  if (key.includes('cs')) return key.includes('ext') ? ['cs_ext'] : ['cs']
  if (key.includes('finance') || key.includes('fin')) return ['fin']
  if (key.includes('ecom')) return ['ecom_mgr']
  if (key.includes('risk')) return ['risk_rev']
  if (key.includes('integrator') || key.includes('dev')) return ['integrator']
  if (key.includes('security')) return ['security']
  if (key.includes('audit')) return ['auditor']
  if (key.includes('store_manager')) return ['store_manager']
  if (key.includes('fraud')) return ['fraud_analyst']
  if (key === 'sa' || key.includes('sales')) return ['sa']
  return ['ops']
}

export default function Login() {
  const { t } = useTranslation()
  const navigate = useNavigate()
  const [username, setUsername] = useState('')
  const [password, setPassword] = useState('')
  const [loading, setLoading] = useState(false)
  const [needsMfa, setNeedsMfa] = useState(false)
  const [mfaCode, setMfaCode] = useState('')
  const [selectedRole, setSelectedRole] = useState('')

  const onSubmit = async (e: React.FormEvent) => {
    e.preventDefault()
    if (!username || !password) return
    setLoading(true)

    try {
      // Attempt real backend login first
      const result = await authApi.login(username, password)
      if (result.success && result.token) {
        setAuth(result.token, result.roles, result.userId)
        const primaryRole = result.roles[0]
        let landing = '/dashboard'
        if (primaryRole === 'fraud_analyst') landing = '/oc/orders?status=RISK_REVIEW'
        else if (primaryRole === 'sa') landing = '/oc/orders'
        else if (primaryRole === 'store_manager') landing = '/oc/stores'
        navigate(landing)
        return
      }
    } catch (err) {
      // Backend unavailable — fall back to local dev mode
      console.warn('Backend auth unavailable, using local dev mode', err)
    }

    // Local dev fallback (simulated Keycloak flow)
    setLoading(false)
    const roles = inferRoles(username)
    if ((roles.includes('sys_admin') || roles.includes('security')) && !needsMfa) {
      setNeedsMfa(true)
      return
    }
    completeLogin(roles)
  }

  const completeLogin = (roles: string[]) => {
    const token = createToken(username, roles)
    setAuth(token, roles, username)
    // Role-specific landing pages
    const primaryRole = roles[0]
    let landing = '/dashboard'
    if (primaryRole === 'fraud_analyst') landing = '/oc/orders?status=RISK_REVIEW'
    else if (primaryRole === 'sa') landing = '/oc/orders'
    else if (primaryRole === 'store_manager') landing = '/oc/stores'
    navigate(landing)
  }

  const onMfaSubmit = async (e: React.FormEvent) => {
    e.preventDefault()
    if (!mfaCode) return
    setLoading(true)
    // In local dev mode, MFA is simulated; skip backend call
    setTimeout(() => {
      setLoading(false)
      completeLogin(inferRoles(username))
    }, 300)
  }

  return (
    <div className="min-h-screen flex items-center justify-center bg-slate-100 dark:bg-slate-900 transition-colors">
      <div className="w-full max-w-md">
        <div className="bg-white dark:bg-slate-800 rounded-2xl shadow-lg border border-slate-200 dark:border-slate-700 p-8 transition-colors">
          <div className="flex flex-col items-center mb-8">
            <div className="w-14 h-14 rounded-xl bg-gradient-to-br from-commerce-core to-commerce-api flex items-center justify-center mb-4">
              <ShoppingBag className="w-7 h-7 text-white" />
            </div>
            <h1 className="text-xl font-bold text-slate-800 dark:text-slate-100">{t('login.title')}</h1>
            <p className="text-sm text-slate-500 dark:text-slate-400 mt-1">{t('login.subtitle')}</p>
          </div>

          {!needsMfa ? (
            <form onSubmit={onSubmit} className="space-y-4">
              <Input
                label={t('login.username')}
                placeholder={t('login.usernamePlaceholder')}
                value={username}
                onChange={(e) => setUsername(e.target.value)}
                required
              />
              <Input
                label={t('login.password')}
                type="password"
                placeholder={t('login.passwordPlaceholder')}
                value={password}
                onChange={(e) => setPassword(e.target.value)}
                required
              />
              <div className="border border-slate-200 dark:border-slate-700 rounded-lg p-3 bg-slate-50 dark:bg-slate-800/50">
                <label className="block text-xs font-medium text-slate-600 dark:text-slate-400 mb-1.5">{t('login.devAccess') || 'Development Access'}</label>
                <select
                  className="w-full rounded-lg border border-slate-300 dark:border-slate-600 bg-white dark:bg-slate-800 px-3 py-2 text-sm text-slate-700 dark:text-slate-200 focus:outline-none focus:ring-2 focus:ring-primary-500"
                  value={selectedRole}
                  onChange={(e) => {
                    const role = e.target.value
                    setSelectedRole(role)
                    if (role) {
                      setUsername(role)
                      setPassword('')
                    }
                  }}
                >
                  <option value="">-- {t('login.selectRole') || 'Select a role'} --</option>
                  {ALL_ROLES.map(r => (
                    <option key={r.key} value={r.key}>{r.label}</option>
                  ))}
                </select>
                <p className="text-[10px] text-slate-400 dark:text-slate-500 mt-1.5">
                  {t('login.devAccessHint') || 'For local development only. Production uses Keycloak SSO.'}
                </p>
              </div>
              <Button type="submit" size="lg" className="w-full mt-2" disabled={loading}>
                {loading ? t('login.signingIn') : t('login.signIn')}
              </Button>
            </form>
          ) : (
            <form onSubmit={onMfaSubmit} className="space-y-4">
              <div className="flex items-center gap-2 text-amber-700 dark:text-amber-400 bg-amber-50 dark:bg-amber-900/20 px-3 py-2 rounded-lg text-xs">
                <ShieldCheck className="w-4 h-4" />
                <span>{t('login.mfaRequired')}</span>
              </div>
              <Input
                label={t('login.mfaCode')}
                placeholder={t('login.mfaCodePlaceholder')}
                value={mfaCode}
                onChange={(e) => setMfaCode(e.target.value)}
                maxLength={6}
                required
              />
              <Button type="submit" size="lg" className="w-full mt-2" disabled={loading}>
                {loading ? t('login.verifyingMfa') || '验证中...' : t('login.verifyMfa') || '验证'}
              </Button>
              <button
                type="button"
                onClick={() => setNeedsMfa(false)}
                className="w-full text-xs text-slate-500 dark:text-slate-400 hover:text-slate-700 dark:hover:text-slate-300"
              >
                {t('login.backToLogin') || '返回登录'}
              </button>
            </form>
          )}
        </div>
      </div>
    </div>
  )
}
