import { useState, useEffect } from 'react'
import ApprovalChainViewer from '@/components/ApprovalChainViewer'

export default function ApprovalChainTestPage() {
  const [props, setProps] = useState<any>(null)

  useEffect(() => {
    const raw = localStorage.getItem('__test_approval_chain_props__')
    if (raw) {
      try {
        setProps(JSON.parse(raw))
      } catch {
        // ignore
      }
    }
  }, [])

  if (!props) {
    return (
      <div className="p-8 text-slate-500">
        Waiting for test props. Set localStorage __test_approval_chain_props__ before rendering.
      </div>
    )
  }

  return (
    <div className="p-8 max-w-2xl">
      <ApprovalChainViewer {...props} />
    </div>
  )
}
