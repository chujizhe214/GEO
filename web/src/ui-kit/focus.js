// A Material field renders its editable element asynchronously in a shadow root.
// Reka's initial focus event can fire before that first render finishes.
export async function focusDialogField(event) {
  const target = event.target.querySelector('[data-search-row],md-outlined-text-field:not([disabled]),.pick-input:not(:disabled)')
  if (!target) return
  event.preventDefault()
  await target.updateComplete
  if (target.isConnected) target.focus({preventScroll:true})
}
