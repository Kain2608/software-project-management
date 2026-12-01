import assert from 'node:assert/strict'
import test from 'node:test'

import {
  cancelOrderAction,
  expireOrderAction,
  listOrders,
  loadOrderDetail,
} from './orderManagementApi.js'

const storeId = '00000000-0000-4000-8000-000000000010'
const orderId = '22222222-2222-4222-8222-222222222222'

test('listOrders passes filters cleanly and normalizes totals', async () => {
  let receivedParams = null
  const client = {
    get: async (url, config) => {
      receivedParams = { url, params: config.params }
      return { data: { items: [{ id: orderId, code: 'ORD-01' }], count: 1, total_count: 1 } }
    },
  }

  const res = await listOrders(
    { accessToken: 'jwt', storeId, channel: 'ONLINE', status: 'RESERVED', query: 'ORD' },
    client,
  )
  assert.equal(receivedParams.url, '/v1/orders')
  assert.equal(receivedParams.params.channel, 'ONLINE')
  assert.equal(receivedParams.params.status, 'RESERVED')
  assert.equal(res.totalCount, 1)
  assert.equal(res.items[0].code, 'ORD-01')
})

test('loadOrderDetail, cancelOrderAction and expireOrderAction validate UUIDs and call endpoints', async () => {
  await assert.rejects(() => loadOrderDetail({ accessToken: 'jwt', orderId: 'bad-id' }), /INVALID_ORDER_ID/)
  const urls = []
  const client = {
    get: async (url) => {
      urls.push(url)
      return { data: { order: { id: orderId } } }
    },
    post: async (url) => {
      urls.push(url)
      return { data: { order_id: orderId, status: 'CANCELLED', expired: true } }
    },
  }
  await loadOrderDetail({ accessToken: 'jwt', orderId }, client)
  await cancelOrderAction({ accessToken: 'jwt', orderId }, client)
  const exp = await expireOrderAction({ accessToken: 'jwt', orderId }, client)
  assert.equal(exp.expired, true)
  assert.deepEqual(urls, [`/v1/orders/${orderId}`, `/v1/orders/${orderId}/cancel`, `/v1/orders/${orderId}/expire`])
})
