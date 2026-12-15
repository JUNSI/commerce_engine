export const threeStepPending = {
  chainId: 'CHAIN-001',
  steps: [
    { id: 's1', role: 'Initial Review', actor: 'Alice', status: 'approved', timestamp: '2024-01-15 09:30' },
    { id: 's2', role: 'Compliance Check', actor: 'Bob', status: 'pending', timestamp: '2024-01-15 10:00' },
    { id: 's3', role: 'Final Approval', status: 'pending' },
  ],
  currentStepIndex: 1,
}

export const rejectedChain = {
  chainId: 'CHAIN-002',
  steps: [
    { id: 's1', role: 'Initial Review', actor: 'Alice', status: 'approved', timestamp: '2024-01-15 09:30' },
    { id: 's2', role: 'Compliance Check', actor: 'Bob', status: 'rejected', timestamp: '2024-01-15 10:15', rejectionReason: 'Missing encryption at rest' },
    { id: 's3', role: 'Final Approval', status: 'pending' },
  ],
  currentStepIndex: 1,
}

export const sodBlockedChain = {
  chainId: 'CHAIN-003',
  steps: [
    { id: 's1', role: 'Initial Review', actor: 'Alice', status: 'approved', timestamp: '2024-01-15 09:30' },
    { id: 's2', role: 'Compliance Check', actor: 'Bob', status: 'pending', sodBlocked: true, sodReason: 'Same person cannot review their own change' },
    { id: 's3', role: 'Final Approval', status: 'pending' },
  ],
  currentStepIndex: 1,
}

export const escalatedChain = {
  chainId: 'CHAIN-004',
  steps: [
    { id: 's1', role: 'Initial Review', actor: 'Alice', status: 'approved', timestamp: '2024-01-15 09:30' },
    { id: 's2', role: 'Compliance Check', actor: 'Bob', status: 'escalated', timestamp: '2024-01-15 10:15' },
    { id: 's3', role: 'Final Approval', status: 'pending' },
  ],
  currentStepIndex: 1,
}

export const switchedChain = {
  chainId: 'CHAIN-005',
  steps: [
    { id: 's1', role: 'Initial Review', actor: 'Carol', status: 'approved', timestamp: '2024-01-15 09:30' },
    { id: 's2', role: 'Compliance Check', actor: 'Bob', status: 'rejected', timestamp: '2024-01-15 10:15', rejectionReason: 'Incomplete documentation' },
    { id: 's3', role: 'Final Approval', status: 'pending' },
  ],
  currentStepIndex: 1,
}
