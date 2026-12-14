import ApprovalChainViewer from '../../src/components/ApprovalChainViewer'

export const threeStepPending = {
  chainId: 'CHG-2024-001',
  steps: [
    { id: 's1', role: 'Config Owner', actor: 'Alice', status: 'approved' as const, timestamp: '2024-01-15 09:00' },
    { id: 's2', role: 'Security Reviewer', status: 'pending' as const },
    { id: 's3', role: 'Release Manager', status: 'pending' as const },
  ],
  currentStepIndex: 1,
}

export const rejectedChain = {
  chainId: 'CHG-2024-002',
  steps: [
    { id: 's1', role: 'Config Owner', actor: 'Bob', status: 'approved' as const, timestamp: '2024-01-15 10:00' },
    { id: 's2', role: 'Security Reviewer', actor: 'Carol', status: 'rejected' as const, timestamp: '2024-01-15 11:00', rejectionReason: 'Missing encryption at rest' },
    { id: 's3', role: 'Release Manager', status: 'pending' as const },
  ],
  currentStepIndex: 1,
}

export const sodBlockedChain = {
  chainId: 'CHG-2024-003',
  steps: [
    { id: 's1', role: 'Config Owner', actor: 'Dave', status: 'approved' as const, timestamp: '2024-01-15 12:00' },
    { id: 's2', role: 'Security Reviewer', status: 'pending' as const, sodBlocked: true, sodReason: 'Same person cannot review their own change' },
    { id: 's3', role: 'Release Manager', status: 'pending' as const },
  ],
  currentStepIndex: 1,
}

export const escalatedChain = {
  chainId: 'CHG-2024-004',
  steps: [
    { id: 's1', role: 'Config Owner', actor: 'Eve', status: 'approved' as const, timestamp: '2024-01-15 13:00' },
    { id: 's2', role: 'Security Reviewer', status: 'escalated' as const, timestamp: '2024-01-15 14:00' },
    { id: 's3', role: 'Release Manager', status: 'pending' as const },
  ],
  currentStepIndex: 1,
}

export function ApprovalChainFixture(props: typeof threeStepPending) {
  return <ApprovalChainViewer {...props} />
}
