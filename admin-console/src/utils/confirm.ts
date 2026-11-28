import { Modal } from 'antd'

export function confirmDialog({
  title,
  content,
  onOk,
  okText = 'Confirm',
  cancelText = 'Cancel',
  okButtonProps,
}: {
  title: string
  content: string
  onOk: () => void
  okText?: string
  cancelText?: string
  okButtonProps?: { danger?: boolean }
}) {
  Modal.confirm({
    title,
    content,
    okText,
    cancelText,
    onOk,
    okButtonProps,
  })
}
