import { useCallback, useEffect, useRef, useState } from 'react'
import { getVerifiedCrossSell, recordAiEvent } from './aiPosApi.js'
import './aiPos.css'
import { classifyCrossSellError, isCrossSellContextReady } from './aiPosContract.js'
import { PlusIcon, SparklesIcon } from '../../shared/components/Icons.jsx'

const vnd = new Intl.NumberFormat('vi-VN', {
  style: 'currency',
  currency: 'VND',
  maximumFractionDigits: 0,
})

function sourceBadgeLabel(source) {
  if (source === 'AI') return 'AI Gateway (Adapter)'
  if (source === 'CACHE') return 'Bộ nhớ đệm (Cache)'
  return 'Luật dự phòng'
}

export default function CrossSellWidget({
  accessToken,
  storeId,
  warehouseId,
  cartItems = [],
  userRole = null,
  onReviewSuggestion,
}) {
  const [state, setState] = useState({ status: 'idle', suggestions: [], message: '' })
  const recommendations = useRef(null)
  const shown = useRef(new Map())
  const cartKey = JSON.stringify(
    Array.isArray(cartItems)
      ? cartItems.map((item) => [item.productId ?? item.product_id, item.sku])
      : [],
  )
  const roleCanUseAi = !userRole || userRole === 'CASHIER' || userRole === 'SALES_STAFF' || userRole === 'SALES' || userRole === 'CUSTOMER_SERVICE'
  const ready = roleCanUseAi && isCrossSellContextReady({ accessToken, storeId, warehouseId, cartItems })

  useEffect(() => {
    if (!roleCanUseAi) {
      setState({
        status: 'unavailable',
        suggestions: [],
        message: 'Gợi ý bán kèm chỉ kích hoạt cho tài khoản Thu ngân / Tư vấn bán hàng.',
      })
      return undefined
    }
    if (!ready) {
      setState({
        status: 'idle',
        suggestions: [],
        message: 'Thêm sản phẩm vào giỏ để hệ thống gợi ý phụ kiện hoặc thiết bị phù hợp còn tồn kho.',
      })
      return undefined
    }
    const controller = new AbortController()
    let disposed = false
    setState({
      status: 'loading',
      suggestions: [],
      message: 'Đang đối chiếu gợi ý bán kèm với giá và tồn kho thực tế…',
    })
    const timer = setTimeout(async () => {
      try {
        const result = await getVerifiedCrossSell({
          accessToken,
          storeId,
          warehouseId,
          cartItems,
          signal: controller.signal,
        })
        if (disposed) return
        setState({
          status: 'success',
          source: result.source,
          suggestions: result.suggestions,
          message: result.suggestions.length
            ? `Đã đối chiếu ${result.suggestions.length} sản phẩm còn tồn kho.`
            : 'Chưa có gợi ý phù hợp còn tồn kho.',
        })
      } catch (error) {
        if (!disposed) {
          setState({
            status: 'error',
            suggestions: [],
            message: classifyCrossSellError(error),
          })
        }
      }
    }, 350)
    return () => {
      disposed = true
      clearTimeout(timer)
      controller.abort()
    }
  }, [ready, roleCanUseAi, accessToken, storeId, warehouseId, cartKey])

  const markShown = useCallback((recommendationId) => {
    if (shown.current.has(recommendationId)) return shown.current.get(recommendationId)
    const result = recordAiEvent({ eventType: 'SHOWN', recommendationId, storeId, warehouseId, accessToken })
      .then((recorded) => {
        if (!recorded) shown.current.delete(recommendationId)
        return recorded
      })
    shown.current.set(recommendationId, result)
    return result
  }, [accessToken, storeId, warehouseId])

  useEffect(() => {
    const ids = new Set(state.suggestions.map((item) => item.recommendationId))
    for (const id of shown.current.keys()) {
      if (!ids.has(id)) shown.current.delete(id)
    }
    if (!recommendations.current || typeof IntersectionObserver !== 'function') return undefined
    const observer = new IntersectionObserver((entries) => {
      for (const entry of entries) {
        if (entry.isIntersecting && entry.intersectionRatio >= 0.5 && document.visibilityState === 'visible') {
          void markShown(entry.target.dataset.recommendation)
        }
      }
    }, { threshold: 0.5 })
    recommendations.current.querySelectorAll('[data-recommendation]').forEach((element) => observer.observe(element))
    return () => observer.disconnect()
  }, [state, markShown])

  // Authoritative empty result must not occupy POS screen space.
  if (state.status === 'success' && state.suggestions.length === 0) return null
  if (!roleCanUseAi) return null

  return (
    <section className="cross-sell" aria-label="Gợi ý bán kèm">
      <div className="cross-sell__heading">
        <div className="cross-sell__title">
          <SparklesIcon size={17} />
          <div>
            <h3>Gợi ý bán kèm</h3>
            <p>Chỉ hiển thị sản phẩm còn tồn khả dụng và đã đối chiếu giá niêm yết.</p>
          </div>
        </div>
        {state.source ? (
          <span className="cross-sell__tag">{sourceBadgeLabel(state.source)}</span>
        ) : (
          <span className="cross-sell__tag cross-sell__tag--muted">Tư vấn tại quầy</span>
        )}
      </div>

      {state.status === 'loading' && (
        <div className="cross-sell__skeletons" aria-hidden="true">
          <div className="sasms-skeleton" style={{ height: 64 }} />
          <div className="sasms-skeleton" style={{ height: 64 }} />
        </div>
      )}

      {state.status !== 'loading' && state.suggestions.length === 0 && (
        <p role="status" aria-live="polite" className="cross-sell__status">
          {state.message}
        </p>
      )}

      {state.status === 'success' && state.suggestions.length > 0 && (
        <ul className="cross-sell__list" ref={recommendations}>
          {state.suggestions.map((item) => (
            <li className="cross-sell__item" key={item.productId} data-recommendation={item.recommendationId}>
              <div className="cross-sell__item-body">
                <strong>{item.name}</strong>
                <small>{item.sku}{item.reason ? ` · ${item.reason}` : ''}</small>
                <div className="cross-sell__item-meta">
                  <span className="cross-sell__price tabular-nums">{vnd.format(item.listPrice)}</span>
                  <span className="cross-sell__stock">Còn {item.availableQuantity} chiếc</span>
                  <span
                    className={`cross-sell__match-pill${
                      item.matchType === 'IN_STOCK_ONLY' ? ' cross-sell__match-pill--stock' : ''
                    }`}
                  >
                    {item.matchType === 'IN_STOCK_ONLY' ? 'Sản phẩm còn hàng' : 'Phụ kiện phù hợp'}
                  </span>
                </div>
              </div>
              <button
                type="button"
                disabled={typeof onReviewSuggestion !== 'function'}
                title="Thêm gợi ý đã đối chiếu vào giỏ hàng"
                onClick={() => {
                  const added = onReviewSuggestion?.({ ...item, requiresServerValidation: true })
                  if (added && item.recommendationId) {
                    void shown.current.get(item.recommendationId)?.then((recorded) => {
                      if (recorded) return recordAiEvent({
                        eventType: 'ACCEPTED', recommendationId: item.recommendationId, storeId, warehouseId, accessToken,
                      })
                    })
                  }
                }}
              >
                <PlusIcon size={14} />
                <span>Thêm</span>
              </button>
            </li>
          ))}
        </ul>
      )}
    </section>
  )
}
