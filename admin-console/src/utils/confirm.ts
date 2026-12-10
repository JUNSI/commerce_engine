import { Modal } from 'antd'
import React from 'react'

export function confirmDialog({
  title,
  content,
  onOk,
  okText = 'Confirm',
  cancelText = 'Cancel',
  okButtonProps,
}: {
  title: string
  content: string | React.ReactNode
  onOk: () => void | boolean
  okText?: string
  cancelText?: string
  okButtonProps?: { danger?: boolean }
}) {
  Modal.confirm({
    title,
    content: content as any,
    okText,
    cancelText,
    onOk,
    okButtonProps,
  })
}
