import type React from 'react'
import Dialog from './Dialog'

interface DrawerProps {
  open: boolean
  onClose: () => void
  title: React.ReactNode
  description?: React.ReactNode
  children: React.ReactNode
  width?: string | number
  footer?: React.ReactNode
  busy?: boolean
  initialFocusRef?: React.RefObject<HTMLElement>
}

export default function Drawer({
  open,
  onClose,
  title,
  description,
  children,
  width = 520,
  footer,
  busy = false,
  initialFocusRef,
}: DrawerProps) {
  return (
    <Dialog
      open={open}
      onClose={onClose}
      title={title}
      description={description}
      footer={footer}
      variant="drawer"
      width={width}
      busy={busy}
      initialFocusRef={initialFocusRef}
    >
      {children}
    </Dialog>
  )
}
