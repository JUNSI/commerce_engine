import { describe, it, expect } from 'vitest'
import { colors } from './colors'

describe('colors tokens', () => {
  it('defines brand colors', () => {
    expect(colors.brand.primary).toBe('#1677ff')
    expect(colors.brand.primaryHover).toBe('#4096ff')
    expect(colors.brand.primaryActive).toBe('#0958d9')
  })

  it('defines status colors', () => {
    expect(colors.status.success).toBe('#52c41a')
    expect(colors.status.warning).toBe('#faad14')
    expect(colors.status.error).toBe('#f5222d')
    expect(colors.status.info).toBe('#1677ff')
  })

  it('defines approval chain colors', () => {
    expect(colors.approval.approved).toBe('#52c41a')
    expect(colors.approval.rejected).toBe('#f5222d')
    expect(colors.approval.pending).toBe('#faad14')
    expect(colors.approval.escalated).toBe('#722ed1')
  })

  it('defines health status colors', () => {
    expect(colors.health.healthy).toBe('#52c41a')
    expect(colors.health.degraded).toBe('#faad14')
    expect(colors.health.unhealthy).toBe('#f5222d')
    expect(colors.health.disabled).toBe('#d9d9d9')
  })

  it('defines capability matrix colors', () => {
    expect(colors.capability.enabled).toBe('#52c41a')
    expect(colors.capability.disabled).toBe('#d9d9d9')
    expect(colors.capability.inherited).toBe('#1677ff')
    expect(colors.capability.restricted).toBe('#faad14')
    expect(colors.capability.unavailable).toBe('#f5222d')
    expect(colors.capability.notApplicable).toBe('#8c8c8c')
  })

  it('defines neutral grayscale', () => {
    expect(colors.neutral.white).toBe('#ffffff')
    expect(colors.neutral.black).toBe('#000000')
    expect(colors.neutral.gray500).toBe('#9e9e9e')
  })

  it('defines text colors', () => {
    expect(colors.text.primary).toContain('rgba')
    expect(colors.text.inverse).toBe('#ffffff')
  })

  it('defines background colors', () => {
    expect(colors.bg.page).toBe('#f0f2f5')
    expect(colors.bg.card).toBe('#ffffff')
  })
})
