/**
 * Design Tokens - Breakpoints
 * 响应式断点定义，与 Tailwind 默认配置对齐。
 */

export const breakpoints = {
  sm: 640,
  md: 768,
  lg: 1024,
  xl: 1280,
  '2xl': 1536,
} as const

export type BreakpointToken = typeof breakpoints
