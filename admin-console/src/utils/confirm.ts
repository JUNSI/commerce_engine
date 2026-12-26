import type React from 'react'

export interface ConfirmDialogOptions {
  title: string
  content: string | React.ReactNode
  onOk: () => void | boolean | Promise<void | boolean>
  okText?: string
  cancelText?: string
  okButtonProps?: { danger?: boolean }
}

export interface ConfirmRequest extends ConfirmDialogOptions {
  id: number
}

let nextId = 1

export function confirmDialog(options: ConfirmDialogOptions) {
  const detail: ConfirmRequest = { ...options, id: nextId++ }
  try {
    window.dispatchEvent(new CustomEvent('ce-confirm', { detail }))
  } catch {
    // non-browser fallback
  }
}
