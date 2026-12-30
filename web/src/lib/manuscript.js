import { apiCall } from '@/api'
import { confirmAction } from '@/lib/confirm'

// Match the same inline references as ResearchAgent. Preserve their first occurrence.
export function referenceKeys(body) {
  return [...new Set(Array.from(body.matchAll(/\[([A-Z]\d+)\]/g), match => match[1]))]
}

export function downloadArticle(title, text) {
  const name = (title || '稿件').replace(/[<>:"/\\|?*\u0000-\u001f]/g, '_').slice(0, 100)
  const blob = new Blob([title + '\n\n' + text], { type:'text/plain;charset=utf-8' })
  const link = document.createElement('a')
  link.download = name + '.txt'
  link.href = URL.createObjectURL(blob)
  document.body.appendChild(link)
  link.click()
  link.remove()
  setTimeout(() => URL.revokeObjectURL(link.href), 30000)
}

export async function confirmSubmission(doc, title, dirty = false) {
  let message = '将交给其他运营人员审核。送审后暂时不能编辑，不会对外发布。'
  if (doc.studioRunId) {
    const { available } = await apiCall('/api/articles/' + doc.id + '/reviewers?brandId=' + doc.brandId)
    if (!available) message = '将进入待审核。当前品牌没有其他运营账号能审核这篇稿件，你不能自审。审核前可以撤回继续修改，不会对外发布。'
  }
  return confirmAction('提交审核？', '《' + title.trim() + '》' + (dirty ? '会先保存修改，随后' : '') + message, '确认送审')
}
