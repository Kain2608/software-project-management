import { httpClient } from '../../shared/api/httpClient.js'
import { authHeaders } from '../../shared/api/errorClassifier.js'
import { isCanonicalUuid } from '../../shared/utils/uuid.js'

export async function loadSmsOutbox(
  { accessToken, storeId, status = '', signal },
  client = httpClient,
) {
  const params = { limit: 50 }
  if (isCanonicalUuid(storeId)) params.store_id = storeId.trim()
  if (status) params.status = status

  const { data } = await client.get('/v1/notifications/sms', {
    headers: authHeaders(accessToken),
    params,
    signal,
  })
  return {
    smsMode: data?.sms_mode || 'DISABLED',
    providerConfigured: data?.provider_configured === true,
    simulationNotice: data?.simulation_notice || '',
    items: Array.isArray(data?.items) ? data.items : [],
  }
}

export async function requeueSmsNotification({ accessToken, eventId, signal }, client = httpClient) {
  if (!isCanonicalUuid(eventId)) throw new Error('INVALID_EVENT_ID')
  const { data } = await client.post(
    `/v1/notifications/sms/${encodeURIComponent(eventId.trim())}/requeue`,
    {},
    { headers: authHeaders(accessToken), signal },
  )
  return data
}

export function translateSmsEventType(eventType) {
  if (eventType === 'WarrantyActivated') return 'Kích hoạt bảo hành'
  if (eventType === 'DeliveryScheduled') return 'Thông báo lịch giao lắp'
  return eventType || '—'
}
