import { createContext, useContext, useReducer, useCallback, useEffect, useRef } from 'react'
import { useQueryClient } from '@tanstack/react-query'
import { workspaceApi, resetApiGeneration, getApiGeneration, isStaleError } from '@/services/api'
import { clearAuth, getToken, getUserRoles, parseToken, setAuth } from '@/services/auth'
import { currentPrincipal, readSalesRecord } from '@/utils/salesStorage'
import { apiErrorMessage } from '@/utils/errors'
import { confirmDialog } from '@/utils/confirm'
import i18n from '@/i18n'

export type Environment = 'dev' | 'sit' | 'pre' | 'prod'
export type Language = 'zh' | 'en'

export interface WorkspaceBrandRef {
  id: string
  name: string
}

export interface Workspace {
  id: string
  name: string
  type: 'group' | 'maison'
  tenantId: string
  maisonId?: string | null
  description?: string
  synthetic?: boolean
  brands?: WorkspaceBrandRef[]
}

export interface CapabilityRow {
  feature: string
  featureKey: string
  channels: Record<string, string>
  reasons?: Record<string, string>
  sources?: Record<string, string>
}

export interface Brand {
  id: string
  name: string
  logo?: string
  authorized: boolean
  channels: { channel: 'web' | 'crc' | 'retail' | 'mini_program' | 'popup' | 'family'; status: 'active' | 'inactive' | 'restricted' }[]
}

interface ConsoleState {
  workspaceId: string | null
  workspaces: Workspace[]
  currentWorkspace: Workspace | null
  capabilities: CapabilityRow[]
  brands: Brand[]
  loadingWorkspace: boolean
  workspaceError: string | null
  generation: number
  environment: Environment
  language: Language
  sideNavCollapsed: boolean
}

type ConsoleAction =
  | { type: 'SET_WORKSPACE_SESSION'; payload: {
      workspaceId: string
      workspace: Workspace | null
      capabilities: CapabilityRow[]
      brands: Brand[]
      generation: number
    } }
  | { type: 'SET_WORKSPACES'; payload: Workspace[] }
  | { type: 'SET_WORKSPACE_LOADING'; payload: boolean }
  | { type: 'SET_WORKSPACE_ERROR'; payload: string | null }
  | { type: 'RESET_SESSION' }
  | { type: 'SET_ENVIRONMENT'; payload: Environment }
  | { type: 'SET_LANGUAGE'; payload: Language }
  | { type: 'TOGGLE_SIDENAV' }
  | { type: 'SET_SIDENAV'; payload: boolean }

const initialState: ConsoleState = {
  workspaceId: localStorage.getItem('current_workspace_id'),
  workspaces: [],
  currentWorkspace: null,
  capabilities: [],
  brands: [],
  loadingWorkspace: false,
  workspaceError: null,
  generation: 0,
  environment: ((import.meta as any).env?.VITE_ENVIRONMENT as Environment) || 'dev',
  language: (localStorage.getItem('i18nextLng') as Language) || 'zh',
  sideNavCollapsed: localStorage.getItem('sidenav-collapsed') === 'true',
}

function consoleReducer(state: ConsoleState, action: ConsoleAction): ConsoleState {
  switch (action.type) {
    case 'SET_WORKSPACE_SESSION':
      return {
        ...state,
        workspaceId: action.payload.workspaceId,
        currentWorkspace: action.payload.workspace,
        capabilities: action.payload.capabilities || [],
        brands: action.payload.brands || [],
        generation: action.payload.generation,
        loadingWorkspace: false,
        workspaceError: null,
      }
    case 'SET_WORKSPACES':
      return { ...state, workspaces: action.payload }
    case 'SET_WORKSPACE_LOADING':
      return { ...state, loadingWorkspace: action.payload }
    case 'SET_WORKSPACE_ERROR':
      return { ...state, workspaceError: action.payload, loadingWorkspace: false }
    case 'RESET_SESSION':
      return {
        ...state,
        workspaceId: null,
        currentWorkspace: null,
        capabilities: [],
        brands: [],
        workspaces: [],
        workspaceError: null,
        loadingWorkspace: false,
      }
    case 'SET_ENVIRONMENT':
      return { ...state, environment: action.payload }
    case 'SET_LANGUAGE':
      return { ...state, language: action.payload }
    case 'TOGGLE_SIDENAV': {
      const next = !state.sideNavCollapsed
      localStorage.setItem('sidenav-collapsed', String(next))
      return { ...state, sideNavCollapsed: next }
    }
    case 'SET_SIDENAV':
      localStorage.setItem('sidenav-collapsed', String(action.payload))
      return { ...state, sideNavCollapsed: action.payload }
    default:
      return state
  }
}

interface ConsoleContextValue {
  state: ConsoleState
  setWorkspace: (id: string) => Promise<void>
  refreshWorkspaces: (desiredWorkspaceId?: string) => Promise<boolean>
  reloadWorkspace: () => Promise<void>
  logout: () => Promise<void>
  setEnvironment: (env: Environment) => void
  setLanguage: (lang: Language) => void
  toggleSideNav: () => void
}

const ConsoleContext = createContext<ConsoleContextValue | null>(null)

function clearAllDrafts() {
  try {
    const keys: string[] = []
    for (let i = 0; i < localStorage.length; i += 1) {
      const key = localStorage.key(i)
      if (key && (key.startsWith('ce:draft:') || key.startsWith('ce:sales:') || key.startsWith('ce:trace:recent') || key.startsWith('ce:favorites:'))) {
        keys.push(key)
      }
    }
    keys.forEach((key) => localStorage.removeItem(key))
  } catch {
    // ignore storage access failure
  }
}

function hasInProgressWork(workspaceId: string | null): boolean {
  if (!workspaceId) return false
  try {
    const principal = currentPrincipal()
    const state = readSalesRecord<Record<string, unknown>>(`ce:sales:state:${workspaceId}`, principal)
    if (state && typeof state === 'object') {
      const activeFields = ['masterId', 'checkoutId', 'quoteNo', 'orderNo', 'intentNo', 'intentKey']
      const hasActiveField = activeFields.some((key) => {
        const value = state[key]
        return value !== null && value !== undefined && String(value).trim() !== ''
      })
      if (hasActiveField) return true
      const hasOtherValue = Object.entries(state).some(([key, value]) => {
        if (activeFields.includes(key) || key === '_ceOwner') return false
        return value !== null && value !== undefined && value !== '' && !(Array.isArray(value) && value.length === 0)
      })
      if (hasOtherValue) return true
    }
    const splitKey = readSalesRecord(`ce:sales:split-key:${workspaceId}`, principal)
    if (splitKey) return true
    const registryDraft = localStorage.getItem('ce:draft:registry-yaml')
    if (registryDraft && registryDraft.trim() !== '') return true
  } catch {
    return false
  }
  return false
}

class IncompleteWorkspaceSessionError extends Error {
  readonly code = 'INCOMPLETE_WORKSPACE_SESSION'

  constructor(message: string) {
    super(message)
    this.name = 'IncompleteWorkspaceSessionError'
  }
}

function assertCompleteWorkspaceSession(session: any, requestedWorkspaceId: string) {
  if (!session || !session.workspace || !session.workspace.id
      || String(session.workspace.id) !== String(requestedWorkspaceId)) {
    throw new IncompleteWorkspaceSessionError('Workspace session workspace does not match request')
  }
  if (typeof session.token !== 'string' || !session.token.trim()) {
    throw new IncompleteWorkspaceSessionError('Workspace session response is missing a scoped token')
  }
  const payload = parseToken(session.token)
  if (!payload || !payload.sub || !Number.isFinite(payload.exp) || payload.exp <= Date.now()) {
    throw new IncompleteWorkspaceSessionError('Workspace session token is missing an active identity')
  }
  if (payload.workspaceId && String(payload.workspaceId) !== String(session.workspace.id)) {
    throw new IncompleteWorkspaceSessionError('Workspace session token scope does not match workspace')
  }
  if (payload.tenant && session.workspace.tenantId
      && String(payload.tenant) !== String(session.workspace.tenantId)) {
    throw new IncompleteWorkspaceSessionError('Workspace session token tenant does not match workspace')
  }
  return payload
}

export function ConsoleProvider({ children }: { children: React.ReactNode }) {
  const [state, dispatch] = useReducer(consoleReducer, initialState)
  const queryClient = useQueryClient()
  const stateRef = useRef(state)
  stateRef.current = state
  const switchSeq = useRef(0)

  useEffect(() => {
    if (state.workspaceId) localStorage.setItem('current_workspace_id', state.workspaceId)
    else localStorage.removeItem('current_workspace_id')
  }, [state.workspaceId])

  useEffect(() => {
    document.documentElement.lang = state.language === 'en' ? 'en' : 'zh-CN'
  }, [state.language])

  const activateWorkspace = useCallback(async (
    workspaceId: string,
    mode: 'switch' | 'reload' | 'bootstrap' = 'switch',
  ): Promise<boolean> => {
    const seq = ++switchSeq.current
    dispatch({ type: 'SET_WORKSPACE_LOADING', payload: true })
    try {
      const session = await workspaceApi.session(workspaceId)
      if (seq !== switchSeq.current) return false
      const payload = assertCompleteWorkspaceSession(session, workspaceId)
      const previous = stateRef.current.currentWorkspace
      const nextWorkspaceId = session.workspace.id
      const changed = Boolean(previous && previous.id !== nextWorkspaceId)
      const tokenSwitched = Boolean(previous && previous.id === nextWorkspaceId && mode === 'reload')
      let generation = stateRef.current.generation

      // Abort in-flight requests from the previous workspace before switching auth/scope.
      if (changed || tokenSwitched) {
        generation = resetApiGeneration()
      } else if (mode === 'bootstrap') {
        generation = getApiGeneration()
      }

      const newToken = String(session.token)
      const roles = payload.roles?.length ? payload.roles : getUserRoles()
      const userId = payload.sub || localStorage.getItem('user_id') || ''
      setAuth(newToken, roles, userId)
      // Keep the persisted workspace scope in sync before any remounted page issues requests.
      try {
        localStorage.setItem('current_workspace_id', nextWorkspaceId)
      } catch {
        // ignore storage access failures
      }

      if (changed) {
        // Clear cached data from the previous workspace; per-workspace sales/draft state stays
        // namespaced in localStorage so returning to a workspace restores its in-progress flow.
        queryClient.clear()
      } else if (tokenSwitched) {
        // Reload only refreshes server session/capabilities; never clear drafts/cache.
        void queryClient.invalidateQueries()
      }

      dispatch({
        type: 'SET_WORKSPACE_SESSION',
        payload: {
          workspaceId: session.workspace.id,
          workspace: session.workspace,
          capabilities: session.capabilities || [],
          brands: session.brands || [],
          generation,
        },
      })
      return true
    } catch (error: any) {
      if (seq !== switchSeq.current || isStaleError(error)) return false
      if (error?.code === 'INCOMPLETE_WORKSPACE_SESSION') {
        clearAuth()
        resetApiGeneration()
        queryClient.clear()
        dispatch({ type: 'RESET_SESSION' })
        if (!window.location.pathname.startsWith('/login')) {
          window.location.replace('/login?reason=session')
        }
        return false
      }
      const translated = apiErrorMessage(error, i18n.t.bind(i18n), 'errors.workspaceFailed')
      dispatch({ type: 'SET_WORKSPACE_ERROR', payload: translated })
      return false
    }
  }, [queryClient])

  const refreshWorkspaces = useCallback(async (desiredWorkspaceId?: string): Promise<boolean> => {
    if (!getToken()) {
      dispatch({ type: 'SET_WORKSPACE_LOADING', payload: false })
      return false
    }
    dispatch({ type: 'SET_WORKSPACE_LOADING', payload: true })
    dispatch({ type: 'SET_WORKSPACE_ERROR', payload: null })
    try {
      const workspaces = await workspaceApi.list()
      if (!Array.isArray(workspaces)) {
        throw new Error('Unexpected workspace list response')
      }
      dispatch({ type: 'SET_WORKSPACES', payload: workspaces as Workspace[] })
      if (workspaces.length === 0) {
        dispatch({
          type: 'SET_WORKSPACE_SESSION',
          payload: { workspaceId: '', workspace: null, capabilities: [], brands: [], generation: getApiGeneration() },
        })
        return true
      }
      const stored = desiredWorkspaceId || stateRef.current.workspaceId || localStorage.getItem('current_workspace_id')
      const target = (workspaces as Workspace[]).find((w) => w.id === stored) || (workspaces as Workspace[])[0]
      const mode = stateRef.current.currentWorkspace ? 'reload' : 'bootstrap'
      return await activateWorkspace(target.id, mode)
    } catch (error: any) {
      if (isStaleError(error)) return false
      const translated = apiErrorMessage(error, i18n.t.bind(i18n), 'errors.workspaceFailed')
      dispatch({ type: 'SET_WORKSPACE_ERROR', payload: translated })
      return false
    }
  }, [activateWorkspace])


  const setWorkspace = useCallback(async (id: string) => {
    if (!id) return
    if (id === stateRef.current.workspaceId && stateRef.current.currentWorkspace) return
    if (hasInProgressWork(stateRef.current.workspaceId)) {
      confirmDialog({
        title: i18n.t('workspace.switchConfirmTitle'),
        content: i18n.t('workspace.switchConfirmContent'),
        okText: i18n.t('workspace.switchConfirmOk'),
        cancelText: i18n.t('common.cancel'),
        onOk: async () => {
          await activateWorkspace(id, 'switch')
        },
      })
      return
    }
    await activateWorkspace(id, 'switch')
  }, [activateWorkspace])

  const reloadWorkspace = useCallback(async () => {
    const id = stateRef.current.workspaceId
    if (id) {
      await activateWorkspace(id, 'reload')
    } else {
      await refreshWorkspaces()
    }
  }, [activateWorkspace, refreshWorkspaces])

  const logout = useCallback(async () => {
    try {
      await workspaceApi.logout()
    } catch {
      // local logout must still succeed when the backend is unreachable
    }
    clearAuth()
    clearAllDrafts()
    resetApiGeneration()
    queryClient.clear()
    dispatch({ type: 'RESET_SESSION' })
    try { sessionStorage.clear() } catch { /* ignore storage access failure */ }
    window.location.replace('/login')
  }, [queryClient])

  const setEnvironment = useCallback((env: Environment) => {
    dispatch({ type: 'SET_ENVIRONMENT', payload: env })
  }, [])

  const setLanguage = useCallback((lang: Language) => {
    localStorage.setItem('i18nextLng', lang)
    dispatch({ type: 'SET_LANGUAGE', payload: lang })
    void i18n.changeLanguage(lang)
  }, [])

  const toggleSideNav = useCallback(() => {
    dispatch({ type: 'TOGGLE_SIDENAV' })
  }, [])

  // Load server-authorized workspaces on mount when a token already exists.
  useEffect(() => {
    if (getToken()) {
      void refreshWorkspaces()
    }
    // eslint-disable-next-line react-hooks/exhaustive-deps
  }, [])

  useEffect(() => {
    const lng = localStorage.getItem('i18nextLng') as Language
    if (lng && (lng === 'zh' || lng === 'en')) {
      dispatch({ type: 'SET_LANGUAGE', payload: lng })
    }
  }, [])

  return (
    <ConsoleContext.Provider
      value={{
        state,
        setWorkspace,
        refreshWorkspaces,
        reloadWorkspace,
        logout,
        setEnvironment,
        setLanguage,
        toggleSideNav,
      }}
    >
      {children}
    </ConsoleContext.Provider>
  )
}

export function useConsole() {
  const context = useContext(ConsoleContext)
  if (!context) {
    throw new Error('useConsole must be used within ConsoleProvider')
  }
  return context
}
