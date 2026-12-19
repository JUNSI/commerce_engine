import { expect, type Page } from '@playwright/test'

export interface A11yIssue {
  kind: string
  detail: string
}

export async function collectA11yIssues(page: Page): Promise<A11yIssue[]> {
  return page.evaluate(() => {
    const issues: A11yIssue[] = []
    const visible = (el: Element) => {
      const html = el as HTMLElement
      const style = window.getComputedStyle(html)
      if (style.display === 'none' || style.visibility === 'hidden' || style.opacity === '0') return false
      const rect = html.getBoundingClientRect()
      return rect.width > 0 && rect.height > 0
    }
    const nameOf = (el: Element): string => {
      const aria = el.getAttribute('aria-label')
      if (aria && aria.trim()) return aria.trim()
      const labelledby = el.getAttribute('aria-labelledby')
      if (labelledby) {
        const text = labelledby.split(/\s+/).map((id) => document.getElementById(id)?.textContent?.trim() || '').join(' ')
        if (text.trim()) return text.trim()
      }
      if (el.id) {
        const labels = Array.from(document.querySelectorAll(`label[for="${CSS.escape(el.id)}"]`))
        const text = labels.map((l) => l.textContent?.trim() || '').join(' ')
        if (text.trim()) return text.trim()
      }
      const closestLabel = el.closest('label')
      if (closestLabel?.textContent?.trim()) return closestLabel.textContent.trim()
      const title = el.getAttribute('title')
      if (title && title.trim()) return title.trim()
      return (el as HTMLElement).innerText?.trim() || ''
    }

    const h1s = Array.from(document.querySelectorAll('h1')).filter(visible)
    if (h1s.length !== 1) issues.push({ kind: 'h1-count', detail: `expected 1 visible h1, found ${h1s.length}` })

    for (const el of Array.from(document.querySelectorAll('button, a[href], [role="button"], [role="tab"], [role="menuitem"]'))) {
      if (!visible(el)) continue
      if (!nameOf(el)) issues.push({ kind: 'unnamed-interactive', detail: el.outerHTML.slice(0, 140) })
    }

    for (const el of Array.from(document.querySelectorAll('input, select, textarea'))) {
      if (!visible(el)) continue
      const input = el as HTMLInputElement
      if (['hidden', 'checkbox', 'radio', 'file', 'submit', 'button'].includes(input.type)) continue
      if (!nameOf(el)) issues.push({ kind: 'unlabeled-control', detail: el.outerHTML.slice(0, 140) })
    }

    for (const dialog of Array.from(document.querySelectorAll('[role="dialog"]'))) {
      if (!visible(dialog)) continue
      if (dialog.getAttribute('aria-modal') !== 'true') issues.push({ kind: 'dialog-no-modal', detail: dialog.outerHTML.slice(0, 100) })
      if (!nameOf(dialog)) issues.push({ kind: 'dialog-no-name', detail: dialog.outerHTML.slice(0, 100) })
    }

    const ids = new Map<string, number>()
    for (const el of Array.from(document.querySelectorAll('[id]'))) {
      if (!el.id) continue
      ids.set(el.id, (ids.get(el.id) || 0) + 1)
    }
    for (const [id, count] of ids.entries()) {
      if (count > 1) issues.push({ kind: 'duplicate-id', detail: `${id} x${count}` })
    }
    return issues
  })
}

export async function expectNoA11yIssues(page: Page, label: string) {
  const issues = await collectA11yIssues(page)
  expect(issues, `${label} accessibility issues: ${JSON.stringify(issues.slice(0, 8))}`).toEqual([])
}

export async function expectNoHorizontalOverflow(page: Page, label: string) {
  // Poll briefly so transient layout during route/data settling does not cause flaky runs.
  let last = { scroll: 0, client: 0, delta: 0 }
  let stable = 0
  for (let i = 0; i < 15; i++) {
    last = await page.evaluate(() => {
      const doc = document.documentElement
      const body = document.body
      const scroll = Math.max(doc.scrollWidth, body.scrollWidth)
      return { scroll, client: doc.clientWidth, delta: scroll - doc.clientWidth }
    })
    if (last.delta <= 4) {
      stable++
      if (stable >= 2) return
    } else {
      stable = 0
    }
    await page.waitForTimeout(100)
  }
  expect(last.delta, `${label} horizontal overflow: ${JSON.stringify(last)}`).toBeLessThanOrEqual(4)
}

export async function collectLowContrast(page: Page): Promise<Array<{ text: string; ratio: number; fg: string; bg: string }>> {
  return page.evaluate(() => {
    const parse = (value: string): [number, number, number, number] | null => {
      const m = value.match(/rgba?\(([^)]+)\)/)
      if (!m) return null
      const parts = m[1].split(',').map((p) => parseFloat(p.trim()))
      return [parts[0], parts[1], parts[2], parts.length > 3 ? parts[3] : 1]
    }
    const blend = (fg: number[], bg: number[]) => ({
      r: fg[0] * fg[3] + bg[0] * (1 - fg[3]),
      g: fg[1] * fg[3] + bg[1] * (1 - fg[3]),
      b: fg[2] * fg[3] + bg[2] * (1 - fg[3]),
      a: 1,
    })
    const lum = (c: { r: number; g: number; b: number }) => {
      const chan = [c.r, c.g, c.b].map((v) => {
        const s = v / 255
        return s <= 0.03928 ? s / 12.92 : Math.pow((s + 0.055) / 1.055, 2.4)
      })
      return 0.2126 * chan[0] + 0.7152 * chan[1] + 0.0722 * chan[2]
    }
    const background = (el: Element): [number, number, number, number] => {
      let current: Element | null = el
      const layers: number[][] = []
      while (current) {
        const bg = parse(window.getComputedStyle(current).backgroundColor)
        if (bg && bg[3] > 0) {
          layers.push([bg[0], bg[1], bg[2], bg[3]])
          if (bg[3] >= 1) break
        }
        current = current.parentElement
      }
      let result = { r: 11, g: 21, b: 32, a: 1 }
      if (document.documentElement.classList.contains('dark') === false) result = { r: 245, g: 246, b: 248, a: 1 }
      for (let i = layers.length - 1; i >= 0; i--) {
        const layer = layers[i]
        result = blend(layer as any, [result.r, result.g, result.b, 1]) as any
      }
      return [result.r, result.g, result.b, 1]
    }
    const low: Array<{ text: string; ratio: number; fg: string; bg: string }> = []
    const seen = new Set<Element>()
    for (const el of Array.from(document.querySelectorAll('body *'))) {
      const html = el as HTMLElement
      if (seen.has(el)) continue
      const style = window.getComputedStyle(html)
      if (style.display === 'none' || style.visibility === 'hidden' || parseFloat(style.opacity || '1') === 0) continue
      const rect = html.getBoundingClientRect()
      if (rect.width <= 0 || rect.height <= 0) continue
      if (html.closest('.sr-only')) continue
      const directText = Array.from(html.childNodes).filter((n) => n.nodeType === Node.TEXT_NODE).map((n) => n.textContent?.trim() || '').join(' ').trim()
      if (!directText) continue
      const fg = parse(style.color)
      if (!fg) continue
      const bg = background(el)
      const blended = blend(fg, bg)
      const l1 = lum({ r: blended.r, g: blended.g, b: blended.b })
      const l2 = lum({ r: bg[0], g: bg[1], b: bg[2] })
      const ratio = (Math.max(l1, l2) + 0.05) / (Math.min(l1, l2) + 0.05)
      const size = parseFloat(style.fontSize || '14')
      const weight = parseInt(style.fontWeight || '400', 10)
      const large = size >= 24 || (size >= 18.66 && weight >= 700)
      const minRatio = large ? 3 : 4.5
      if (ratio < minRatio - 0.01) {
        low.push({ text: directText.slice(0, 80), ratio: Math.round(ratio * 100) / 100, fg: style.color, bg: `rgb(${bg[0]}, ${bg[1]}, ${bg[2]})` })
        if (low.length >= 30) break
      }
    }
    return low
  })
}
