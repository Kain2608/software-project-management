import { httpClient } from '../../shared/api/httpClient.js'

const UUID_PATTERN = /^[0-9a-f]{8}-[0-9a-f]{4}-[0-9a-f]{4}-[0-9a-f]{4}-[0-9a-f]{12}$/i

export async function loadStoreInventoryOverview(
  { accessToken, storeId, warehouseId, query = '', signal },
  client = httpClient,
) {
  if (typeof accessToken !== 'string' || !accessToken.trim()) {
    throw new Error('AUTHENTICATION_REQUIRED')
  }
  if (typeof storeId !== 'string' || !UUID_PATTERN.test(storeId)) {
    throw new Error('INVALID_STORE')
  }
  if (typeof warehouseId !== 'string' || !UUID_PATTERN.test(warehouseId)) {
    throw new Error('INVALID_WAREHOUSE')
  }

  const headers = { Authorization: `Bearer ${accessToken}` }
  const productParams = { store_id: storeId, limit: 100, offset: 0 }
  const trimmed = typeof query === 'string' ? query.trim() : ''
  if (trimmed) productParams.query = trimmed

  const [{ data: productsRes }, { data: stockRes }] = await Promise.all([
    client.get('/v1/products', { headers, params: productParams, signal }),
    client.get('/v1/inventory/stock', {
      headers,
      params: { warehouse_id: warehouseId, limit: 100, offset: 0 },
      signal,
    }),
  ])

  const products = Array.isArray(productsRes?.items) ? productsRes.items : []
  const stockRows = Array.isArray(stockRes?.items) ? stockRes.items : []
  const stockByProduct = new Map()
  for (const row of stockRows) {
    if (
      typeof row?.sku_id === 'string' &&
      typeof row?.warehouse_id === 'string' &&
      row.warehouse_id.toLowerCase() === warehouseId.toLowerCase()
    ) {
      stockByProduct.set(row.sku_id.toLowerCase(), row)
    }
  }

  const items = products.map((product) => {
    const stock = stockByProduct.get(String(product.product_id || '').toLowerCase())
    const sellable = Number.isSafeInteger(stock?.sellable_count) ? stock.sellable_count : 0
    const reserved = Number.isSafeInteger(stock?.reserved_count) ? stock.reserved_count : 0
    const accounting = Number.isSafeInteger(stock?.accounting_stock)
      ? stock.accounting_stock
      : sellable + reserved
    return {
      productId: product.product_id,
      sku: product.sku,
      name: product.name,
      price: Number(product.price) || 0,
      warrantyMonths: Number.isInteger(product.warranty_months) ? product.warranty_months : 0,
      active: product.active === true,
      specifications: product.specifications && typeof product.specifications === 'object'
        ? product.specifications
        : {},
      updatedAt: product.updated_at || null,
      sellableCount: sellable,
      reservedCount: reserved,
      accountingStock: accounting,
    }
  })

  return {
    fetchedAt: stockRes?.fetched_at || null,
    items,
  }
}

export async function loadProductSpecSummary(
  { accessToken, storeId, productId, signal },
  client = httpClient,
) {
  if (typeof accessToken !== 'string' || !accessToken.trim()) {
    throw new Error('AUTHENTICATION_REQUIRED')
  }
  const { data } = await client.post(
    '/v1/ai/summaries/specifications',
    { store_id: storeId, product_id: productId, locale: 'vi' },
    {
      headers: { Authorization: `Bearer ${accessToken}` },
      signal,
      timeout: 3500,
    },
  )
  return data
}

export function classifyInventoryError(error) {
  const status = error?.response?.status
  if (error?.message === 'AUTHENTICATION_REQUIRED' || status === 401) {
    return { state: 'auth-required', message: 'Phiên đăng nhập hết hạn. Vui lòng đăng nhập lại.' }
  }
  if (status === 403) {
    return { state: 'forbidden', message: 'Bạn không có quyền xem danh mục hoặc tồn kho của cửa hàng này.' }
  }
  return { state: 'error', message: 'Không tải được dữ liệu danh mục và tồn kho. Vui lòng thử lại.' }
}
