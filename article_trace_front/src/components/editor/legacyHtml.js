/**
 * 旧文章 HTML 的兼容转换：Quill 时代用 class 表达排版（ql-align-* / ql-indent-* / ql-size-*），
 * TipTap 只认内联 style，直接喂进去这些 class 会被丢掉——打开就"缩进没了"，保存后彻底回不来。
 *
 * 另外 Quill 里手打的制表符存在文本节点里，TipTap 解析时会被 HTML 空白折叠，
 * 这里统一换成不换行空格（发布后也不会被折叠）。
 */
const INDENT_PX_PER_LEVEL = 2 // em 单位，跟 Indent 扩展的渲染保持一致

const TAB_REPLACEMENT = '\u00a0\u00a0\u00a0\u00a0'

const applyClassFormats = (root) => {
  root.querySelectorAll('[class*="ql-"]').forEach((el) => {
    const classes = Array.from(el.classList)
    classes.forEach((cls) => {
      const align = cls.match(/^ql-align-(left|center|right|justify)$/)
      if (align) {
        el.style.textAlign = align[1]
        el.classList.remove(cls)
        return
      }
      const indent = cls.match(/^ql-indent-(\d)$/)
      if (indent) {
        el.style.paddingLeft = `${Number(indent[1]) * INDENT_PX_PER_LEVEL}em`
        el.classList.remove(cls)
        return
      }
      const size = cls.match(/^ql-size-(\d+)px$/)
      if (size) {
        el.style.fontSize = `${size[1]}px`
        el.classList.remove(cls)
      }
    })
    // 类全被摘掉后会留下 class=""，清掉省得下游再判空
    if (!el.getAttribute('class')) el.removeAttribute('class')
  })
}

/** 表格块：旧文章是 div.ql-table-embed 包一张表，拆掉外壳让 TipTap 的表格扩展接住 */
const unwrapTableEmbeds = (root) => {
  root.querySelectorAll('div.ql-table-embed').forEach((div) => {
    const table = div.querySelector('table')
    if (table) div.replaceWith(table)
  })
}

const expandTabs = (root) => {
  const walker = root.ownerDocument.createTreeWalker(root, NodeFilter.SHOW_TEXT)
  const targets = []
  while (walker.nextNode()) {
    const node = walker.currentNode
    if (node.nodeValue && node.nodeValue.includes('\t')) targets.push(node)
  }
  targets.forEach((node) => {
    if (node.parentElement && node.parentElement.closest('pre, code')) return
    node.nodeValue = node.nodeValue.replace(/\t/g, TAB_REPLACEMENT)
  })
}

export function normalizeIncomingHtml(html) {
  if (!html || (!html.includes('ql-') && !html.includes('\t'))) return html || ''
  const doc = new DOMParser().parseFromString(html, 'text/html')
  unwrapTableEmbeds(doc.body)
  applyClassFormats(doc.body)
  expandTabs(doc.body)
  return doc.body.innerHTML
}
