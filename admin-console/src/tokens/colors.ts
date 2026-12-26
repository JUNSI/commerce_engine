/**
 * Design Tokens - Colors
 * Navy governance palette from the platform UX specification.
 */

export const colors = {
  // 品牌色 / 导航色
  brand: {
    primary: '#142536',
    primaryHover: '#234560',
    primaryActive: '#19364D',
    accent: '#B29868',
  },

  // 状态色
  status: {
    success: '#167653',
    warning: '#98600A',
    error: '#B93838',
    info: '#285FA5',
    processing: '#285FA5',
  },

  // 集成健康状态（FE-04）
  health: {
    healthy: '#167653',
    degraded: '#98600A',
    unhealthy: '#B93838',
    disabled: '#8C98A4',
  },

  // 渠道矩阵状态（FE-03）
  capability: {
    enabled: '#167653',
    disabled: '#8C98A4',
    inherited: '#285FA5',
    restricted: '#98600A',
    unavailable: '#B93838',
    notApplicable: '#8C98A4',
  },

  // 审批链状态（FE-01B）
  approval: {
    approved: '#167653',
    rejected: '#B93838',
    pending: '#98600A',
    escalated: '#285FA5',
  },

  // 交易追踪状态（FE-06）
  trace: {
    success: '#167653',
    failure: '#B93838',
    pending: '#98600A',
    timeout: '#98600A',
    unknown: '#566574',
  },

  // 中性色
  neutral: {
    white: '#ffffff',
    gray100: '#F5F6F8',
    gray200: '#E2E6EB',
    gray300: '#D5DBE1',
    gray400: '#AAB4BF',
    gray500: '#8C98A4',
    gray600: '#6B7785',
    gray700: '#566574',
    gray800: '#2A3A4B',
    gray900: '#182330',
    black: '#000000',
  },

  // 文本色
  text: {
    primary: '#182330',
    secondary: '#566574',
    disabled: '#8C98A4',
    inverse: '#ffffff',
  },

  // 背景色
  bg: {
    page: '#F5F6F8',
    card: '#ffffff',
    elevated: '#ffffff',
    overlay: 'rgba(20, 37, 54, 0.45)',
  },

  border: {
    default: '#E2E6EB',
    strong: '#CBD3DC',
  },
} as const

export type ColorToken = typeof colors
