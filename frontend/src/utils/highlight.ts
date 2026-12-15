export interface HighlightSegment {
  text: string
  hit: boolean
}

/** 超长片段截断(仅用于预览展示,不改变原文语义) */
export function truncate(text: string, max: number): string {
  if (text.length <= max) return text
  return `${text.slice(0, max)}…`
}

/**
 * 将文本按查询词切分为安全片段,供模板插值渲染(不拼 v-html,规避 XSS)。
 * 大小写不敏感;query 去空白后为空时原样返回整段。
 */
export function splitByQuery(text: string, query: string): HighlightSegment[] {
  if (!text) return []
  const q = query.trim()
  if (!q) return [{ text, hit: false }]
  const needle = q.toLowerCase()
  if (!needle) return [{ text, hit: false }]

  // 逐字符构建 lowercase 字符串与原文 UTF-16 索引映射，避免 İ -> i\u0307 等大小写展开导致切片错位
  const origStart: number[] = []
  const origEnd: number[] = []
  let hay = ''
  for (let i = 0; i < text.length; ) {
    const cp = text.codePointAt(i)
    const step = cp !== undefined && cp > 0xffff ? 2 : 1
    const lower = text.slice(i, i + step).toLowerCase()
    for (let k = 0; k < lower.length; k++) {
      origStart.push(i)
      origEnd.push(i + step)
    }
    hay += lower
    i += step
  }

  let hayFrom = 0
  let idx = hay.indexOf(needle, hayFrom)
  if (idx < 0) return [{ text, hit: false }]

  const out: HighlightSegment[] = []
  let origFrom = 0
  while (idx >= 0) {
    const hitStart = origStart[idx]
    const hitEnd = origEnd[idx + needle.length - 1]
    if (hitStart < origFrom) {
      hayFrom = idx + 1
      idx = hay.indexOf(needle, hayFrom)
      continue
    }
    if (hitStart > origFrom) out.push({ text: text.slice(origFrom, hitStart), hit: false })
    out.push({ text: text.slice(hitStart, hitEnd), hit: true })
    origFrom = hitEnd
    hayFrom = idx + needle.length
    idx = hay.indexOf(needle, hayFrom)
  }
  if (origFrom < text.length) out.push({ text: text.slice(origFrom), hit: false })
  return out.length ? out : [{ text, hit: false }]
}
