/* Pure helpers for POS Checkout multi-unit Serial/IMEI assignment and receipt enrichment */

export function serialSlotKey(orderItemId, slotIndex) {
  return `${orderItemId}::${slotIndex}`
}

export function buildRequiredSerialSlots(items = []) {
  const slots = []
  for (const item of items) {
    const itemId = item?.order_item_id || item?.id
    const qty = Number.isInteger(item?.quantity) && item.quantity > 0 ? item.quantity : 1
    if (!itemId) continue
    for (let index = 0; index < qty; index += 1) {
      slots.push({
        key: serialSlotKey(itemId, index),
        orderItemId: itemId,
        slotIndex: index,
        quantity: qty,
        productId: item.product_id,
        sku: item.sku || '',
        productName: item.product_name || item.name || '',
      })
    }
  }
  return slots
}

export function countSerialProgress(items = [], deviceLocks = {}) {
  const slots = buildRequiredSerialSlots(items)
  const total = slots.length
  const assigned = slots.filter((slot) => Boolean(deviceLocks?.[slot.key]?.deviceId)).length
  return {
    assigned,
    total,
    complete: total > 0 && assigned === total,
  }
}

export function findDuplicateLockedSerial(serial, deviceLocks = {}, currentSlotKey = null) {
  const normalized = typeof serial === 'string' ? serial.trim() : ''
  if (!normalized) return null
  for (const [key, lock] of Object.entries(deviceLocks || {})) {
    if (key !== currentSlotKey && lock?.serial && lock.serial.trim() === normalized) {
      return lock
    }
  }
  return null
}

export function buildReceiptItemLookup(...sources) {
  const map = new Map()
  for (const list of sources) {
    if (!Array.isArray(list)) continue
    for (const item of list) {
      const id = item?.product_id || item?.productId
      if (typeof id === 'string' && id.trim()) {
        map.set(id.toLowerCase(), item)
      }
    }
  }
  return map
}
