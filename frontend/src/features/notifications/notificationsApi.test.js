import assert from 'node:assert/strict'
import test from 'node:test'

import {
  loadSmsOutbox,
  requeueSmsNotification,
  translateSmsEventType,
} from './notificationsApi.js'

const storeId = '00000000-0000-4000-8000-000000000010'
const eventId = '77777777-7777-4777-8777-777777777777'

test('notificationsApi loads masked SMS outbox, handles requeue and translates event types', async () => {
  await assert.rejects(() => requeueSmsNotification({ accessToken: 'jwt', eventId: 'invalid' }), /INVALID_EVENT_ID/)

  const client = {
    get: async (url, config) => {
      assert.equal(url, '/v1/notifications/sms')
      assert.equal(config.params.status, 'FAILED')
      return {
        data: {
          sms_mode: 'MOCK',
          provider_configured: false,
          simulation_notice: 'Mock mode',
          items: [{ id: eventId, masked_destination: '****678', notification_status: 'FAILED' }],
        },
      }
    },
    post: async (url) => {
      assert.equal(url, `/v1/notifications/sms/${eventId}/requeue`)
      return { data: { event_id: eventId, notification_status: 'QUEUED' } }
    },
  }

  const res = await loadSmsOutbox({ accessToken: 'jwt', storeId, status: 'FAILED' }, client)
  assert.equal(res.smsMode, 'MOCK')
  assert.equal(res.providerConfigured, false)
  assert.equal(res.items[0].masked_destination, '****678')

  const reqRes = await requeueSmsNotification({ accessToken: 'jwt', eventId }, client)
  assert.equal(reqRes.notification_status, 'QUEUED')
  assert.match(translateSmsEventType('WarrantyActivated'), /bảo hành/i)
  assert.match(translateSmsEventType('DeliveryScheduled'), /giao lắp/i)
})
