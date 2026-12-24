import { nextTick } from 'vue'

export async function focusFirstInvalidField(form, invalidFields) {
  await nextTick()
  const first = form?.fields?.find(field => field.validateState === 'error')
    ?? form?.getField?.(Object.keys(invalidFields ?? {})[0])
  const element = first?.$el
  if (!element) return

  element.scrollIntoView({ block: 'nearest', inline: 'nearest', behavior: 'instant' })
  element.querySelector('input:not(:disabled):not([type="hidden"]), textarea:not(:disabled), select:not(:disabled), button:not(:disabled), [contenteditable="true"], [tabindex="0"]')
    ?.focus({ preventScroll: true })
}
