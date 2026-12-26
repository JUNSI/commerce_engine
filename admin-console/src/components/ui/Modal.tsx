import type React from 'react'
import Dialog, { type DialogSize } from './Dialog'

interface ModalProps {
  open: boolean
  title: React.ReactNode
  onClose: () => void
  children: React.ReactNode
  footer?: React.ReactNode
  size?: DialogSize
  busy?: boolean
  description?: React.ReactNode
  initialFocusRef?: React.RefObject<HTMLElement>
  className?: string
}

export default function Modal({
  open,
  title,
  onClose,
  children,
  footer,
  size = 'lg',
  busy = false,
  description,
  initialFocusRef,
  className,
}: ModalProps) {
  return (
    <Dialog
      open={open}
      title={title}
      description={description}
      onClose={onClose}
      footer={footer}
      size={size === 'md' ? 'md' : size}
      busy={busy}
      initialFocusRef={initialFocusRef}
      className={className}
    >
      {children}
    </Dialog>
  )
}
