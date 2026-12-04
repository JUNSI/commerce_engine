import React, { useEffect, useMemo, useSyncExternalStore } from 'react'
import ReactDOM from 'react-dom/client'
import { BrowserRouter } from 'react-router-dom'
import { QueryClient, QueryClientProvider } from '@tanstack/react-query'
import { ToastProvider } from './contexts/ToastContext'
import App from './App'
import { getSessionRevision, subscribeToSession } from './services/auth'
import './index.css'
import './i18n'

function SessionApp() {
  const session = useSyncExternalStore(subscribeToSession, getSessionRevision)
  const queryClient = useMemo(() => new QueryClient(), [session])
  useEffect(() => () => queryClient.clear(), [queryClient])

  return (
    <QueryClientProvider key={session} client={queryClient}>
      <ToastProvider>
        <BrowserRouter>
          <App />
        </BrowserRouter>
      </ToastProvider>
    </QueryClientProvider>
  )
}

ReactDOM.createRoot(document.getElementById('root')!).render(
  <React.StrictMode>
    <SessionApp />
  </React.StrictMode>,
)
