import React, { useState } from 'react'
import ReactDOM from 'react-dom/client'
import ApprovalChainViewer from '../../src/components/ApprovalChainViewer'
import '../../src/index.css'

// Dev-server fixture only; Vite's production entry remains index.html. No customer
// data, authorization or backend logging is represented by these synthetic values.
const defaultSteps = [
  { id: '1', role: 'CS Lead', status: 'approved' as const, actor: 'Alice', timestamp: '2026-12-10 09:00' },
  { id: '2', role: 'Ops Manager', status: 'pending' as const, sodBlocked: true, sodReason: 'Requester cannot approve own request' },
  { id: '3', role: 'Finance Director', status: 'escalated' as const },
]

function Fixture() {
  const [steps, setSteps] = useState(defaultSteps)
  const [currentStep, setCurrentStep] = useState(1)
  return (
    <main className="p-8 space-y-8">
      <h1>ApprovalChainViewer component fixture — UI only</h1>
      <section aria-label="Default chain">
        <ApprovalChainViewer chainId="AC-001" steps={steps} currentStepIndex={currentStep} />
      </section>
      <div className="flex gap-4">
        <button
          aria-label="Switch to first step"
          onClick={() => setCurrentStep(0)}
          className="px-3 py-1 text-xs bg-slate-100 rounded"
        >
          Step 1
        </button>
        <button
          aria-label="Switch to second step"
          onClick={() => setCurrentStep(1)}
          className="px-3 py-1 text-xs bg-slate-100 rounded"
        >
          Step 2
        </button>
        <button
          aria-label="Switch to third step"
          onClick={() => setCurrentStep(2)}
          className="px-3 py-1 text-xs bg-slate-100 rounded"
        >
          Step 3
        </button>
        <button
          aria-label="Swap chain data"
          onClick={() =>
            setSteps([
              { id: '1', role: 'CS Lead', status: 'approved' as const, actor: 'Bob', timestamp: '2026-12-11 10:00' },
              { id: '2', role: 'Ops Manager', status: 'rejected' as const, actor: 'Carol', timestamp: '2026-12-11 11:00' },
            ])
          }
          className="px-3 py-1 text-xs bg-slate-100 rounded"
        >
          Swap data
        </button>
      </div>
    </main>
  )
}

ReactDOM.createRoot(document.getElementById('root')!).render(<Fixture />)
