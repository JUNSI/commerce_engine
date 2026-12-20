import React, { createContext, useContext, useState, useCallback, useRef, useEffect } from 'react'
import { X, CheckCircle, AlertCircle, Info } from 'lucide-react'

type ToastType = 'success' | 'error' | 'info'

interface Toast {
  id: number
  message: string
  type: ToastType
}

interface ToastContextType {
  showToast: (message: string, type?: ToastType) => void
}

const ToastContext = createContext<ToastContextType | null>(null)

export function ToastProvider({ children }: { children: React.ReactNode }) {
  const [toasts, setToasts] = useState<Toast[]>([])
  const nextId = useRef(1)
  const timers = useRef<number[]>([])

  useEffect(() => () => {
    timers.current.forEach((id) => window.clearTimeout(id))
  }, [])

  const removeToast = useCallback((id: number) => {
    setToasts((prev) => prev.filter((t) => t.id !== id))
  }, [])

  const showToast = useCallback((message: string, type: ToastType = 'success') => {
    const id = nextId.current++
    setToasts((prev) => [...prev.slice(-4), { id, message, type }])
    const timer = window.setTimeout(() => removeToast(id), 4000)
    timers.current.push(timer)
  }, [removeToast])

  useEffect(() => {
    const handler = (event: Event) => {
      const detail = (event as CustomEvent<{ message?: string; type?: ToastType }>).detail
      if (detail?.message) showToast(detail.message, detail.type || 'success')
    }
    window.addEventListener('ce-toast', handler)
    return () => window.removeEventListener('ce-toast', handler)
  }, [showToast])

  return (
    <ToastContext.Provider value={{ showToast }}>
      {children}
      <div className="fixed top-4 right-4 z-[110] space-y-2 pointer-events-none" aria-live="polite" aria-atomic="false">
        {toasts.map((toast) => {
          const isError = toast.type === 'error'
          return (
            <div
              key={toast.id}
              role={isError ? 'alert' : 'status'}
              aria-live={isError ? 'assertive' : 'polite'}
              className={`pointer-events-auto flex items-center gap-2 px-4 py-3 rounded-md shadow-md text-sm font-medium border max-w-sm ${
                isError
                  ? 'bg-status-error-bg text-status-error border-status-error-border'
                  : toast.type === 'info'
                    ? 'bg-status-info-bg text-status-info border-status-info-border'
                    : 'bg-status-success-bg text-status-success border-status-success-border'
              }`}
            >
              {isError ? <AlertCircle className="w-4 h-4 shrink-0" aria-hidden="true" /> : toast.type === 'info' ? <Info className="w-4 h-4 shrink-0" aria-hidden="true" /> : <CheckCircle className="w-4 h-4 shrink-0" aria-hidden="true" />}
              <span className="break-words">{toast.message}</span>
              <button
                type="button"
                onClick={() => removeToast(toast.id)}
                aria-label="Close notification"
                className="ml-2 p-1 rounded hover:bg-black/5 shrink-0"
              >
                <X className="w-3.5 h-3.5" />
              </button>
            </div>
          )
        })}
      </div>
    </ToastContext.Provider>
  )
}

export function useToast() {
  const ctx = useContext(ToastContext)
  if (!ctx) throw new Error('useToast must be used within ToastProvider')
  return ctx
}
