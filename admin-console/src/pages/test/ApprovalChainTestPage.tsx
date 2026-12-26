import NativeSelect from '@/components/ui/NativeSelect'
import { useState } from 'react'
import ApprovalChainViewer from '@/components/ApprovalChainViewer'

const threeStepPending = {
  chainId: 'CHAIN-001',
  steps: [
    { id: 's1', role: 'Initial Review', actor: 'Alice', status: 'approved' as const, timestamp: '2024-01-15 09:30' },
    { id: 's2', role: 'Compliance Check', actor: 'Bob', status: 'pending' as const, timestamp: '2024-01-15 10:00' },
    { id: 's3', role: 'Final Approval', status: 'pending' as const },
  ],
  currentStepIndex: 1,
}

const rejectedChain = {
  chainId: 'CHAIN-002',
  steps: [
    { id: 's1', role: 'Initial Review', actor: 'Alice', status: 'approved' as const, timestamp: '2024-01-15 09:30' },
    { id: 's2', role: 'Compliance Check', actor: 'Bob', status: 'rejected' as const, timestamp: '2024-01-15 10:15', rejectionReason: 'Missing encryption at rest' },
    { id: 's3', role: 'Final Approval', status: 'pending' as const },
  ],
  currentStepIndex: 1,
}

const sodBlockedChain = {
  chainId: 'CHAIN-003',
  steps: [
    { id: 's1', role: 'Initial Review', actor: 'Alice', status: 'approved' as const, timestamp: '2024-01-15 09:30' },
    { id: 's2', role: 'Compliance Check', actor: 'Bob', status: 'pending' as const, sodBlocked: true, sodReason: 'Same person cannot review their own change' },
    { id: 's3', role: 'Final Approval', status: 'pending' as const },
  ],
  currentStepIndex: 1,
}

const escalatedChain = {
  chainId: 'CHAIN-004',
  steps: [
    { id: 's1', role: 'Initial Review', actor: 'Alice', status: 'approved' as const, timestamp: '2024-01-15 09:30' },
    { id: 's2', role: 'Compliance Check', actor: 'Bob', status: 'escalated' as const, timestamp: '2024-01-15 10:15' },
    { id: 's3', role: 'Final Approval', status: 'pending' as const },
  ],
  currentStepIndex: 1,
}

const switchedChain = {
  chainId: 'CHAIN-005',
  steps: [
    { id: 's1', role: 'Initial Review', actor: 'Carol', status: 'approved' as const, timestamp: '2024-01-15 09:30' },
    { id: 's2', role: 'Compliance Check', actor: 'Bob', status: 'rejected' as const, timestamp: '2024-01-15 10:15', rejectionReason: 'Incomplete documentation' },
    { id: 's3', role: 'Final Approval', status: 'pending' as const },
  ],
  currentStepIndex: 1,
}

const chineseChain = {
  chainId: 'CHAIN-006',
  steps: [
    { id: 's1', role: '初审', actor: '张三', status: 'approved' as const, timestamp: '2024-01-15 09:30' },
    { id: 's2', role: '合规检查', actor: '李四', status: 'rejected' as const, timestamp: '2024-01-15 10:15', rejectionReason: '缺少静态加密' },
    { id: 's3', role: '最终审批', status: 'pending' as const },
  ],
  currentStepIndex: 1,
}

const duplicateChain = {
  chainId: 'CHAIN-DUP',
  steps: [
    { id: 's1', role: 'Initial Review', actor: 'Alice', status: 'approved' as const, timestamp: '2024-01-15 09:30' },
    { id: 's2', role: 'Compliance Check', actor: 'Bob', status: 'rejected' as const, timestamp: '2024-01-15 10:00', rejectionReason: 'First duplicate rejection' },
    { id: 's3', role: 'Final Approval', status: 'pending' as const },
  ],
  currentStepIndex: 1,
}

const duplicateChainAlt = {
  chainId: 'CHAIN-DUP',
  steps: [
    { id: 's1', role: 'Initial Review', actor: 'Carol', status: 'approved' as const, timestamp: '2024-01-15 09:30' },
    { id: 's2', role: 'Compliance Check', actor: 'Dave', status: 'rejected' as const, timestamp: '2024-01-15 10:05', rejectionReason: 'Second duplicate rejection' },
    { id: 's3', role: 'Final Approval', status: 'pending' as const },
  ],
  currentStepIndex: 1,
}

const fixtures = [
  { key: 'pending', label: 'Pending (3 steps)', props: threeStepPending },
  { key: 'rejected', label: 'Rejected', props: rejectedChain },
  { key: 'sod', label: 'SoD Blocked', props: sodBlockedChain },
  { key: 'escalated', label: 'Escalated', props: escalatedChain },
  { key: 'switched', label: 'Switched', props: switchedChain },
  { key: 'chinese', label: 'Chinese', props: chineseChain },
  { key: 'duplicate', label: 'Duplicate ID', props: duplicateChain, extra: duplicateChainAlt },
]

export default function ApprovalChainTestPage() {
  const [selectedKey, setSelectedKey] = useState('pending')
  const selected = fixtures.find((f) => f.key === selectedKey)!

  return (
    <div className="p-8 max-w-2xl">
      <div className="mb-4">
        <label htmlFor="fixture-select" className="text-sm font-medium text-surface-secondary mr-2">
          Fixture:
        </label>
        <NativeSelect
          id="fixture-select"
          data-testid="fixture-select"
          value={selectedKey}
          onChange={(e) => setSelectedKey(e.target.value)}
          className="border border-surface-border rounded px-2 py-1 text-sm"
        >
          {fixtures.map((f) => (
            <option key={f.key} value={f.key}>
              {f.label}
            </option>
          ))}
        </NativeSelect>
      </div>
      <div data-testid="primary-instance">
        <ApprovalChainViewer {...selected.props} />
      </div>
      {selected.extra && (
        <div data-testid="secondary-instance" className="mt-6">
          <ApprovalChainViewer {...selected.extra} />
        </div>
      )}
    </div>
  )
}
