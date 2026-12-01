import { httpClient } from '../../shared/api/httpClient.js'
import { normalizeCatalogItem } from './posCartModel.js'

const UUID_PATTERN = /^[0-9a-f]{8}-[0-9a-f]{4}-[0-9a-f]{4}-[0-9a-f]{4}-[0-9a-f]{12}$/i

function authConfig(accessToken, extra = {}) {
  if (typeof accessToken !== 'string' || !accessToken.trim()) throw new Error('AUTHENTICATION_REQUIRED')
  return {
    ...extra,
    headers: { Authorization: `Bearer ${accessToken}` },
  }
}

function validateScope({ accessToken, storeId, warehouseId }) {
  if (typeof accessToken !== 'string' || !accessToken.trim()) throw new Error('AUTHENTICATION_REQUIRED')
  if (typeof warehouseId !== 'string' || !UUID_PATTERN.test(warehouseId)) throw new Error('INVALID_WAREHOUSE')
  if (typeof storeId !== 'string' || !UUID_PATTERN.test(storeId)) throw new Error('INVALID_STORE')
}

export async function searchCatalogForPos({ query, accessToken, storeId, warehouseId, signal }, client = httpClient) {
  const normalizedQuery = typeof query === 'string' ? query.trim() : ''
  if (!normalizedQuery || normalizedQuery.length > 100) throw new Error('INVALID_QUERY')
  validateScope({ accessToken, storeId, warehouseId })

  const config = authConfig(accessToken, {
    signal,
    params: { query: normalizedQuery, active: true, limit: 20, offset: 0, store_id: storeId },
  })
  const { data } = await client.get('/v1/products', config)
  if (!Array.isArray(data?.items)) throw new Error('CATALOG_CONTRACT_INVALID')

  return Promise.all(data.items.filter((product) => product?.active === true).map(async (product) => {
    const { data: stock } = await client.get('/v1/inventory/stock', authConfig(accessToken, {
      signal,
      params: { warehouse_id: warehouseId, sku: product.sku, limit: 100, offset: 0 },
    }))
    const row = stock?.items?.find((entry) =>
      typeof entry?.sku_id === 'string' && entry.sku_id.toLowerCase() === product.product_id.toLowerCase() &&
      typeof entry?.warehouse_id === 'string' && entry.warehouse_id.toLowerCase() === warehouseId.toLowerCase())
    const availableQuantity = Number.isSafeInteger(row?.sellable_count) ? row.sellable_count : 0
    return normalizeCatalogItem(product, availableQuantity)
  }))
}

/**
 * Loads active store products and merges real-time warehouse stock in two batched requests.
 * Supports empty query to browse the initial active catalog at the POS counter.
 */
export async function browseCatalogForPos(
  { query = '', accessToken, storeId, warehouseId, limit = 40, offset = 0, signal },
  client = httpClient,
) {
  const normalizedQuery = typeof query === 'string' ? query.trim() : ''
  if (normalizedQuery.length > 100) throw new Error('INVALID_QUERY')
  validateScope({ accessToken, storeId, warehouseId })

  const params = { active: true, limit, offset, store_id: storeId }
  if (normalizedQuery) params.query = normalizedQuery

  const [{ data: productsData }, { data: stockData }] = await Promise.all([
    client.get('/v1/products', authConfig(accessToken, { signal, params })),
    client.get('/v1/inventory/stock', authConfig(accessToken, {
      signal,
      params: { warehouse_id: warehouseId, limit: 100, offset: 0 },
    })),
  ])

  if (!Array.isArray(productsData?.items)) throw new Error('CATALOG_CONTRACT_INVALID')
  const stockRows = Array.isArray(stockData?.items) ? stockData.items : []
  const stockByProduct = new Map()
  for (const entry of stockRows) {
    if (
      typeof entry?.sku_id === 'string' &&
      typeof entry?.warehouse_id === 'string' &&
      entry.warehouse_id.toLowerCase() === warehouseId.toLowerCase()
    ) {
      stockByProduct.set(entry.sku_id.toLowerCase(), entry)
    }
  }

  return productsData.items
    .filter((product) => product?.active === true)
    .map((product) => {
      const row = stockByProduct.get(String(product.product_id || '').toLowerCase())
      const availableQuantity = Number.isSafeInteger(row?.sellable_count) ? row.sellable_count : 0
      return normalizeCatalogItem(product, availableQuantity)
    })
}

export function classifyCartApiError(error) {
  const status = error?.response?.status
  if (error?.message === 'AUTHENTICATION_REQUIRED' || status === 401) {
    return { state: 'auth-required', message: 'Cần phiên đăng nhập hợp lệ để tra cứu danh mục và tồn kho.' }
  }
  if (status === 403) {
    return { state: 'forbidden', message: 'Tài khoản không có quyền xem danh mục hoặc kho đã chọn.' }
  }
  if (status === 404) return { state: 'empty', message: 'Không tìm thấy dữ liệu trong phạm vi được phép.' }
  if (error?.message === 'INVALID_QUERY') return { state: 'error', message: 'Nhập tên hoặc SKU cần tìm (tối đa 100 ký tự).' }
  if (error?.message === 'INVALID_STORE' || error?.message === 'INVALID_WAREHOUSE') return { state: 'error', message: 'Kho bán hàng chưa hợp lệ.' }
  return { state: 'error', message: 'Không thể tải danh mục hoặc tồn kho. Vui lòng thử lại.' }
}
