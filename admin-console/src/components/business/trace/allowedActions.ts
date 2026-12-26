export interface AllowedActionContext {
  orderNo?: string
  quoteNo?: string
  paymentNo?: string
  intentNo?: string
}

export interface ResolvedAction {
  action: string
  labelKey: string
  labelFallback: string
  href?: string
  disabledReasonKey?: string
  disabledReasonFallback?: string
}

interface ActionDefinition {
  labelKey: string
  labelFallback: string
  resolve?: (ctx: AllowedActionContext) => { href?: string; disabledReasonKey?: string; disabledReasonFallback?: string }
}

const encode = (value: string) => encodeURIComponent(value)

/**
 * Explicit registry for backend `allowedActions`. Every known action either
 * navigates to a real route or is rendered disabled with a localized reason.
 */
const ACTION_REGISTRY: Record<string, ActionDefinition> = {
  QUERY_ORIGINAL_REFERENCE: {
    labelKey: 'trace.actions.QUERY_ORIGINAL_REFERENCE',
    labelFallback: 'Query original reference',
    resolve: (ctx) => {
      if (ctx.paymentNo) return { href: `/oc/payments?search=${encode(ctx.paymentNo)}` }
      if (ctx.intentNo) return { href: `/commerce?intentNo=${encode(ctx.intentNo)}` }
      if (ctx.orderNo) return { href: `/oc/orders?search=${encode(ctx.orderNo)}` }
      if (ctx.quoteNo) return { href: `/commerce?quoteNo=${encode(ctx.quoteNo)}` }
      return {
        disabledReasonKey: 'trace.actionReasons.missingReference',
        disabledReasonFallback: 'No original payment, order or quote reference is available.',
      }
    },
  },
  SAVE_BASKET: {
    labelKey: 'trace.actions.SAVE_BASKET',
    labelFallback: 'Save basket',
    resolve: (ctx) => ({
      href: ctx.quoteNo ? `/commerce?quoteNo=${encode(ctx.quoteNo)}` : '/commerce',
    }),
  },
  CREATE_PENDING_CONFIRMATION: {
    labelKey: 'trace.actions.CREATE_PENDING_CONFIRMATION',
    labelFallback: 'Create pending confirmation',
    resolve: (ctx) => ({
      href: ctx.orderNo
        ? `/commerce?orderNo=${encode(ctx.orderNo)}#continuity`
        : ctx.quoteNo
          ? `/commerce?quoteNo=${encode(ctx.quoteNo)}#continuity`
          : '/commerce#continuity',
    }),
  },
  CONTINUE_CHECKOUT: {
    labelKey: 'trace.actions.CONTINUE_CHECKOUT',
    labelFallback: 'Continue checkout',
    resolve: () => ({ href: '/commerce' }),
  },
  SELECT_ALTERNATIVE: {
    labelKey: 'trace.actions.SELECT_ALTERNATIVE',
    labelFallback: 'Select alternative',
    resolve: () => ({ href: '/oc/products' }),
  },
  VIEW_RECEIPT: {
    labelKey: 'trace.actions.VIEW_RECEIPT',
    labelFallback: 'View receipt',
    resolve: (ctx) => {
      if (ctx.orderNo) return { href: `/oc/orders?search=${encode(ctx.orderNo)}` }
      return {
        disabledReasonKey: 'trace.actionReasons.missingReference',
        disabledReasonFallback: 'No order reference is available for a receipt.',
      }
    },
  },
  RETRY_PAYMENT: {
    labelKey: 'trace.actions.RETRY_PAYMENT',
    labelFallback: 'Retry payment',
    resolve: (ctx) => ({
      href: ctx.intentNo ? `/commerce?intentNo=${encode(ctx.intentNo)}` : '/commerce',
    }),
  },
  CONTACT_ASSOCIATE: {
    labelKey: 'trace.actions.CONTACT_ASSOCIATE',
    labelFallback: 'Contact associate',
    resolve: () => ({
      disabledReasonKey: 'trace.actionReasons.contactAssociate',
      disabledReasonFallback: 'Customer contact is handled outside the admin console.',
    }),
  },
  CONTACT_SUPPORT: {
    labelKey: 'trace.actions.CONTACT_SUPPORT',
    labelFallback: 'Contact support',
    resolve: () => ({
      disabledReasonKey: 'trace.actionReasons.contactSupport',
      disabledReasonFallback: 'Support contact is handled outside the admin console.',
    }),
  },
  RE_AUTHENTICATE: {
    labelKey: 'trace.actions.RE_AUTHENTICATE',
    labelFallback: 'Re-authenticate',
    resolve: () => ({
      disabledReasonKey: 'trace.actionReasons.reauthenticate',
      disabledReasonFallback: 'Re-authentication must be completed in the checkout flow.',
    }),
  },
  RETRY_LATER: {
    labelKey: 'trace.actions.RETRY_LATER',
    labelFallback: 'Retry later',
    resolve: () => ({
      disabledReasonKey: 'trace.actionReasons.retryLater',
      disabledReasonFallback: 'No immediate action is available from the trace view; retry later.',
    }),
  },
}

export function resolveAllowedActions(actions: unknown, ctx: AllowedActionContext): ResolvedAction[] {
  if (!Array.isArray(actions)) return []
  const seen = new Set<string>()
  const resolved: ResolvedAction[] = []
  for (const raw of actions) {
    const action = typeof raw === 'string' ? raw.trim() : ''
    if (!action || seen.has(action)) continue
    seen.add(action)
    const def = ACTION_REGISTRY[action]
    if (!def) {
      resolved.push({
        action,
        labelKey: `trace.actions.${action}`,
        labelFallback: action,
        disabledReasonKey: 'trace.actionReasons.unavailable',
        disabledReasonFallback: 'This action is not available from the read-only trace view.',
      })
      continue
    }
    const target = def.resolve ? def.resolve(ctx) : {}
    resolved.push({
      action,
      labelKey: def.labelKey,
      labelFallback: def.labelFallback,
      href: target.href,
      disabledReasonKey: target.disabledReasonKey,
      disabledReasonFallback: target.disabledReasonFallback,
    })
  }
  return resolved
}
