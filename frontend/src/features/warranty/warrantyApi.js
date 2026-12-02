import { httpClient } from '../../shared/api/httpClient.js'
import { authHeaders } from '../../shared/api/errorClassifier.js'
import { isCanonicalUuid } from '../../shared/utils/uuid.js'

export async function loadWarrantyOverview(
  { accessToken, storeId, query = '', signal },
  client = httpClient,
) {
  const params = { limit: 50 }
  if (isCanonicalUuid(storeId)) params.store_id = storeId.trim()
  if (typeof query === 'string' && query.trim()) params.query = query.trim()

  const { data } = await client.get('/v1/warranties', {
    headers: authHeaders(accessToken),
    params,
    signal,
  })
  return {
    warranties: Array.isArray(data?.warranties) ? data.warranties : [],
    soldDevices: Array.isArray(data?.sold_devices) ? data.sold_devices : [],
    claims: Array.isArray(data?.claims) ? data.claims : [],
    policies: Array.isArray(data?.policies) ? data.policies : [],
  }
}

export async function activateDeviceWarranty({ accessToken, deviceId, signal }, client = httpClient) {
  if (!isCanonicalUuid(deviceId)) throw new Error('INVALID_DEVICE_ID')
  const { data } = await client.post(
    '/v1/warranties/activate',
    { device_id: deviceId.trim() },
    { headers: authHeaders(accessToken), signal },
  )
  return data
}

export function translateWarrantyBlocker(code) {
  switch (code) {
    case 'WARRANTY_POLICY_MISMATCH':
      return 'Thời hạn bảo hành của SKU không khớp chính sách WAR-12.'
    case 'MISSING_CUSTOMER_IDENTITY':
      return 'Thiếu thông tin khách hàng trên đơn hàng'
    case 'INSTALLATION_NOT_COMPLETED':
      return 'Chưa hoàn tất giao hàng & lắp đặt'
    case 'ORDER_NOT_PAID':
      return 'Đơn hàng chưa thanh toán'
    default:
      return code
  }
}
