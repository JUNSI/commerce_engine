import { createContext, useContext, useEffect, useState, type ReactNode } from 'react'

export interface PageTitleInfo {
  title: ReactNode
  eyebrow?: ReactNode
}

const PageTitleValueContext = createContext<PageTitleInfo | null>(null)
const PageTitleSetterContext = createContext<(info: PageTitleInfo | null) => void>(() => {})

export function PageTitleProvider({ children }: { children: ReactNode }) {
  const [info, setInfo] = useState<PageTitleInfo | null>(null)
  return (
    <PageTitleSetterContext.Provider value={setInfo}>
      <PageTitleValueContext.Provider value={info}>{children}</PageTitleValueContext.Provider>
    </PageTitleSetterContext.Provider>
  )
}

export function usePageTitle(): PageTitleInfo | null {
  return useContext(PageTitleValueContext)
}

/** Register the current page title so the shell TopBar can render it as the single page H1. */
export function useRegisterPageTitle(title: ReactNode, eyebrow?: ReactNode) {
  const setInfo = useContext(PageTitleSetterContext)
  useEffect(() => {
    setInfo({ title, eyebrow })
    return () => setInfo(null)
  }, [setInfo, title, eyebrow])
}
