import { useEffect, useRef } from 'react'
import { useTranslation } from 'react-i18next'
import { confirmDialog } from '@/utils/confirm'

/**
 * Intercepts browser back/forward navigation while a page has unsaved changes.
 * React Router's popstate listener runs on the bubble phase; the capture listener
 * here restores the current URL first and asks for confirmation before re-navigating.
 */
export function useDirtyHistoryGuard(dirty: boolean, onDiscard: (targetUrl: string) => void) {
  const { t } = useTranslation()
  const dirtyRef = useRef(dirty)
  dirtyRef.current = dirty
  const currentUrlRef = useRef('')
  currentUrlRef.current = typeof window !== 'undefined'
    ? `${window.location.pathname}${window.location.search}${window.location.hash}`
    : ''
  const onDiscardRef = useRef(onDiscard)
  onDiscardRef.current = onDiscard

  useEffect(() => {
    if (!dirty) return
    const onPopState = (event: PopStateEvent) => {
      if (!dirtyRef.current) return
      const target = `${window.location.pathname}${window.location.search}${window.location.hash}`
      if (target === currentUrlRef.current) return
      event.stopImmediatePropagation()
      window.history.pushState(null, '', currentUrlRef.current)
      confirmDialog({
        title: t('sc.registry.yaml.unsavedTitle', { defaultValue: 'Unsaved changes' }),
        content: t('sc.registry.yaml.unsavedContent', {
          defaultValue: 'The YAML editor has unsaved changes. Leave without saving?',
        }),
        okText: t('sc.registry.yaml.discard', { defaultValue: 'Discard changes' }),
        cancelText: t('sc.registry.yaml.keepEditing', { defaultValue: 'Keep editing' }),
        okButtonProps: { danger: true },
        onOk: () => {
          dirtyRef.current = false
          onDiscardRef.current(target)
        },
      })
    }
    window.addEventListener('popstate', onPopState, true)
    return () => window.removeEventListener('popstate', onPopState, true)
  }, [dirty, t])
}
