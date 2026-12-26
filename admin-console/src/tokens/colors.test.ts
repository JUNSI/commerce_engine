import { describe, it, expect } from 'vitest'
import { colors } from './colors'

describe('colors tokens', () => {
  it('defines navy brand colors', () => {
    expect(colors.brand.primary).toBe('#142536')
    expect(colors.brand.primaryHover).toBe('#234560')
    expect(colors.brand.primaryActive).toBe('#19364D')
  })

  it('defines status colors', () => {
    expect(colors.status.success).toBe('#167653')
    expect(colors.status.warning).toBe('#98600A')
    expect(colors.status.error).toBe('#B93838')
    expect(colors.status.info).toBe('#285FA5')
  })

  it('defines approval chain colors', () => {
    expect(colors.approval.approved).toBe('#167653')
    expect(colors.approval.rejected).toBe('#B93838')
    expect(colors.approval.pending).toBe('#98600A')
    expect(colors.approval.escalated).toBe('#285FA5')
  })

  it('defines health status colors', () => {
    expect(colors.health.healthy).toBe('#167653')
    expect(colors.health.degraded).toBe('#98600A')
    expect(colors.health.unhealthy).toBe('#B93838')
    expect(colors.health.disabled).toBe('#8C98A4')
  })

  it('defines capability matrix colors', () => {
    expect(colors.capability.enabled).toBe('#167653')
    expect(colors.capability.disabled).toBe('#8C98A4')
    expect(colors.capability.inherited).toBe('#285FA5')
    expect(colors.capability.restricted).toBe('#98600A')
    expect(colors.capability.unavailable).toBe('#B93838')
    expect(colors.capability.notApplicable).toBe('#8C98A4')
  })

  it('defines neutral grayscale', () => {
    expect(colors.neutral.white).toBe('#ffffff')
    expect(colors.neutral.black).toBe('#000000')
    expect(colors.neutral.gray500).toBe('#8C98A4')
  })

  it('defines text colors', () => {
    expect(colors.text.primary).toBe('#182330')
    expect(colors.text.secondary).toBe('#566574')
    expect(colors.text.inverse).toBe('#ffffff')
  })

  it('defines background colors', () => {
    expect(colors.bg.page).toBe('#F5F6F8')
    expect(colors.bg.card).toBe('#ffffff')
  })
})
