const UUID_PATTERN = /^[0-9a-f]{8}-[0-9a-f]{4}-[0-9a-f]{4}-[0-9a-f]{4}-[0-9a-f]{12}$/i
const CONTROL_CHAR_PATTERN = /[\u0000-\u001f\u007f]/
export const MAX_BATCH_DEVICES = 500

export function isCanonicalUuid(value) {
  return typeof value === 'string' && UUID_PATTERN.test(value.trim())
}

/** Per V005 only WAREHOUSE_STAFF (and legacy WAREHOUSE alias) holds inventory.receive. */
export function canReceiveGoodsRole(role) {
  return role === 'WAREHOUSE_STAFF' || role === 'WAREHOUSE'
}

/** Matches backend DeviceIdentifierValidator.isValidImeiLuhn and PostgreSQL sasms.valid_imei. */
export function isValidImeiLuhn(imei) {
  if (typeof imei !== 'string' || !/^\d{15}$/.test(imei)) {
    return false
  }
  let sum = 0
  for (let i = 0; i < 15; i += 1) {
    const digit = imei.charCodeAt(i) - 48
    if ((i + 1) % 2 === 0) {
      const doubled = digit * 2
      sum += doubled > 9 ? doubled - 9 : doubled
    } else {
      sum += digit
    }
  }
  return sum % 10 === 0
}

export function validateReceivingRow(row) {
  const rawSerial = typeof row?.serial === 'string' ? row.serial : ''
  const trimmedSerial = rawSerial.trim()
  const rawImei = typeof row?.imei === 'string' ? row.imei : ''
  const trimmedImei = rawImei.trim()

  const errors = []
  const warnings = []

  if (!trimmedSerial) {
    errors.push('ERR_REQUIRED: Số Serial không được để trống.')
  } else {
    if (trimmedSerial.length > 128) {
      errors.push('ERR_LENGTH: Serial vượt quá 128 ký tự.')
    }
    if (CONTROL_CHAR_PATTERN.test(trimmedSerial)) {
      errors.push('ERR_FORMAT: Serial chứa ký tự điều khiển không hợp lệ.')
    }
    if (rawSerial !== trimmedSerial) {
      warnings.push('Có khoảng trắng ở đầu hoặc cuối; máy chủ sẽ tự cắt bỏ trước khi lưu.')
    }
  }

  if (trimmedImei.length > 0) {
    if (!/^\d{15}$/.test(trimmedImei)) {
      errors.push('ERR_FORMAT: IMEI phải gồm đúng 15 chữ số.')
    } else if (!isValidImeiLuhn(trimmedImei)) {
      errors.push('ERR_CHECKSUM: IMEI không đạt mã kiểm tra Luhn MOD-10.')
    }
  }

  return {
    rawSerial,
    serial: trimmedSerial,
    imei: trimmedImei || null,
    errors,
    warnings,
    valid: errors.length === 0,
  }
}

export function parseBulkSerialLines(rawText) {
  if (typeof rawText !== 'string' || !rawText.trim()) return []
  return rawText
    .split(/\r?\n/)
    .map((line) => line.replace(/\r/g, ''))
    .filter((line) => line.trim().length > 0)
    .map((line) => {
      const parts = line.split(/[\t,;]+/)
      return {
        serial: parts[0] ?? '',
        imei: parts[1] ?? '',
      }
    })
}

export function validateBatchDraft(rows, options = {}) {
  const safeRows = Array.isArray(rows) ? rows : []
  const checked = safeRows.map((row) => validateReceivingRow(row))

  const serialCounts = new Map()
  const imeiCounts = new Map()
  for (const item of checked) {
    if (item.serial) {
      serialCounts.set(item.serial, (serialCounts.get(item.serial) || 0) + 1)
    }
    if (item.imei) {
      imeiCounts.set(item.imei, (imeiCounts.get(item.imei) || 0) + 1)
    }
  }

  const annotated = checked.map((item) => {
    const errors = [...item.errors]
    const duplicateSerial = item.serial && (serialCounts.get(item.serial) || 0) > 1
    const duplicateImei = item.imei && (imeiCounts.get(item.imei) || 0) > 1
    if (duplicateSerial) {
      errors.push('ERR_DUPLICATE: Serial đang bị trùng trong cùng lô nhập.')
    }
    if (duplicateImei) {
      errors.push('ERR_DUPLICATE: IMEI đang bị trùng trong cùng lô nhập.')
    }
    return {
      ...item,
      duplicateSerial: Boolean(duplicateSerial),
      duplicateImei: Boolean(duplicateImei),
      errors,
      valid: errors.length === 0,
    }
  })

  const validCount = annotated.filter((r) => r.valid).length
  const errorCount = annotated.length - validCount
  const remainingQty = options?.remainingQty
  const nf = new Intl.NumberFormat('vi-VN')
  let sizeError = ''
  if (annotated.length === 0) {
    sizeError = 'Chưa có thiết bị nào trong danh sách nhập.'
  } else if (annotated.length > MAX_BATCH_DEVICES) {
    sizeError = `Mỗi lần xác nhận chỉ được nhập tối đa ${nf.format(MAX_BATCH_DEVICES)} thiết bị.`
  } else if (Number.isInteger(remainingQty) && remainingQty === 0) {
    sizeError = `Số lượng trong lô (${nf.format(annotated.length)}) vượt quá số lượng còn phải nhận (0) — dòng phiếu đã nhận đủ.`
  } else if (Number.isInteger(remainingQty) && remainingQty > 0 && annotated.length > remainingQty) {
    sizeError = `Số lượng trong lô (${nf.format(annotated.length)}) vượt quá số lượng còn phải nhận (${nf.format(remainingQty)}) của dòng phiếu.`
  }

  const exceedsRemaining = Number.isInteger(remainingQty) && remainingQty >= 0 && annotated.length > remainingQty
  return {
    rows: annotated,
    totalCount: annotated.length,
    validCount,
    errorCount,
    sizeError,
    readyToSubmit:
      annotated.length > 0 &&
      annotated.length <= MAX_BATCH_DEVICES &&
      !exceedsRemaining &&
      errorCount === 0,
    payloadDevices: annotated.map((r) => ({ serial: r.serial, imei: r.imei })),
  }
}

export function formatReceiptStatusLabel(status) {
  const normalized = String(status || '').trim().toUpperCase()
  if (normalized === 'OPEN') return 'Đang mở'
  if (normalized === 'CONFIRMED') return 'Đã xác nhận'
  if (normalized === 'CLOSED') return 'Đã đóng'
  return status ? String(status) : 'Không xác định'
}

export function computeReceiptItemRemainingQty(item) {
  if (!item || typeof item !== 'object') return null
  if (Number.isInteger(item.remaining_qty)) return Math.max(0, item.remaining_qty)
  if (Number.isInteger(item.expected_qty)) {
    const received = Number.isInteger(item.received_qty) ? item.received_qty : 0
    return Math.max(0, item.expected_qty - received)
  }
  return null
}

export function canOpenConfirmBatch({
  canReceive,
  receiptSupport,
  selectedReceipt,
  selectedReceiptItem,
  receiptItemId,
  validation,
  submitState,
}) {
  if (!canReceive || submitState === 'submitting') return false
  if (!isCanonicalUuid(receiptItemId)) return false
  if (receiptSupport === 'supported' && (!selectedReceipt || !selectedReceiptItem)) return false
  if (selectedReceipt && String(selectedReceipt.status || 'OPEN').toUpperCase() !== 'OPEN') return false
  const remaining = computeReceiptItemRemainingQty(selectedReceiptItem)
  if (Number.isInteger(remaining) && remaining <= 0) return false
  return Boolean(validation?.readyToSubmit)
}

export function computeDraftFingerprint(receiptItemId, payloadDevices) {
  return JSON.stringify({
    receiptItemId: String(receiptItemId || '').trim().toLowerCase(),
    devices: Array.isArray(payloadDevices) ? payloadDevices : [],
  })
}

export function createUuidV4() {
  if (typeof globalThis.crypto?.randomUUID === 'function') {
    return globalThis.crypto.randomUUID()
  }
  const bytes = new Uint8Array(16)
  globalThis.crypto.getRandomValues(bytes)
  bytes[6] = (bytes[6] & 0x0f) | 0x40
  bytes[8] = (bytes[8] & 0x3f) | 0x80
  const hex = Array.from(bytes, (b) => b.toString(16).padStart(2, '0')).join('')
  return `${hex.slice(0, 8)}-${hex.slice(8, 12)}-${hex.slice(12, 16)}-${hex.slice(16, 20)}-${hex.slice(20)}`
}
