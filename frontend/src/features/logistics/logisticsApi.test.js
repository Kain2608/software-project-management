import assert from 'node:assert/strict'
import test from 'node:test'

import {
  listDeliveries,
  loadDeliveryDetail,
  loadPendingDeliveryOrders,
  loadTechnicians,
  recordDeliveryResult,
  scheduleDelivery,
} from './logisticsApi.js'

const storeId = '00000000-0000-4000-8000-000000000010'
const orderId = '22222222-2222-4222-8222-222222222222'
const techId = '44444444-4444-4444-8444-444444444444'
const deliveryId = '55555555-5555-4555-8555-555555555555'

test('logisticsApi queries pending orders, technicians, deliveries and schedules properly', async () => {
  const calls = []
  const client = {
    get: async (url, config) => {
      calls.push(['GET', url, config.params])
      if (url.endsWith('/detail')) return { data: { delivery: { delivery_id: deliveryId } } }
      return { data: { items: [{ id: 'item-1' }] } }
    },
    post: async (url, body) => {
      calls.push(['POST', url, body])
      return { data: { delivery_id: deliveryId, status: 'ASSIGNED' } }
    },
  }

  assert.equal((await loadPendingDeliveryOrders({ accessToken: 'jwt', storeId }, client)).length, 1)
  assert.equal((await loadTechnicians({ accessToken: 'jwt', storeId }, client)).length, 1)
  assert.equal((await listDeliveries({ accessToken: 'jwt', storeId, status: 'ASSIGNED' }, client)).length, 1)
  await loadDeliveryDetail({ accessToken: 'jwt', deliveryId }, client)
  await scheduleDelivery(
    {
      accessToken: 'jwt',
      orderId,
      technicianId: techId,
      scheduledStart: '2026-11-30T03:00:00Z',
      scheduledEnd: '2026-11-30T04:00:00Z',
      address: 'Ha Noi',
    },
    client,
  )
  await recordDeliveryResult(
    { accessToken: 'jwt', deliveryId, result: 'COMPLETED', evidenceReference: 'BB-01' },
    client,
  )

  assert.equal(calls.length, 6)
  assert.equal(calls[4][1], '/v1/logistics/deliveries')
  assert.equal(calls[4][2].order_id, orderId)
  assert.equal(calls[5][1], `/v1/logistics/deliveries/${deliveryId}/result`)
  assert.equal(calls[5][2].evidence_reference, 'BB-01')
})
