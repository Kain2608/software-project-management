import assert from 'node:assert/strict'
import test from 'node:test'

import {
  activateDeviceWarranty,
  loadWarrantyOverview,
  translateWarrantyBlocker,
} from './warrantyApi.js'

const storeId = '00000000-0000-4000-8000-000000000010'
const deviceId = '66666666-6666-4666-8666-666666666666'

test('warrantyApi loads overview, activates warranty and translates blockers safely', async () => {
  await assert.rejects(() => activateDeviceWarranty({ accessToken: 'jwt', deviceId: 'bad' }), /INVALID_DEVICE_ID/)

  const client = {
    get: async (url) => {
      assert.equal(url, '/v1/warranties')
      return {
        data: {
          warranties: [],
          sold_devices: [{ device_id: deviceId, eligible_for_activation: true }],
          claims: [],
          policies: [{ code: 'WAR-12', duration_months: 12 }],
        },
      }
    },
    post: async (url, body) => {
      assert.equal(url, '/v1/warranties/activate')
      assert.equal(body.device_id, deviceId)
      return { data: { warranty_id: 'w-1', idempotent_existing: false } }
    },
  }

  const overview = await loadWarrantyOverview({ accessToken: 'jwt', storeId }, client)
  assert.equal(overview.soldDevices.length, 1)
  assert.equal(overview.policies[0].duration_months, 12)

  const activated = await activateDeviceWarranty({ accessToken: 'jwt', deviceId }, client)
  assert.equal(activated.warranty_id, 'w-1')
  assert.match(translateWarrantyBlocker('MISSING_CUSTOMER_IDENTITY'), /khách hàng/i)
  assert.match(translateWarrantyBlocker('INSTALLATION_NOT_COMPLETED'), /lắp đặt/i)
})
