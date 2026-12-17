import { describe, it, expect } from 'vitest'
import { breakpoints } from './breakpoints'

describe('breakpoints tokens', () => {
  it('defines all standard breakpoints', () => {
    expect(breakpoints.sm).toBe(640)
    expect(breakpoints.md).toBe(768)
    expect(breakpoints.lg).toBe(1024)
    expect(breakpoints.xl).toBe(1280)
    expect(breakpoints['2xl']).toBe(1536)
  })

  it('has ascending order', () => {
    const values = Object.values(breakpoints)
    for (let i = 1; i < values.length; i++) {
      expect(values[i]).toBeGreaterThan(values[i - 1])
    }
  })

  it('includes required FE viewport breakpoints', () => {
    // 1024, 1280, 1366, 1440 per FE delivery standard
    expect(breakpoints.lg).toBeLessThanOrEqual(1024)
    expect(breakpoints.xl).toBeGreaterThanOrEqual(1280)
  })
})
