import { httpClient } from '../../shared/api/httpClient.js'
import { authHeaders } from '../../shared/api/errorClassifier.js'
import { isCanonicalUuid } from '../../shared/utils/uuid.js'

export async function loadOnlineCustomers(
  { accessToken, storeId, query = '', signal },
  client = httpClient,
) {
  const params = { limit: 30 }
  if (isCanonicalUuid(storeId)) params.store_id = storeId.trim()
  if (typeof query === 'string' && query.trim()) params.query = query.trim()

  const { data } = await client.get('/v1/customers', {
    headers: authHeaders(accessToken),
    params,
    signal,
  })
  return Array.isArray(data?.items) ? data.items : []
}

export async function createAssistedOnlineOrder(
  { accessToken, storeId, warehouseId, customerId, idempotencyKey, items, signal },
  client = httpClient,
) {
  const { data } = await client.post(
    '/v1/online/assisted-orders',
    {
      store_id: storeId,
      warehouse_id: warehouseId,
      customer_id: customerId,
      idempotency_key: idempotencyKey,
      items: items.map((item) => ({
        product_id: item.productId,
        quantity: item.quantity,
      })),
    },
    {
      headers: authHeaders(accessToken, {
        'Idempotency-Key': idempotencyKey,
      }),
      signal,
    },
  )
  return data
}

export async function initiateOnlineSandboxPayment(
  { accessToken, orderId, method, signal },
  client = httpClient,
) {
  const { data } = await client.post(
    `/v1/online/assisted-orders/${encodeURIComponent(orderId)}/payments/sandbox/initiate`,
    { method },
    {
      headers: authHeaders(accessToken),
      signal,
    },
  )
  return data
}

export async function submitOnlineSandboxCallback(
  { accessToken, orderId, paymentId, outcome, providerReference = null, expectedAmount = null, signal },
  client = httpClient,
) {
  const body = { outcome }
  if (providerReference) body.provider_reference = providerReference
  if (expectedAmount !== null && expectedAmount !== undefined) body.expected_amount = expectedAmount

  const { data } = await client.post(
    `/v1/online/assisted-orders/${encodeURIComponent(orderId)}/payments/${encodeURIComponent(paymentId)}/sandbox/callback`,
    body,
    {
      headers: authHeaders(accessToken),
      signal,
    },
  )
  return data
}

export async function cancelAssistedOnlineOrder(
  { accessToken, orderId, signal },
  client = httpClient,
) {
  const { data } = await client.post(
    `/v1/orders/${encodeURIComponent(orderId)}/cancel`,
    {},
    {
      headers: authHeaders(accessToken),
      signal,
    },
  )
  return data
}
