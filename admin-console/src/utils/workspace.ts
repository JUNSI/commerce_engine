type Translate = (...args: any[]) => any

export interface WorkspaceLike {
  id?: string
  type?: string
  synthetic?: boolean
  description?: string
}

const DESCRIPTION_KEYS: Record<string, string> = {
  'group-richemont': 'workspace.descriptions.group',
  'maison-cartier': 'workspace.descriptions.cartier',
  'maison-vca': 'workspace.descriptions.vca',
}

export function workspaceDescription(workspace: WorkspaceLike | null | undefined, t: Translate): string {
  if (!workspace?.description) return ''
  if (workspace.synthetic && workspace.id && DESCRIPTION_KEYS[workspace.id]) {
    return String(t(DESCRIPTION_KEYS[workspace.id], { defaultValue: workspace.description }))
  }
  if (workspace.synthetic) {
    return workspace.type === 'group'
      ? String(t('workspace.descriptions.genericGroup', { defaultValue: workspace.description }))
      : String(t('workspace.descriptions.genericMaison', { defaultValue: workspace.description }))
  }
  return workspace.description
}
