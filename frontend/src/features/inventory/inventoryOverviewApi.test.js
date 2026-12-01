import assert from 'node:assert/strict'
import test from 'node:test'

import { classifyInventoryError, loadStoreInventoryOverview } from './inventoryOverviewApi.js'

const storeId = '00000000-0000-4000-8000-000000000010'
const warehouseId = '00000000-0000-4000-8000-000000000011'
const productId = '00000000-0000-4000-8000-000000000701'

test('loadStoreInventoryOverview merges products with exact warehouse stock', async () => {
  const client = {
    get: async (path) => {
      if (path === '/v1/products') {
        return {
          data: {
            items: [
              {
                product_id: productId,
                sku: 'TV-55',
                name: 'Smart TV 55',
                price: 12000000,
                warranty_months: 24,
                active: true,
                specifications: { screen: '55 inch 4K' },
              },
            ],
          },
        }
      }
      return {
        data: {
          fetched_at: '2026-11-25T10:00:00Z',
          items: [
            {
              sku_id: productId,
              warehouse_id: warehouseId,
              accounting_stock: 8,
              sellable_count: 7,
              reserved_count: 1,
            },
          ],
        },
      }
    },
  }

  const res = await loadStoreInventoryOverview({ accessToken: 'jwt', storeId, warehouseId }, client)
  assert.equal(res.fetchedAt, '2026-11-25T10:00:00Z')
  assert.equal(res.items.length, 1)
  assert.equal(res.items[0].sellableCount, 7)
  assert.equal(res.items[0].reservedCount, 1)
  assert.equal(res.items[0].accountingStock, 8)
  assert.equal(res.items[0].specifications.screen, '55 inch 4K')
})

test('classifyInventoryError handles auth and forbidden responses safely', () => {
  assert.equal(classifyInventoryError({ response: { status: 401 } }).state, 'auth-required')
  assert.equal(classifyInventoryError({ response: { status: 403 } }).state, 'forbidden')
  assert.equal(classifyInventoryError({ response: { status: 500 } }).state, 'error')
})
