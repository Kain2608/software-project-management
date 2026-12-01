import { httpClient } from '../../shared/api/httpClient.js'
import { isCanonicalUuid } from './receivingModel.js'

export async function loadOpenGoodsReceipts(
  { accessToken, warehouseId = null, status = 'OPEN', signal },
  client = httpClient,
) {
  if (typeof accessToken !== 'string' || !accessToken.trim()) {
    throw new Error('AUTHENTICATION_REQUIRED')
  }
  try {
    const params = {}
    if (isCanonicalUuid(warehouseId)) params.warehouse_id = warehouseId.trim()
    if (typeof status === 'string' && status.trim()) params.status = status.trim().toUpperCase()
    const { data } = await client.get('/v1/inventory/receipts', {
      headers: { Authorization: `Bearer ${accessToken}` },
      params,
      signal,
    })
    return {
      supported: true,
      forbidden: false,
      receipts: Array.isArray(data?.items) ? data.items : Array.isArray(data) ? data : [],
    }
  } catch (error) {
    const responseStatus = error?.response?.status
    if (responseStatus === 404 || responseStatus === 405) {
      return { supported: false, forbidden: false, receipts: [] }
    }
    if (responseStatus === 403) {
      return { supported: true, forbidden: true, receipts: [] }
    }
    throw error
  }
}

export async function submitReceiveDeviceBatch(
  { accessToken, receiptItemId, idempotencyKey, devices, signal },
  client = httpClient,
) {
  if (typeof accessToken !== 'string' || !accessToken.trim()) {
    throw new Error('AUTHENTICATION_REQUIRED')
  }
  if (!isCanonicalUuid(receiptItemId)) {
    throw new Error('INVALID_RECEIPT_ITEM_ID')
  }
  if (!isCanonicalUuid(idempotencyKey)) {
    throw new Error('INVALID_IDEMPOTENCY_KEY')
  }
  if (!Array.isArray(devices) || devices.length === 0) {
    throw new Error('EMPTY_DEVICES_BATCH')
  }

  const { data } = await client.post(
    `/v1/inventory/receipt-items/${encodeURIComponent(receiptItemId.trim())}/device-batches`,
    { devices },
    {
      headers: {
        Authorization: `Bearer ${accessToken}`,
        'Idempotency-Key': idempotencyKey.trim(),
      },
      signal,
      timeout: 15000,
    },
  )
  return data
}

export async function loadWarehouseStockSummary(
  { accessToken, storeId, warehouseId, signal },
  client = httpClient,
) {
  if (typeof accessToken !== 'string' || !accessToken.trim()) {
    throw new Error('AUTHENTICATION_REQUIRED')
  }
  if (!isCanonicalUuid(warehouseId)) {
    throw new Error('INVALID_WAREHOUSE')
  }

  const headers = { Authorization: `Bearer ${accessToken}` }
  const [{ data: stockRes }, { data: productsRes }] = await Promise.all([
    client.get('/v1/inventory/stock', {
      headers,
      params: { warehouse_id: warehouseId, limit: 100, offset: 0 },
      signal,
    }),
    isCanonicalUuid(storeId)
      ? client.get('/v1/products', {
          headers,
          params: { store_id: storeId, limit: 100, offset: 0 },
          signal,
        })
      : Promise.resolve({ data: { items: [] } }),
  ])

  const productsById = new Map()
  for (const prod of productsRes?.items || []) {
    if (typeof prod?.product_id === 'string') {
      productsById.set(prod.product_id.toLowerCase(), prod)
    }
  }

  const items = (stockRes?.items || [])
    .filter(
      (row) =>
        typeof row?.warehouse_id === 'string' &&
        row.warehouse_id.toLowerCase() === warehouseId.toLowerCase(),
    )
    .map((row) => {
      const product = productsById.get(String(row?.sku_id || '').toLowerCase())
      return {
        productId: row.sku_id,
        sku: product?.sku || row.sku_id,
        name: product?.name || 'Sản phẩm trong kho',
        sellableCount: Number.isSafeInteger(row.sellable_count) ? row.sellable_count : 0,
        reservedCount: Number.isSafeInteger(row.reserved_count) ? row.reserved_count : 0,
        accountingStock: Number.isSafeInteger(row.accounting_stock)
          ? row.accounting_stock
          : (row.sellable_count || 0) + (row.reserved_count || 0),
      }
    })

  return { fetchedAt: stockRes?.fetched_at || null, items }
}

export function classifyReceivingError(error) {
  if (error?.message === 'AUTHENTICATION_REQUIRED') {
    return { state: 'auth-required', message: 'Phiên đăng nhập không hợp lệ hoặc đã hết hạn.' }
  }
  if (error?.message === 'INVALID_RECEIPT_ITEM_ID') {
    return { state: 'validation', message: 'Mã dòng phiếu nhập hàng chưa đúng định dạng.' }
  }
  if (error?.message === 'EMPTY_DEVICES_BATCH') {
    return { state: 'validation', message: 'Danh sách thiết bị nhập kho đang trống.' }
  }
  const status = error?.response?.status
  const code = error?.response?.data?.code
  if (status === 401) {
    return { state: 'auth-required', message: 'Phiên đăng nhập không hợp lệ hoặc đã hết hạn.' }
  }
  if (status === 403) {
    return {
      state: 'forbidden',
      message: 'Tài khoản hiện tại không có quyền nhập kho trong phạm vi cửa hàng này.',
    }
  }
  if (status === 404) {
    return {
      state: 'not-found',
      message: 'Không tìm thấy dòng phiếu nhập hàng tương ứng trong phạm vi được phép.',
    }
  }
  if (status === 409) {
    return {
      state: 'duplicate',
      message:
        code === 'DUPLICATE'
          ? 'Một hoặc nhiều Serial/IMEI trong lô này đã tồn tại trên hệ thống. Toàn bộ lô được hoàn tác để không tạo dữ liệu trùng.'
          : 'Trạng thái phiếu nhập hoặc khóa giao dịch có xung đột. Vui lòng kiểm tra lại.',
    }
  }
  if (status === 400 || status === 422) {
    return {
      state: 'validation',
      message:
        code === 'IDEMPOTENCY_CONFLICT'
          ? 'Khóa phiên gửi giao dịch đang bị dùng lại cho danh sách thiết bị khác. Vui lòng tải lại hoặc kiểm tra danh sách nháp.'
          : 'Dữ liệu nhập kho chưa thỏa mãn điều kiện (kiểm tra phiếu đang mở, số lượng còn lại cho phép nhập, chuẩn Serial/IMEI hoặc khóa phiên gửi).',
    }
  }
  if (error?.code === 'ECONNABORTED') {
    return {
      state: 'uncertain',
      message:
        'Chưa nhận được phản hồi kịp thời từ máy chủ. Danh sách thiết bị và khóa Idempotency-Key được giữ nguyên — nhấn thử lại để đối soát an toàn mà không bị nhập trùng.',
    }
  }
  return {
    state: 'error',
    message:
      'Không thể gửi lô thiết bị lên máy chủ. Danh sách nháp được giữ nguyên; bạn có thể kiểm tra kết nối rồi gửi lại an toàn.',
  }
}
