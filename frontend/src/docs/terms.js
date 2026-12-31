import guideMarkdown from './function-reference.md?raw'

/** 将本地 Markdown 详解解析成页面词条，页面只用文本插值展示内容。 */
function parseGuide(markdown) {
  const groups = []
  let currentGroup = null
  let currentItem = null
  const lines = markdown.split(/\r?\n/)
  for (const line of lines) {
    if (line.startsWith('## ')) {
      currentGroup = { id: 'section-' + groups.length, title: line.substring(3).trim(), items: [] }
      groups.push(currentGroup)
      currentItem = null
    } else if (line.startsWith('### ') && currentGroup) {
      currentItem = { id: 'term-' + groups.length + '-' + currentGroup.items.length, title: line.substring(4).trim(), details: [] }
      currentGroup.items.push(currentItem)
    } else if (currentItem && /^(?:- |\d+\. )/.test(line)) {
      const content = line.replace(/^(?:- |\d+\. )/, '').replace(/\*\*/g, '')
      const separator = content.indexOf('：')
      if (separator > 0 && separator <= 18) {
        currentItem.details.push({ label: content.substring(0, separator), text: content.substring(separator + 1) })
      } else {
        currentItem.details.push({ label: '', text: content })
      }
    }
  }
  return groups
}

export const guideGroups = parseGuide(guideMarkdown)
