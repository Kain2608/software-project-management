import { httpClient } from '../../shared/api/httpClient.js'
import { authHeaders } from '../../shared/api/errorClassifier.js'
import { isCanonicalUuid } from '../../shared/utils/uuid.js'

export async function loadPendingDeliveryOrders({ accessToken, storeId, signal }, client = httpClient) {
  const params = { limit: 50, offset: 0 }
  if (isCanonicalUuid(storeId)) params.store_id = storeId.trim()
  const { data } = await client.get('/v1/logistics/pending-orders', {
    headers: authHeaders(accessToken),
    params,
    signal,
  })
  return Array.isArray(data?.items) ? data.items : []
}

export async function loadTechnicians({ accessToken, storeId, signal }, client = httpClient) {
  const params = {}
  if (isCanonicalUuid(storeId)) params.store_id = storeId.trim()
  const { data } = await client.get('/v1/logistics/technicians', {
    headers: authHeaders(accessToken),
    params,
    signal,
  })
  return Array.isArray(data?.items) ? data.items : []
}

export async function listDeliveries(
  { accessToken, storeId, status = '', signal },
  client = httpClient,
) {
  const params = { limit: 50, offset: 0 }
  if (isCanonicalUuid(storeId)) params.store_id = storeId.trim()
  if (status) params.status = status
  const { data } = await client.get('/v1/logistics/deliveries', {
    headers: authHeaders(accessToken),
    params,
    signal,
  })
  return Array.isArray(data?.items) ? data.items : []
}

export async function loadDeliveryDetail({ accessToken, deliveryId, signal }, client = httpClient) {
  if (!isCanonicalUuid(deliveryId)) throw new Error('INVALID_DELIVERY_ID')
  const { data } = await client.get(
    `/v1/logistics/deliveries/${encodeURIComponent(deliveryId.trim())}/detail`,
    { headers: authHeaders(accessToken), signal },
  )
  return data
}

export async function scheduleDelivery(
  { accessToken, orderId, technicianId, scheduledStart, scheduledEnd, address, signal },
  client = httpClient,
) {
  const { data } = await client.post(
    '/v1/logistics/deliveries',
    {
      order_id: orderId,
      technician_id: technicianId,
      scheduled_start: scheduledStart,
      scheduled_end: scheduledEnd,
      address,
    },
    { headers: authHeaders(accessToken), signal },
  )
  return data
}

export async function recordDeliveryResult(
  { accessToken, deliveryId, result, evidenceReference, signal },
  client = httpClient,
) {
  const { data } = await client.post(
    `/v1/logistics/deliveries/${encodeURIComponent(deliveryId)}/result`,
    {
      result,
      evidence_reference: evidenceReference,
    },
    { headers: authHeaders(accessToken), signal },
  )
  return data
}
