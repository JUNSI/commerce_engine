import { createContext, useContext, useReducer, useCallback, useEffect, useRef } from 'react'
import { queryClient } from '@/main'
import { cancelAllRequests } from '@/services/api'

export type Environment = 'dev' | 'sit' | 'pre' | 'prod'
export type Language = 'zh' | 'en'

interface ConsoleState {
  workspaceId: string | null
  environment: Environment
  language: Language
  sideNavCollapsed: boolean
}

type ConsoleAction =
  | { type: 'SET_WORKSPACE'; payload: string }
  | { type: 'SET_ENVIRONMENT'; payload: Environment }
  | { type: 'SET_LANGUAGE'; payload: Language }
  | { type: 'TOGGLE_SIDENAV' }
  | { type: 'SET_SIDENAV'; payload: boolean }
  | { type: 'CLEAR_CONSOLE_STATE' }

const initialState: ConsoleState = {
  workspaceId: localStorage.getItem('current_workspace_id'),
  environment: (localStorage.getItem('current_environment') as Environment) || 'dev',
  language: (localStorage.getItem('i18nextLng') as Language) || 'zh',
  sideNavCollapsed: localStorage.getItem('sidenav-collapsed') === 'true',
}

function consoleReducer(state: ConsoleState, action: ConsoleAction): ConsoleState {
  switch (action.type) {
    case 'SET_WORKSPACE':
      localStorage.setItem('current_workspace_id', action.payload)
      return { ...state, workspaceId: action.payload }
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
    case 'CLEAR_CONSOLE_STATE': {
      localStorage.removeItem('current_workspace_id')
      localStorage.removeItem('current_environment')
      localStorage.removeItem('sidenav-collapsed')
      return {
        workspaceId: null,
        environment: 'dev',
        language: state.language,
        sideNavCollapsed: false,
      }
    }
    default:
      return state
  }
}

interface ConsoleContextValue {
  state: ConsoleState
  setWorkspace: (id: string) => void
  setEnvironment: (env: Environment) => void
  setLanguage: (lang: Language) => void
  toggleSideNav: () => void
  clearConsoleState: () => void
}

const ConsoleContext = createContext<ConsoleContextValue | null>(null)

export function ConsoleProvider({ children }: { children: React.ReactNode }) {
  const [state, dispatch] = useReducer(consoleReducer, initialState)
  const prevWorkspaceRef = useRef(state.workspaceId)

  const setWorkspace = useCallback((id: string) => {
    dispatch({ type: 'SET_WORKSPACE', payload: id })
  }, [])

  const setEnvironment = useCallback((env: Environment) => {
    dispatch({ type: 'SET_ENVIRONMENT', payload: env })
  }, [])

  const setLanguage = useCallback((lang: Language) => {
    dispatch({ type: 'SET_LANGUAGE', payload: lang })
  }, [])

  const toggleSideNav = useCallback(() => {
    dispatch({ type: 'TOGGLE_SIDENAV' })
  }, [])

  const clearConsoleState = useCallback(() => {
    dispatch({ type: 'CLEAR_CONSOLE_STATE' })
    cancelAllRequests()
    queryClient.clear()
  }, [])

  // On workspace change: clear query cache, cancel in-flight requests
  useEffect(() => {
    const prev = prevWorkspaceRef.current
    const curr = state.workspaceId
    if (prev && curr && prev !== curr) {
      // Workspace switched: cancel in-flight requests and clear cache to prevent stale cross-workspace data
      cancelAllRequests()
      queryClient.clear()
    }
    prevWorkspaceRef.current = curr
  }, [state.workspaceId])

  // Sync language with i18next on mount
  useEffect(() => {
    const lng = localStorage.getItem('i18nextLng') as Language
    if (lng && (lng === 'zh' || lng === 'en')) {
      dispatch({ type: 'SET_LANGUAGE', payload: lng })
    }
  }, [])

  return (
    <ConsoleContext.Provider
      value={{ state, setWorkspace, setEnvironment, setLanguage, toggleSideNav, clearConsoleState }}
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
