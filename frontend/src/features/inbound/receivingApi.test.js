import assert from 'node:assert/strict'
import test from 'node:test'
import {
  canOpenConfirmBatch,
  canReceiveGoodsRole,
  computeDraftFingerprint,
  formatReceiptStatusLabel,
  isValidImeiLuhn,
  parseBulkSerialLines,
  validateBatchDraft,
  validateReceivingRow,
} from './receivingModel.js'
import {
  classifyReceivingError,
  loadOpenGoodsReceipts,
  submitReceiveDeviceBatch,
} from './receivingApi.js'
import { formatVnNumber } from '../../shared/utils/specLabels.js'

const RECEIPT_ITEM_ID = '00000000-0000-4000-8000-000000000062'
const IDEMPOTENCY_KEY = '11111111-1111-4111-8111-111111111111'
const WAREHOUSE_ID = '00000000-0000-4000-8000-000000000011'

test('canReceiveGoodsRole allows only WAREHOUSE_STAFF / legacy WAREHOUSE', () => {
  assert.equal(canReceiveGoodsRole('WAREHOUSE_STAFF'), true)
  assert.equal(canReceiveGoodsRole('CASHIER'), false)
  assert.equal(canReceiveGoodsRole('STORE_MANAGER'), false)
  assert.equal(canReceiveGoodsRole('CATALOG_MANAGER'), false)
})

test('isValidImeiLuhn matches 15-digit Luhn MOD-10 checksum', () => {
  assert.equal(isValidImeiLuhn('490154203237518'), true)
  assert.equal(isValidImeiLuhn('490154203237519'), false)
  assert.equal(isValidImeiLuhn('12345'), false)
  assert.equal(isValidImeiLuhn('49015420323751a'), false)
})

test('validateReceivingRow preserves leading zeros/case and flags whitespace/checksum errors', () => {
  const withZeros = validateReceivingRow({ serial: '00123abC', imei: '490154203237518' })
  assert.equal(withZeros.valid, true)
  assert.equal(withZeros.serial, '00123abC')
  assert.equal(withZeros.warnings.length, 0)

  const trimmedWarn = validateReceivingRow({ serial: '  SER-001 ', imei: '' })
  assert.equal(trimmedWarn.valid, true)
  assert.equal(trimmedWarn.serial, 'SER-001')
  assert.equal(trimmedWarn.imei, null)
  assert.equal(trimmedWarn.warnings.length, 1)

  const badImei = validateReceivingRow({ serial: 'SER-002', imei: '490154203237519' })
  assert.equal(badImei.valid, false)
  assert.match(badImei.errors[0], /ERR_CHECKSUM/)
})

test('parseBulkSerialLines and validateBatchDraft catch duplicates within batch', () => {
  const parsed = parseBulkSerialLines('SER-100\nSER-101,490154203237518\nSER-100\n')
  assert.equal(parsed.length, 3)

  const summary = validateBatchDraft(parsed)
  assert.equal(summary.readyToSubmit, false)
  assert.equal(summary.errorCount, 2)
  assert.equal(summary.rows[0].duplicateSerial, true)
  assert.equal(summary.rows[1].valid, true)
  assert.equal(summary.rows[2].duplicateSerial, true)

  const fpA = computeDraftFingerprint(RECEIPT_ITEM_ID, [{ serial: 'A', imei: null }])
  const fpB = computeDraftFingerprint(RECEIPT_ITEM_ID, [{ serial: 'B', imei: null }])
  assert.notEqual(fpA, fpB)
})

test('submitReceiveDeviceBatch sends Idempotency-Key header and payload cleanly', async () => {
  const calls = []
  const client = {
    async post(path, body, config) {
      calls.push([path, body, config])
      return {
        data: {
          request_key: IDEMPOTENCY_KEY,
          receipt_item_id: RECEIPT_ITEM_ID,
          device_ids: ['22222222-2222-4222-8222-222222222222'],
          received_count: 1,
          status: 'CONFIRMED',
        },
      }
    },
  }
  const result = await submitReceiveDeviceBatch(
    {
      accessToken: 'jwt',
      receiptItemId: RECEIPT_ITEM_ID,
      idempotencyKey: IDEMPOTENCY_KEY,
      devices: [{ serial: 'DEMO-HDMI-006', imei: null }],
    },
    client,
  )
  assert.equal(result.status, 'CONFIRMED')
  assert.equal(calls[0][0], `/v1/inventory/receipt-items/${RECEIPT_ITEM_ID}/device-batches`)
  assert.equal(calls[0][2].headers['Idempotency-Key'], IDEMPOTENCY_KEY)
})

test('loadOpenGoodsReceipts returns open receipts, forbidden state and missing endpoint state cleanly', async () => {
  const okClient = {
    async get(path, config) {
      assert.equal(path, '/v1/inventory/receipts')
      assert.equal(config.params.warehouse_id, WAREHOUSE_ID)
      assert.equal(config.params.status, 'OPEN')
      return {
        data: {
          count: 1,
          items: [{ receipt_id: 'r1', code: 'DEMO-GR-001', items: [] }],
        },
      }
    },
  }
  const loaded = await loadOpenGoodsReceipts({ accessToken: 'jwt', warehouseId: WAREHOUSE_ID }, okClient)
  assert.equal(loaded.supported, true)
  assert.equal(loaded.forbidden, false)
  assert.equal(loaded.receipts[0].code, 'DEMO-GR-001')

  const forbiddenClient = {
    async get() {
      const err = new Error('Forbidden')
      err.response = { status: 403 }
      throw err
    },
  }
  const denied = await loadOpenGoodsReceipts({ accessToken: 'jwt', warehouseId: WAREHOUSE_ID }, forbiddenClient)
  assert.equal(denied.supported, true)
  assert.equal(denied.forbidden, true)
  assert.deepEqual(denied.receipts, [])

  const client404 = {
    async get() {
      const err = new Error('Not found')
      err.response = { status: 404 }
      throw err
    },
  }
  const missing = await loadOpenGoodsReceipts({ accessToken: 'jwt', warehouseId: WAREHOUSE_ID }, client404)
  assert.equal(missing.supported, false)
  assert.deepEqual(missing.receipts, [])

  const overRemaining = validateBatchDraft(
    [{ serial: 'SER-1', imei: '' }, { serial: 'SER-2', imei: '' }],
    { remainingQty: 1 },
  )
  assert.equal(overRemaining.readyToSubmit, false)
  assert.match(overRemaining.sizeError, /vượt quá số lượng còn phải nhận/)
})

test('classifyReceivingError handles 403, 409, 422 and timeout safely', () => {
  assert.equal(classifyReceivingError({ response: { status: 403 } }).state, 'forbidden')
  assert.equal(classifyReceivingError({ response: { status: 409, data: { code: 'DUPLICATE' } } }).state, 'duplicate')
  assert.equal(classifyReceivingError({ response: { status: 422 } }).state, 'validation')
  assert.equal(classifyReceivingError({ code: 'ECONNABORTED' }).state, 'uncertain')
})

test('BUG-UX-03 & Req 8: confirm button enablement guards, idempotency conflict, Vietnamese labels and vi-VN quantity format', async () => {
  const openReceipt = { receipt_id: 'r1', code: 'DEMO-GR-001', status: 'OPEN' }
  const openItem = {
    receipt_item_id: RECEIPT_ITEM_ID,
    sku: 'DEMO-HDMI',
    expected_qty: 100,
    received_qty: 7,
    remaining_qty: 93,
  }

  // 1. Empty batch disables confirm & rejects submit
  const emptyValidation = validateBatchDraft([], { remainingQty: 93 })
  assert.equal(
    canOpenConfirmBatch({
      canReceive: true,
      receiptSupport: 'supported',
      selectedReceipt: openReceipt,
      selectedReceiptItem: openItem,
      receiptItemId: RECEIPT_ITEM_ID,
      validation: emptyValidation,
      submitState: 'idle',
    }),
    false,
  )
  await assert.rejects(
    () =>
      submitReceiveDeviceBatch({
        accessToken: 'jwt',
        receiptItemId: RECEIPT_ITEM_ID,
        idempotencyKey: IDEMPOTENCY_KEY,
        devices: [],
      }),
    /EMPTY_DEVICES_BATCH/,
  )

  // 2. Duplicate serial inside batch disables confirm
  const dupValidation = validateBatchDraft([{ serial: 'DUP-1', imei: '' }, { serial: 'DUP-1', imei: '' }], {
    remainingQty: 93,
  })
  assert.equal(
    canOpenConfirmBatch({
      canReceive: true,
      receiptSupport: 'supported',
      selectedReceipt: openReceipt,
      selectedReceiptItem: openItem,
      receiptItemId: RECEIPT_ITEM_ID,
      validation: dupValidation,
      submitState: 'idle',
    }),
    false,
  )

  // 3. Invalid IMEI disables confirm
  const badImeiValidation = validateBatchDraft([{ serial: 'SN-1', imei: '490154203237519' }], {
    remainingQty: 93,
  })
  assert.equal(badImeiValidation.readyToSubmit, false)

  // 4. Exceeding remainingQty or zero remainingQty disables confirm
  const overValidation = validateBatchDraft([{ serial: 'SN-1', imei: '' }], { remainingQty: 0 })
  assert.equal(overValidation.readyToSubmit, false)
  assert.match(overValidation.sizeError, /đã nhận đủ/)
  assert.equal(
    canOpenConfirmBatch({
      canReceive: true,
      receiptSupport: 'supported',
      selectedReceipt: openReceipt,
      selectedReceiptItem: { ...openItem, remaining_qty: 0 },
      receiptItemId: RECEIPT_ITEM_ID,
      validation: validateBatchDraft([{ serial: 'SN-1', imei: '' }]),
      submitState: 'idle',
    }),
    false,
  )

  // 5. Missing receipt/item or non-OPEN receipt or non-warehouse role disables confirm
  const okValidation = validateBatchDraft([{ serial: 'DEMO-HDMI-008', imei: '' }], { remainingQty: 93 })
  assert.equal(
    canOpenConfirmBatch({
      canReceive: true,
      receiptSupport: 'supported',
      selectedReceipt: null,
      selectedReceiptItem: openItem,
      receiptItemId: RECEIPT_ITEM_ID,
      validation: okValidation,
      submitState: 'idle',
    }),
    false,
  )
  assert.equal(
    canOpenConfirmBatch({
      canReceive: true,
      receiptSupport: 'supported',
      selectedReceipt: { ...openReceipt, status: 'CLOSED' },
      selectedReceiptItem: openItem,
      receiptItemId: RECEIPT_ITEM_ID,
      validation: okValidation,
      submitState: 'idle',
    }),
    false,
  )
  assert.equal(
    canOpenConfirmBatch({
      canReceive: true,
      receiptSupport: 'supported',
      selectedReceipt: openReceipt,
      selectedReceiptItem: openItem,
      receiptItemId: RECEIPT_ITEM_ID,
      validation: okValidation,
      submitState: 'idle',
    }),
    true,
  )

  // 6. 409 DUPLICATE, 422 IDEMPOTENCY_CONFLICT, 403 wrong store and clean Vietnamese copy
  const dupErr = classifyReceivingError({ response: { status: 409, data: { code: 'DUPLICATE' } } })
  assert.equal(dupErr.state, 'duplicate')
  const idemErr = classifyReceivingError({ response: { status: 422, data: { code: 'IDEMPOTENCY_CONFLICT' } } })
  assert.equal(idemErr.state, 'validation')
  assert.match(idemErr.message, /Khóa phiên gửi giao dịch/)
  const forbiddenErr = classifyReceivingError({ response: { status: 403 } })
  assert.equal(/inventory\.receive|V005|D35|WAREHOUSE_STAFF/.test(forbiddenErr.message), false)

  // 7. Localized statuses and number formatting
  assert.equal(formatReceiptStatusLabel('OPEN'), 'Đang mở')
  assert.equal(formatReceiptStatusLabel('CONFIRMED'), 'Đã xác nhận')
  assert.equal(formatReceiptStatusLabel('CLOSED'), 'Đã đóng')
  assert.equal(formatVnNumber(100005), '100.005')
})
