import { describe, it, expect, vi, beforeEach, afterEach } from 'vitest'
import { renderHook, act } from '@testing-library/react'
import { ConsoleProvider } from '@/contexts/ConsoleContext'
import { useTradingSession } from './useTradingSession'

vi.mock('@/services/auth', () => ({
  getUserId: () => 'user-42',
}))

function wrapper({ children }: { children: React.ReactNode }) {
  return <ConsoleProvider>{children}</ConsoleProvider>
}

describe('useTradingSession', () => {
  beforeEach(() => {
    localStorage.clear()
    vi.useFakeTimers({ shouldAdvanceTime: true })
  })

  afterEach(() => {
    vi.useRealTimers()
  })

  it('generates a new idempotency key for fresh placement', () => {
    const { result } = renderHook(() => useTradingSession(), { wrapper })

    let key: string | undefined
    act(() => {
      key = result.current.startPlacement()
    })

    expect(key).toBeDefined()
    expect(key).toContain('guest-')
    expect(result.current.session.placementStatus).toBe('placing')
  })

  it('reuses idempotency key when previous attempt failed', () => {
    const { result } = renderHook(() => useTradingSession(), { wrapper })

    let firstKey: string | undefined
    act(() => {
      firstKey = result.current.startPlacement()
      result.current.markFailed('timeout')
    })

    let secondKey: string | undefined
    act(() => {
      secondKey = result.current.startPlacement()
    })

    expect(secondKey).toBe(firstKey)
    expect(result.current.session.placementStatus).toBe('placing')
  })

  it('reuses idempotency key when previous attempt is unknown', () => {
    const { result } = renderHook(() => useTradingSession(), { wrapper })

    let firstKey: string | undefined
    act(() => {
      firstKey = result.current.startPlacement()
      result.current.markUnknown('network error')
    })

    let secondKey: string | undefined
    act(() => {
      secondKey = result.current.startPlacement()
    })

    expect(secondKey).toBe(firstKey)
  })

  it('generates a new key after successful placement', () => {
    const { result } = renderHook(() => useTradingSession(), { wrapper })

    let firstKey: string | undefined
    act(() => {
      firstKey = result.current.startPlacement()
      result.current.markPlaced('ORD-001')
    })

    act(() => {
      vi.advanceTimersByTime(5)
    })

    let secondKey: string | undefined
    act(() => {
      secondKey = result.current.startPlacement()
    })

    expect(secondKey).not.toBe(firstKey)
  })

  it('markPlacedAndClear sets placed then clears session after 3s', () => {
    const { result } = renderHook(() => useTradingSession(), { wrapper })

    act(() => {
      result.current.setCustomer({ customerId: 1, customerName: 'Alice' })
      result.current.markPlacedAndClear('ORD-002')
    })

    expect(result.current.session.placementStatus).toBe('placed')
    expect(result.current.session.orderNo).toBe('ORD-002')

    act(() => {
      vi.advanceTimersByTime(3500)
    })

    expect(result.current.session.placementStatus).toBe('idle')
    expect(result.current.session.orderNo).toBeUndefined()
    expect(result.current.session.customerId).toBeUndefined()
  })

  it('isolates sessions by workspace via localStorage key', () => {
    localStorage.setItem('current_workspace_id', 'ws-alpha')
    const { result: alpha } = renderHook(() => useTradingSession(), { wrapper })

    act(() => {
      alpha.current.setCustomer({ customerId: 1, customerName: 'Alpha' })
    })

    localStorage.setItem('current_workspace_id', 'ws-beta')
    const { result: beta } = renderHook(() => useTradingSession(), { wrapper })

    expect(beta.current.session.customerName).toBeUndefined()
    expect(alpha.current.session.customerName).toBe('Alpha')
  })
})
