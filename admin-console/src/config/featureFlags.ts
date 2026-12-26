/** Feature flags for post-release observability surfaces. Default off. */
const env = (import.meta as any).env || {}

export const AV_MTTR_ENABLED = env.VITE_AV_MTTR_ENABLED === 'true'
export const AV_LAB_ENABLED = env.VITE_AV_LAB_ENABLED === 'true'
