import { httpClient } from '../../shared/api/httpClient.js'

export async function getPosStatus() {
  const response = await httpClient.get('/pos/status')
  return response.data
}

export async function getReceipt(orderId, accessToken, signal, client = httpClient) {
  if (typeof accessToken !== 'string' || accessToken.trim().length === 0) {
    throw new Error('AUTHENTICATION_REQUIRED')
  }
  const response = await client.get(`/v1/pos/orders/${encodeURIComponent(orderId)}/receipt`, {
    headers: { Authorization: `Bearer ${accessToken}` },
    signal,
  })
  return response.data
}

export async function createDraftOrder(
  { storeId, warehouseId, customerId, items, idempotencyKey },
  accessToken,
  signal,
  client = httpClient,
) {
  if (typeof accessToken !== 'string' || accessToken.trim().length === 0) {
    throw new Error('AUTHENTICATION_REQUIRED')
  }
  const headers = { Authorization: `Bearer ${accessToken}` }
  if (idempotencyKey) {
    headers['Idempotency-Key'] = idempotencyKey
  }
  const payload = {
    store_id: storeId,
    warehouse_id: warehouseId,
    customer_id: customerId || null,
    items: (items || []).map((i) => ({
      product_id: i.productId || i.product_id,
      quantity: i.quantity,
    })),
  }
  const response = await client.post('/v1/pos/orders', payload, { headers, signal })
  return response.data
}

export async function selectDevice(
  { orderId, orderItemId, storeId, serial },
  accessToken,
  signal,
  client = httpClient,
) {
  if (typeof accessToken !== 'string' || accessToken.trim().length === 0) {
    throw new Error('AUTHENTICATION_REQUIRED')
  }
  const headers = { Authorization: `Bearer ${accessToken}` }
  const payload = { store_id: storeId, serial }
  const response = await client.post(
    `/v1/pos/orders/${encodeURIComponent(orderId)}/items/${encodeURIComponent(orderItemId)}/devices`,
    payload,
    { headers, signal },
  )
  return response.data
}

export async function releaseDevice(
  { orderId, deviceId },
  accessToken,
  signal,
  client = httpClient,
) {
  if (typeof accessToken !== 'string' || accessToken.trim().length === 0) {
    throw new Error('AUTHENTICATION_REQUIRED')
  }
  const headers = { Authorization: `Bearer ${accessToken}` }
  const response = await client.delete(
    `/v1/pos/orders/${encodeURIComponent(orderId)}/devices/${encodeURIComponent(deviceId)}`,
    { headers, signal },
  )
  return response.data
}

export async function reserveOrder(orderId, accessToken, signal, client = httpClient) {
  if (typeof accessToken !== 'string' || accessToken.trim().length === 0) {
    throw new Error('AUTHENTICATION_REQUIRED')
  }
  const headers = { Authorization: `Bearer ${accessToken}` }
  const response = await client.post(`/v1/pos/orders/${encodeURIComponent(orderId)}/reserve`, {}, { headers, signal })
  return response.data
}

export async function completeCashPayment({ orderId, amount }, accessToken, signal, client = httpClient) {
  if (typeof accessToken !== 'string' || accessToken.trim().length === 0) {
    throw new Error('AUTHENTICATION_REQUIRED')
  }
  const headers = { Authorization: `Bearer ${accessToken}` }
  const payload = amount ? { amount } : {}
  const response = await client.post(`/v1/pos/orders/${encodeURIComponent(orderId)}/payments/cash`, payload, { headers, signal })
  return response.data
}

export function classifyPosError(error) {
  const status = error?.response?.status
  if (status === 401) return { state: 'auth-required', message: 'Phiên xác thực không hợp lệ hoặc đã hết hạn.' }
  if (status === 403) return { state: 'forbidden', message: 'Tài khoản không có quyền xem hóa đơn này.' }
  if (status === 404) return { state: 'empty', message: 'Không tìm thấy hóa đơn trong phạm vi được phép.' }
  if (status === 409) return { state: 'conflict', message: 'Đơn hàng chưa ở trạng thái PAID nên chưa thể in hóa đơn.' }
  if (status === 400) return { state: 'error', message: 'Mã đơn hàng không hợp lệ.' }
  return { state: 'error', message: 'Không thể tải hóa đơn. Vui lòng thử lại sau.' }
}

/**
 * Classifies checkout step errors into safe, step-accurate Vietnamese business messages
 * without leaking SQL, stack traces, or unrelated receipt wording.
 */
export function classifyCheckoutError(error, step = 'draft') {
  if (error?.message === 'AUTHENTICATION_REQUIRED') {
    return { state: 'auth-required', message: 'Phiên đăng nhập đã hết hạn. Vui lòng đăng nhập lại.' }
  }

  const status = error?.response?.status
  const code = error?.response?.data?.code
  const rawMessage = typeof error?.response?.data?.message === 'string'
    ? error.response.data.message.toLowerCase()
    : ''

  if (status === 401) {
    return { state: 'auth-required', message: 'Phiên đăng nhập đã hết hạn hoặc không hợp lệ. Vui lòng đăng nhập lại.' }
  }
  if (status === 403) {
    if (step === 'receipt') {
      return { state: 'forbidden', message: 'Tài khoản không có quyền xem hóa đơn của cửa hàng này.' }
    }
    return { state: 'forbidden', message: 'Tài khoản hiện tại không có quyền bán hàng (thu ngân) tại cửa hàng này.' }
  }
  if (status === 404) {
    if (step === 'device_selection') {
      return { state: 'empty', message: 'Không tìm thấy thiết bị có Serial/IMEI này trong kho bán hàng hiện tại.' }
    }
    if (step === 'draft') {
      return { state: 'empty', message: 'Không tìm thấy sản phẩm hợp lệ trong danh mục cửa hàng.' }
    }
    if (step === 'receipt') {
      return { state: 'empty', message: 'Không tìm thấy hóa đơn trong phạm vi cửa hàng.' }
    }
    return { state: 'empty', message: 'Không tìm thấy đơn hàng trong phạm vi được phép.' }
  }
  if (status === 409) {
    if (code === 'DEVICE_LOCKED') {
      return { state: 'conflict', message: 'Thiết bị này đang được giữ bởi một đơn hàng khác. Vui lòng chọn Serial khác.' }
    }
    if (code === 'DUPLICATE') {
      return { state: 'conflict', message: 'Thiết bị hoặc mã giao dịch đã được ghi nhận trước đó.' }
    }
    if (step === 'payment') {
      return { state: 'conflict', message: 'Đơn hàng chưa ở trạng thái giữ hàng hoặc đã được thanh toán trước đó.' }
    }
    if (step === 'receipt') {
      return { state: 'conflict', message: 'Đơn hàng chưa ở trạng thái đã thanh toán nên chưa có biên nhận.' }
    }
    return { state: 'conflict', message: 'Trạng thái đơn hàng hoặc thiết bị vừa thay đổi. Vui lòng kiểm tra lại.' }
  }
  if (status === 422) {
    if (step === 'device_selection') {
      if (rawMessage.includes('expired')) {
        return { state: 'error', message: 'Đơn nháp đã hết thời gian giữ. Vui lòng đóng và tạo lại đơn hàng mới.' }
      }
      if (rawMessage.includes('product')) {
        return { state: 'error', message: 'Serial/IMEI vừa nhập không khớp với sản phẩm của dòng hàng này.' }
      }
      return { state: 'error', message: 'Thiết bị này hiện không ở trạng thái khả dụng để bán tại kho.' }
    }
    if (step === 'reserving') {
      if (rawMessage.includes('device count')) {
        return { state: 'error', message: 'Chưa gán đủ số lượng Serial/IMEI cho tất cả sản phẩm trong đơn.' }
      }
      if (rawMessage.includes('expired')) {
        return { state: 'error', message: 'Thời gian giữ đơn nháp đã hết hạn. Vui lòng tạo lại đơn mới.' }
      }
      return { state: 'error', message: 'Không thể giữ hàng với danh sách thiết bị hiện tại.' }
    }
    if (step === 'payment') {
      if (rawMessage.includes('expired')) {
        return { state: 'error', message: 'Đã hết thời gian giữ hàng trước khi thanh toán. Vui lòng tạo lại đơn hàng mới.' }
      }
      if (rawMessage.includes('amount')) {
        return { state: 'error', message: 'Số tiền thu không khớp với tổng tiền chính thức của đơn hàng.' }
      }
      return { state: 'error', message: 'Dữ liệu thanh toán tiền mặt không hợp lệ.' }
    }
    return { state: 'error', message: 'Dữ liệu giao dịch chưa đáp ứng điều kiện nghiệp vụ.' }
  }
  if (status === 400) {
    return { state: 'error', message: 'Dữ liệu gửi lên chưa đúng định dạng yêu cầu. Vui lòng kiểm tra lại.' }
  }
  if (status === 503) {
    return { state: 'error', message: 'Dịch vụ xử lý đơn hàng tạm thời gián đoạn. Vui lòng thử lại sau ít phút.' }
  }
  return { state: 'error', message: 'Không thể hoàn tất thao tác bán hàng lúc này. Vui lòng thử lại.' }
}
