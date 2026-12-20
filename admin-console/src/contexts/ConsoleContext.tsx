import { createContext, useContext, useReducer, useCallback, useEffect, useRef } from 'react'
import { useQueryClient } from '@tanstack/react-query'
import { workspaceApi, resetApiGeneration, getApiGeneration, isStaleError } from '@/services/api'
import { clearAuth, getToken, getUserRoles, parseToken, setAuth } from '@/services/auth'
import { apiErrorMessage } from '@/utils/errors'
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
  channels: { channel: 'web' | 'crc' | 'retail'; status: 'active' | 'inactive' | 'restricted' }[]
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

/**
 * Remove only drafts belonging to a workspace (keys use `:<workspaceId>` suffix)
 * so switching between workspaces preserves other workspaces' editable state.
 */
function clearWorkspaceDrafts(workspaceId?: string | null) {
  try {
    const keys: string[] = []
    for (let i = 0; i < localStorage.length; i += 1) {
      const key = localStorage.key(i)
      if (!key) continue
      if (!(key.startsWith('ce:draft:') || key.startsWith('ce:sales:'))) continue
      if (!workspaceId || key.includes(`:${workspaceId}`)) keys.push(key)
    }
    keys.forEach((key) => localStorage.removeItem(key))
  } catch {
    // ignore storage access failure
  }
}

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
      if (!session || !session.workspace) {
        throw new Error('Workspace session response is incomplete')
      }
      const previous = stateRef.current.currentWorkspace
      const changed = Boolean(previous && previous.id !== session.workspace.id)
      const tokenSwitched = Boolean(previous && previous.id === session.workspace.id && mode === 'reload')
      let generation = stateRef.current.generation

      if (changed) {
        generation = resetApiGeneration()
        queryClient.clear()
        clearWorkspaceDrafts(previous?.id)
      } else if (tokenSwitched) {
        // Reload only refreshes server session/capabilities; never clear drafts/cache.
        generation = resetApiGeneration()
        void queryClient.invalidateQueries()
      } else if (mode === 'bootstrap') {
        generation = getApiGeneration()
      }

      const newToken = session.token
      if (newToken) {
        const payload = parseToken(newToken)
        const roles = payload?.roles?.length ? payload.roles : getUserRoles()
        const userId = payload?.sub || localStorage.getItem('user_id') || ''
        setAuth(newToken, roles, userId)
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
    window.location.href = '/login'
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
