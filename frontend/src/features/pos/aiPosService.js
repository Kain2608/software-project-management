import { buildCrossSellPayload, isUuid, reconcileSuggestion, validateCrossSellResponse } from './aiPosContract.js'

async function fetchStoreScopedProduct(candidate, storeId, config, client) {
  try {
    const { data } = await client.get(`/v1/products/${encodeURIComponent(candidate.product_id)}`, {
      ...config,
      params: { store_id: storeId },
    })
    return data
  } catch (error) {
    // Graceful compatibility fallback ONLY when single-product endpoint lacked store scope;
    // never bypasses store authorization because /v1/products enforces store-scoped catalog.read.
    if (error?.response?.status !== 403 || !isUuid(storeId)) throw error
    const { data: listData } = await client.get('/v1/products', {
      ...config,
      params: { store_id: storeId, query: candidate.sku, active: true, limit: 20, offset: 0 },
    })
    const items = Array.isArray(listData?.items) ? listData.items : []
    const matched = items.find(
      (entry) =>
        typeof entry?.product_id === 'string' &&
        entry.product_id.toLowerCase() === candidate.product_id.toLowerCase(),
    )
    if (!matched) {
      const notFound = new Error('PRODUCT_NOT_FOUND_IN_STORE_SCOPE')
      notFound.response = { status: 404 }
      throw notFound
    }
    return matched
  }
}

// Injected transport keeps data verification independently testable from Axios/Vite.
export async function fetchVerifiedCrossSell({ accessToken, storeId, warehouseId, cartItems, signal }, client) {
  if (typeof accessToken !== 'string' || !accessToken.trim()) {
    throw new Error('AUTHENTICATION_REQUIRED')
  }
  const payload = buildCrossSellPayload({ storeId, warehouseId, cartItems })
  const config = {
    headers: { Authorization: `Bearer ${accessToken}` },
    signal,
    timeout: 3500,
  }
  const { data } = await client.post('/v1/ai/cross-sell', payload, config)
  const response = validateCrossSellResponse(data)
  const cartProductIds = new Set(
    (cartItems || [])
      .map((item) => String(item?.productId ?? item?.product_id ?? '').toLowerCase())
      .filter(Boolean),
  )
  const cartSkus = new Set(
    (cartItems || [])
      .map((item) => String(item?.sku ?? '').trim().toUpperCase())
      .filter(Boolean),
  )

  const candidates = response.suggestions.slice(0, 10)
  const verified = []
  const seen = new Set()
  for (const candidate of candidates) {
    if (signal?.aborted) throw new Error('REQUEST_ABORTED')
    if (!candidate || typeof candidate.product_id !== 'string' || typeof candidate.sku !== 'string') continue
    if (
      cartProductIds.has(candidate.product_id.toLowerCase()) ||
      cartSkus.has(candidate.sku.trim().toUpperCase())
    ) {
      continue
    }
    try {
      const product = await fetchStoreScopedProduct(candidate, storeId, config, client)
      const { data: stock } = await client.get('/v1/inventory/stock', {
        ...config,
        params: { warehouse_id: warehouseId, sku: candidate.sku, limit: 100, offset: 0 },
      })
      const item = reconcileSuggestion(candidate, product, stock, warehouseId)
      if (item && !seen.has(item.productId.toLowerCase())) {
        seen.add(item.productId.toLowerCase())
        const id = response.recommendation_ids?.[item.productId.toLowerCase()]
        verified.push(isUuid(id) ? { ...item, recommendationId: id } : item)
      }
    } catch (error) {
      if (signal?.aborted) throw error
      // A missing/out-of-scope product must never appear as sellable.
      if (error?.response?.status === 404) continue
      throw error
    }
    if (verified.length >= payload.limit) break
  }
  return { source: response.source, tookMs: response.took_ms, suggestions: verified }
}

export async function sendAiTelemetryEvent({ eventType, recommendationId, skuIds, skuId, storeId, warehouseId, source, accessToken, signal }, client) {
  if (typeof accessToken !== 'string' || !accessToken.trim()) {
    return
  }
  const payload = isUuid(recommendationId) ? {
    event_type: eventType, recommendation_id: recommendationId, store_id: storeId, warehouse_id: warehouseId,
  } : {
    event_type: eventType,
    sku_ids: skuIds,
    sku_id: skuId,
    store_id: storeId,
    warehouse_id: warehouseId,
    source: source || 'AI',
  }
  try {
    const response = await client.post('/v1/ai/events', payload, {
      headers: { Authorization: `Bearer ${accessToken}` },
      signal,
      timeout: 3000,
    })
    return response?.data?.status === 'RECORDED'
  } catch {
    return false
  }
}
