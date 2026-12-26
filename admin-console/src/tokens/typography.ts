/**
 * Design Tokens - Typography
 */

export const typography = {
  // 字体族
  fontFamily: {
    sans: "'Inter', 'PingFang SC', 'Microsoft YaHei', -apple-system, BlinkMacSystemFont, 'Segoe UI', sans-serif",
    mono: "'JetBrains Mono', 'SFMono-Regular', Consolas, 'Liberation Mono', monospace",
  },

  // 字号
  fontSize: {
    xs: '12px',
    sm: '14px',
    base: '14px',
    lg: '16px',
    xl: '20px',
    '2xl': '24px',
    '3xl': '30px',
    '4xl': '38px',
  },

  // 字重
  fontWeight: {
    normal: 400,
    medium: 500,
    semibold: 600,
    bold: 700,
  },

  // 行高
  lineHeight: {
    tight: 1.25,
    normal: 1.5,
    relaxed: 1.75,
  },

  // 标题样式
  heading: {
    h1: { size: '30px', weight: 600, lineHeight: 1.25 },
    h2: { size: '24px', weight: 600, lineHeight: 1.3 },
    h3: { size: '20px', weight: 600, lineHeight: 1.35 },
    h4: { size: '16px', weight: 600, lineHeight: 1.4 },
  },
} as const

export type TypographyToken = typeof typography
