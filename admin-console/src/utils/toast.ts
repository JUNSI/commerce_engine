export type ToastLevel = 'success' | 'error' | 'info'

export function emitToast(message: string, type: ToastLevel = 'success') {
  try {
    window.dispatchEvent(new CustomEvent('ce-toast', { detail: { message, type } }))
  } catch {
    // fallback for non-browser tests
  }
}

export const toast = {
  success: (content: string) => emitToast(content, 'success'),
  error: (content: string) => emitToast(content, 'error'),
  warning: (content: string) => emitToast(content, 'info'),
  info: (content: string) => emitToast(content, 'info'),
}
