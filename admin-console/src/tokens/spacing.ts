/**
 * Design Tokens - Spacing / Layout
 */

export const spacing = {
  // 基础单位 (4px)
  unit: 4,

  // 常用间距
  xs: 4,    // 4px
  sm: 8,    // 8px
  md: 16,   // 16px
  lg: 24,   // 24px
  xl: 32,   // 32px
  xxl: 48,  // 48px

  // 布局间距
  pagePadding: 24,
  pagePaddingWide: 32,
  cardPadding: 16,
  cardGap: 16,
  sectionGap: 24,

  // 组件间距
  buttonPaddingX: 16,
  buttonPaddingY: 8,
  inputPaddingX: 12,
  inputPaddingY: 8,
  tableCellPadding: 12,
} as const

export const layout = {
  topBarHeight: 60,
  sideNavWidth: 240,
  sideNavCollapsedWidth: 64,
  drawerMinWidth: 440,
  drawerMaxWidth: 560,
  drawerDefaultWidth: 480,
  breakpointDesktop: 1024,
} as const

export type SpacingToken = typeof spacing
