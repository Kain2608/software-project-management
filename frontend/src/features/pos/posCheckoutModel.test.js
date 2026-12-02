import assert from 'node:assert/strict'
import test from 'node:test'

import {
  buildReceiptItemLookup,
  buildRequiredSerialSlots,
  countSerialProgress,
  findDuplicateLockedSerial,
  serialSlotKey,
} from './posCheckoutModel.js'

const item1 = {
  order_item_id: 'item-1',
  product_id: '00000000-0000-4000-8000-000000000701',
  sku: 'TV-55',
  product_name: 'Smart TV 55 inch',
  quantity: 2,
}

const item2 = {
  order_item_id: 'item-2',
  product_id: '00000000-0000-4000-8000-000000000702',
  sku: 'ACC-CABLE',
  product_name: 'Cáp HDMI 2.1',
  quantity: 1,
}

test('buildRequiredSerialSlots expands multi-quantity lines into per-unit slots', () => {
  const slots = buildRequiredSerialSlots([item1, item2])
  assert.equal(slots.length, 3)
  assert.equal(slots[0].key, 'item-1::0')
  assert.equal(slots[1].key, 'item-1::1')
  assert.equal(slots[2].key, 'item-2::0')
})

test('countSerialProgress blocks reserve readiness until all units across all items are locked', () => {
  const partialLocks = {
    [serialSlotKey('item-1', 0)]: { deviceId: 'dev-1', serial: 'SN-1' },
    [serialSlotKey('item-2', 0)]: { deviceId: 'dev-3', serial: 'SN-3' },
  }
  const partial = countSerialProgress([item1, item2], partialLocks)
  assert.deepEqual(partial, { assigned: 2, total: 3, complete: false })

  const fullLocks = {
    ...partialLocks,
    [serialSlotKey('item-1', 1)]: { deviceId: 'dev-2', serial: 'SN-2' },
  }
  const complete = countSerialProgress([item1, item2], fullLocks)
  assert.deepEqual(complete, { assigned: 3, total: 3, complete: true })
})

test('findDuplicateLockedSerial prevents assigning the same serial twice', () => {
  const locks = {
    'item-1::0': { deviceId: 'dev-1', serial: 'S2-SER-0001' },
  }
  assert.ok(findDuplicateLockedSerial(' S2-SER-0001 ', locks, 'item-1::1'))
  assert.equal(findDuplicateLockedSerial('S2-SER-0001', locks, 'item-1::0'), null)
  assert.equal(findDuplicateLockedSerial('S2-SER-0002', locks, 'item-1::1'), null)
})

test('buildReceiptItemLookup resolves product names and SKUs by product_id case-insensitively', () => {
  const lookup = buildReceiptItemLookup([item1], [{ productId: '00000000-0000-4000-8000-000000000703', sku: 'SPK-1', name: 'Loa Soundbar' }])
  assert.equal(lookup.get('00000000-0000-4000-8000-000000000701').product_name, 'Smart TV 55 inch')
  assert.equal(lookup.get('00000000-0000-4000-8000-000000000703').sku, 'SPK-1')
})
