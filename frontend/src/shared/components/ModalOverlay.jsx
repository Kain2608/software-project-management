import { useLayoutEffect, useRef } from 'react'

const tabbableSelector = 'a[href], button, input, select, textarea, [tabindex], [contenteditable="true"]'

export default function ModalOverlay({ className, label, onClose, returnFocus, children }) {
  const dialogRef = useRef(null)

  useLayoutEffect(() => {
    const dialog = dialogRef.current
    const previous = returnFocus ?? document.activeElement
    dialog.showModal()
    dialog.querySelector('[data-initial-focus]')?.focus()
    return () => {
      dialog.close()
      if (previous?.isConnected) previous.focus()
    }
  }, [returnFocus])

  function keepTabInDialog(event) {
    if (event.key !== 'Tab' || event.defaultPrevented) return
    const dialog = dialogRef.current
    const stops = [...dialog.querySelectorAll(tabbableSelector)].filter((element) =>
      element.tabIndex >= 0 && !element.matches(':disabled') &&
      !element.closest('[inert]') && element.getClientRects().length > 0 &&
      getComputedStyle(element).visibility === 'visible')
    if (stops.length === 0) {
      event.preventDefault()
      return
    }
    const index = stops.indexOf(document.activeElement)
    if (index < 0 || (event.shiftKey ? index === 0 : index === stops.length - 1)) {
      event.preventDefault()
      stops[event.shiftKey ? stops.length - 1 : 0].focus()
    }
  }

  return (
    <dialog
      ref={dialogRef}
      className={`sasms-overlay ${className}`}
      role="dialog"
      aria-modal="true"
      aria-label={label}
      onCancel={(event) => {
        event.preventDefault()
        onClose()
      }}
      onKeyDown={keepTabInDialog}
      onClick={(event) => {
        if (event.target === event.currentTarget) onClose()
      }}
    >
      {children}
    </dialog>
  )
}
