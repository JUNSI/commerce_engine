/**
 * Design Tokens - Colors
 * 语义化颜色定义，供全站组件使用。
 */

export const colors = {
  // 品牌色
  brand: {
    primary: '#1677ff',
    primaryHover: '#4096ff',
    primaryActive: '#0958d9',
  },

  // 状态色
  status: {
    success: '#52c41a',
    warning: '#faad14',
    error: '#f5222d',
    info: '#1677ff',
    processing: '#1677ff',
  },

  // 集成健康状态（FE-04）
  health: {
    healthy: '#52c41a',
    degraded: '#faad14',
    unhealthy: '#f5222d',
    disabled: '#d9d9d9',
  },

  // 渠道矩阵状态（FE-03）
  capability: {
    enabled: '#52c41a',
    disabled: '#d9d9d9',
    inherited: '#1677ff',
    restricted: '#faad14',
    unavailable: '#f5222d',
    notApplicable: '#8c8c8c',
  },

  // 审批链状态（FE-01B）
  approval: {
    approved: '#52c41a',
    rejected: '#f5222d',
    pending: '#faad14',
    escalated: '#722ed1',
  },

  // 交易追踪状态（FE-06）
  trace: {
    success: '#52c41a',
    failure: '#f5222d',
    pending: '#faad14',
    timeout: '#fa8c16',
    unknown: '#d9d9d9',
  },

  // 中性色
  neutral: {
    white: '#ffffff',
    gray100: '#f5f5f5',
    gray200: '#eeeeee',
    gray300: '#e0e0e0',
    gray400: '#bdbdbd',
    gray500: '#9e9e9e',
    gray600: '#757575',
    gray700: '#616161',
    gray800: '#424242',
    gray900: '#212121',
    black: '#000000',
  },

  // 文本色
  text: {
    primary: 'rgba(0, 0, 0, 0.88)',
    secondary: 'rgba(0, 0, 0, 0.65)',
    disabled: 'rgba(0, 0, 0, 0.25)',
    inverse: '#ffffff',
  },

  // 背景色
  bg: {
    page: '#f0f2f5',
    card: '#ffffff',
    elevated: '#ffffff',
    overlay: 'rgba(0, 0, 0, 0.45)',
  },
} as const

export type ColorToken = typeof colors
