import assert from 'node:assert/strict'
import test from 'node:test'

import {
  cancelAssistedOnlineOrder,
  createAssistedOnlineOrder,
  initiateOnlineSandboxPayment,
  loadOnlineCustomers,
  submitOnlineSandboxCallback,
} from './onlineOrderApi.js'
import {
  canBrowseOnlineCatalog,
  canStaffAssistOnline,
  computeCartTotals,
  resolveOnlineOrderModeCopy,
} from './onlineAssistedModel.js'

const storeId = '00000000-0000-4000-8000-000000000010'
const warehouseId = '00000000-0000-4000-8000-000000000011'
const customerId = '00000000-0000-4000-8000-000000000501'
const productId = '00000000-0000-4000-8000-000000000701'
const idemKey = '11111111-1111-4111-8111-111111111111'
const orderId = '22222222-2222-4222-8222-222222222222'
const paymentId = '33333333-3333-4333-8333-333333333333'

test('onlineAssistedModel restricts assisted checkout solely to CASHIER', () => {
  assert.equal(canStaffAssistOnline('CASHIER'), true)
  assert.equal(canStaffAssistOnline('STORE_MANAGER'), false)
  assert.equal(canStaffAssistOnline('CUSTOMER_SERVICE'), false)
  assert.equal(canBrowseOnlineCatalog('STORE_MANAGER'), true)
  assert.equal(canBrowseOnlineCatalog('CUSTOMER_SERVICE'), true)
  assert.match(resolveOnlineOrderModeCopy('CASHIER').modeBadge, /Thu ngân|tại quầy/i)
  assert.match(resolveOnlineOrderModeCopy('STORE_MANAGER').modeBadge, /chỉ xem/i)
  assert.deepEqual(
    computeCartTotals([
      { quantity: 2, price: 250000 },
      { quantity: 1, price: 12000000 },
    ]),
    { totalUnits: 3, totalAmount: 12500000 },
  )
})

test('createAssistedOnlineOrder sends idempotency key and omits client price', async () => {
  let capturedPost = null
  const client = {
    post: async (url, body, config) => {
      capturedPost = { url, body, config }
      return { data: { order_id: orderId, status: 'RESERVED', channel: 'ONLINE' } }
    },
  }

  const res = await createAssistedOnlineOrder(
    {
      accessToken: 'jwt',
      storeId,
      warehouseId,
      customerId,
      idempotencyKey: idemKey,
      items: [{ productId, quantity: 2 }],
    },
    client,
  )

  assert.equal(res.status, 'RESERVED')
  assert.equal(capturedPost.url, '/v1/online/assisted-orders')
  assert.equal(capturedPost.config.headers['Idempotency-Key'], idemKey)
  assert.equal(capturedPost.body.items[0].unit_price, undefined)
})

test('loadOnlineCustomers, initiate, callback and cancel hit expected API routes', async () => {
  const calls = []
  const client = {
    get: async (url, config) => {
      calls.push(['GET', url, config.params])
      return { data: { items: [{ id: customerId, full_name: 'Khach Demo' }] } }
    },
    post: async (url, body) => {
      calls.push(['POST', url, body])
      return { data: { ok: true, payment_id: paymentId } }
    },
  }

  const customers = await loadOnlineCustomers({ accessToken: 'jwt', storeId, query: 'Demo' }, client)
  assert.equal(customers.length, 1)

  await initiateOnlineSandboxPayment({ accessToken: 'jwt', orderId, method: 'BANK_TRANSFER' }, client)
  await submitOnlineSandboxCallback(
    { accessToken: 'jwt', orderId, paymentId, outcome: 'CAPTURED', providerReference: 'SANDBOX-1' },
    client,
  )
  await cancelAssistedOnlineOrder({ accessToken: 'jwt', orderId }, client)

  assert.equal(calls.length, 4)
  assert.equal(calls[1][1], `/v1/online/assisted-orders/${orderId}/payments/sandbox/initiate`)
  assert.equal(calls[2][1], `/v1/online/assisted-orders/${orderId}/payments/${paymentId}/sandbox/callback`)
  assert.equal(calls[3][1], `/v1/orders/${orderId}/cancel`)
})
