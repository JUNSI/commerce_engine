import { createContext, useContext, useReducer, useCallback, useEffect } from 'react'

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
}

const ConsoleContext = createContext<ConsoleContextValue | null>(null)

export function ConsoleProvider({ children }: { children: React.ReactNode }) {
  const [state, dispatch] = useReducer(consoleReducer, initialState)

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

  // Sync language with i18next on mount
  useEffect(() => {
    const lng = localStorage.getItem('i18nextLng') as Language
    if (lng && (lng === 'zh' || lng === 'en')) {
      dispatch({ type: 'SET_LANGUAGE', payload: lng })
    }
  }, [])

  return (
    <ConsoleContext.Provider
      value={{ state, setWorkspace, setEnvironment, setLanguage, toggleSideNav }}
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
