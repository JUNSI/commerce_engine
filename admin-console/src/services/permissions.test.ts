import { describe, it, expect, vi, beforeEach, afterEach } from 'vitest'
import { hasPermission, getUserRoles, ROLE_PERMISSIONS } from './permissions'

describe('permissions', () => {
  describe('hasPermission', () => {
    it('returns true when role has exact permission', () => {
      expect(hasPermission(['ops'], 'oc:order:view')).toBe(true)
    })

    it('returns false when role lacks permission', () => {
      expect(hasPermission(['cs'], 'oc:order:edit')).toBe(false)
    })

    it('returns true for sys_admin wildcard', () => {
      expect(hasPermission(['sys_admin'], 'any:permission:here')).toBe(true)
    })

    it('checks all roles in array', () => {
      expect(hasPermission(['cs', 'ops_lead'], 'oc:order:edit')).toBe(true)
    })

    it('returns false for empty roles', () => {
      expect(hasPermission([], 'oc:order:view')).toBe(false)
    })

    it('is case-insensitive for role keys', () => {
      expect(hasPermission(['OPS'], 'oc:order:view')).toBe(true)
    })

    it('returns false for unknown roles', () => {
      expect(hasPermission(['unknown_role'], 'oc:order:view')).toBe(false)
    })
  })

  describe('getUserRoles', () => {
    beforeEach(() => {
      vi.stubGlobal('localStorage', {
        getItem: vi.fn(),
        setItem: vi.fn(),
        removeItem: vi.fn(),
      })
    })

    afterEach(() => {
      vi.unstubAllGlobals()
    })

    it('returns parsed roles from localStorage', () => {
      const mockGetItem = vi.fn().mockReturnValue(JSON.stringify(['ops', 'sys_admin']))
      vi.stubGlobal('localStorage', { getItem: mockGetItem })
      expect(getUserRoles()).toEqual(['ops', 'sys_admin'])
    })

    it('returns empty array when no roles stored', () => {
      const mockGetItem = vi.fn().mockReturnValue(null)
      vi.stubGlobal('localStorage', { getItem: mockGetItem })
      expect(getUserRoles()).toEqual([])
    })

    it('returns empty array on parse error', () => {
      const mockGetItem = vi.fn().mockReturnValue('invalid-json')
      vi.stubGlobal('localStorage', { getItem: mockGetItem })
      expect(getUserRoles()).toEqual([])
    })
  })

  describe('ROLE_PERMISSIONS', () => {
    it('defines permissions for all declared roles', () => {
      const roleKeys = Object.keys(ROLE_PERMISSIONS)
      expect(roleKeys.length).toBeGreaterThan(0)
      expect(roleKeys).toContain('sys_admin')
      expect(roleKeys).toContain('ops')
    })

    it('sys_admin has wildcard permission', () => {
      expect(ROLE_PERMISSIONS.sys_admin).toContain('*')
    })

    it('includes saga governance and config approval permissions', () => {
      expect(ROLE_PERMISSIONS.integrator).toEqual(expect.arrayContaining([
        'sc:saga:view', 'sc:saga:edit', 'sc:saga:approve', 'sc:saga:activate', 'sc:config:approve',
        'ic:adapter:probe', 'ic:adapter:availability',
      ]))
      expect(ROLE_PERMISSIONS.auditor).toContain('sc:saga:view')
      expect(ROLE_PERMISSIONS.viewer).toContain('sc:saga:view')
      expect(ROLE_PERMISSIONS.security).not.toContain('sc:saga:edit')
    })
  })
})
