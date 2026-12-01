import { httpClient } from '../../shared/api/httpClient.js'
import { authHeaders } from '../../shared/api/errorClassifier.js'
import { isCanonicalUuid } from '../../shared/utils/uuid.js'

export async function listOrders(
  { accessToken, storeId, channel = '', status = '', query = '', limit = 30, offset = 0, signal },
  client = httpClient,
) {
  const params = { limit, offset }
  if (isCanonicalUuid(storeId)) params.store_id = storeId.trim()
  if (channel) params.channel = channel
  if (status) params.status = status
  if (typeof query === 'string' && query.trim()) params.query = query.trim()

  const { data } = await client.get('/v1/orders', {
    headers: authHeaders(accessToken),
    params,
    signal,
  })
  return {
    items: Array.isArray(data?.items) ? data.items : [],
    count: Number(data?.count) || 0,
    totalCount: Number(data?.total_count) || 0,
  }
}

export async function loadOrderDetail({ accessToken, orderId, signal }, client = httpClient) {
  if (!isCanonicalUuid(orderId)) throw new Error('INVALID_ORDER_ID')
  const { data } = await client.get(`/v1/orders/${encodeURIComponent(orderId.trim())}`, {
    headers: authHeaders(accessToken),
    signal,
  })
  return data
}

export async function cancelOrderAction({ accessToken, orderId, signal }, client = httpClient) {
  if (!isCanonicalUuid(orderId)) throw new Error('INVALID_ORDER_ID')
  const { data } = await client.post(
    `/v1/orders/${encodeURIComponent(orderId.trim())}/cancel`,
    {},
    { headers: authHeaders(accessToken), signal },
  )
  return data
}

export async function expireOrderAction({ accessToken, orderId, signal }, client = httpClient) {
  if (!isCanonicalUuid(orderId)) throw new Error('INVALID_ORDER_ID')
  const { data } = await client.post(
    `/v1/orders/${encodeURIComponent(orderId.trim())}/expire`,
    {},
    { headers: authHeaders(accessToken), signal },
  )
  return data
}
