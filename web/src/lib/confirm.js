import { shallowRef } from 'vue'

// Separate from workspace modals so a confirmation never replaces an open form.
export const confirmation = shallowRef(null)
export function confirmAction(title, content, okText, danger = false) {
  if (confirmation.value) return Promise.resolve(false)
  return new Promise(resolve => {
    confirmation.value = { title, content, okText, danger, resolve }
  })
}
export function finishConfirmation(accepted = false) {
  const current = confirmation.value
  confirmation.value = null
  current?.resolve(accepted)
}
