import { createContext, useContext, useReducer, useCallback, useEffect, useRef } from 'react'
import { useQueryClient } from '@tanstack/react-query'
import { workspaceApi, resetApiGeneration, getApiGeneration, isStaleError } from '@/services/api'
import { clearAuth, getToken, getUserRoles, parseToken, setAuth } from '@/services/auth'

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
  environment: (localStorage.getItem('current_environment') as Environment) || 'dev',
  language: (localStorage.getItem('i18nextLng') as Language) || 'zh',
  sideNavCollapsed: localStorage.getItem('sidenav-collapsed') === 'true',
}

function consoleReducer(state: ConsoleState, action: ConsoleAction): ConsoleState {
  switch (action.type) {
    case 'SET_WORKSPACE_SESSION':
      localStorage.setItem('current_workspace_id', action.payload.workspaceId)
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
      localStorage.setItem('current_environment', action.payload)
      return { ...state, environment: action.payload }
    case 'SET_LANGUAGE':
      localStorage.setItem('i18nextLng', action.payload)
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
  refreshWorkspaces: (desiredWorkspaceId?: string) => Promise<void>
  reloadWorkspace: () => Promise<void>
  logout: () => Promise<void>
  setEnvironment: (env: Environment) => void
  setLanguage: (lang: Language) => void
  toggleSideNav: () => void
}

const ConsoleContext = createContext<ConsoleContextValue | null>(null)

function clearWorkspaceDrafts() {
  try {
    const keys: string[] = []
    for (let i = 0; i < localStorage.length; i += 1) {
      const key = localStorage.key(i)
      if (key && (key.startsWith('ce:draft:') || key.startsWith('ce:sales:'))) {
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

  const activateWorkspace = useCallback(async (workspaceId: string, showLoading = true) => {
    const seq = ++switchSeq.current
    if (showLoading) dispatch({ type: 'SET_WORKSPACE_LOADING', payload: true })
    // On a real workspace switch (or explicit reload) cancel in-flight requests,
    // bump generation so late responses are discarded, and clear cached queries,
    // selections and unsaved edits. Initial bootstrap must NOT abort page requests.
    if (stateRef.current.currentWorkspace) {
      resetApiGeneration()
      queryClient.clear()
      clearWorkspaceDrafts()
    }
    try {
      const session = await workspaceApi.session(workspaceId)
      if (seq !== switchSeq.current) return
      if (!session || !session.workspace) {
        throw new Error('Workspace session response is incomplete')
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
          generation: getApiGeneration(),
        },
      })
    } catch (error: any) {
      if (seq !== switchSeq.current || isStaleError(error)) return
      const message = error?.response?.data?.message || error?.message || 'Failed to switch workspace'
      dispatch({ type: 'SET_WORKSPACE_ERROR', payload: message })
    }
  }, [queryClient])

  const refreshWorkspaces = useCallback(async (desiredWorkspaceId?: string) => {
    if (!getToken()) {
      dispatch({ type: 'SET_WORKSPACE_LOADING', payload: false })
      return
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
        return
      }
      const stored = desiredWorkspaceId || stateRef.current.workspaceId || localStorage.getItem('current_workspace_id')
      const target = (workspaces as Workspace[]).find((w) => w.id === stored) || (workspaces as Workspace[])[0]
      await activateWorkspace(target.id)
    } catch (error: any) {
      if (isStaleError(error)) return
      const message = error?.response?.data?.message || error?.message || 'Failed to load workspaces'
      dispatch({ type: 'SET_WORKSPACE_ERROR', payload: message })
    }
  }, [activateWorkspace])

  const setWorkspace = useCallback(async (id: string) => {
    if (!id) return
    if (id === stateRef.current.workspaceId && stateRef.current.currentWorkspace) return
    await activateWorkspace(id)
  }, [activateWorkspace])

  const reloadWorkspace = useCallback(async () => {
    const id = stateRef.current.workspaceId
    if (id) {
      await activateWorkspace(id)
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
    clearWorkspaceDrafts()
    resetApiGeneration()
    queryClient.clear()
    dispatch({ type: 'RESET_SESSION' })
    window.location.href = '/login'
  }, [queryClient])

  const setEnvironment = useCallback((env: Environment) => {
    dispatch({ type: 'SET_ENVIRONMENT', payload: env })
  }, [])

  const setLanguage = useCallback((lang: Language) => {
    dispatch({ type: 'SET_LANGUAGE', payload: lang })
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
