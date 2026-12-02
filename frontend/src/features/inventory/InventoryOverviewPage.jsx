import { useCallback, useEffect, useMemo, useRef, useState } from 'react'
import {
  classifyInventoryError,
  loadProductSpecSummary,
  loadStoreInventoryOverview,
} from './inventoryOverviewApi.js'
import { ProductCategoryArtwork } from '../../shared/components/ProductArtwork.jsx'
import SpecSummaryContent from '../../shared/components/SpecSummaryContent.jsx'
import { formatSpecificationLabel, formatSpecificationValue } from '../../shared/utils/specLabels.js'
import {
  AlertCircleIcon,
  CloseIcon,
  QrScanIcon,
  RefreshIcon,
  SearchIcon,
  ShieldCheckIcon,
  SparklesIcon,
} from '../../shared/components/Icons.jsx'
import './inventoryOverview.css'

const vnd = new Intl.NumberFormat('vi-VN', {
  style: 'currency',
  currency: 'VND',
  maximumFractionDigits: 0,
})

function stockStatusInfo(item) {
  if (!item.active) return { label: 'Ngừng kinh doanh', tone: 'neutral' }
  if (item.sellableCount <= 0 && item.reservedCount > 0) return { label: 'Đang giữ hết', tone: 'warn' }
  if (item.sellableCount <= 0) return { label: 'Hết hàng', tone: 'danger' }
  if (item.sellableCount <= 2) return { label: 'Sắp hết hàng', tone: 'warn' }
  return { label: 'Sẵn bán', tone: 'success' }
}

export default function InventoryOverviewPage({
  accessToken,
  storeId,
  warehouseId,
  userRole = null,
  onOpenQrLookup = null,
}) {
  const [query, setQuery] = useState('')
  const [statusFilter, setStatusFilter] = useState('all')
  const [state, setState] = useState('idle') // 'idle' | 'loading' | 'success' | 'forbidden' | 'error' | 'auth-required'
  const [message, setMessage] = useState('')
  const [items, setItems] = useState([])
  const [fetchedAt, setFetchedAt] = useState(null)
  const [selectedProduct, setSelectedProduct] = useState(null)
  const [specSummary, setSpecSummary] = useState({ status: 'idle', data: null, message: '' })

  const activeRequest = useRef(null)
  const specRequest = useRef(null)
  const ready = Boolean(accessToken && storeId && warehouseId)
  const canUseAi = !userRole || userRole === 'CASHIER' || userRole === 'SALES_STAFF' || userRole === 'SALES' || userRole === 'CUSTOMER_SERVICE'

  const fetchOverview = useCallback(
    async (searchText = '') => {
      if (!ready) {
        setState('auth-required')
        setItems([])
        setMessage('Cần phiên đăng nhập và phạm vi kho hợp lệ để xem tồn kho.')
        return
      }
      activeRequest.current?.abort()
      const controller = new AbortController()
      activeRequest.current = controller
      setState('loading')
      setMessage('')

      try {
        const res = await loadStoreInventoryOverview({
          accessToken,
          storeId,
          warehouseId,
          query: searchText,
          signal: controller.signal,
        })
        if (controller.signal.aborted) return
        setItems(res.items)
        setFetchedAt(res.fetchedAt)
        setState('success')
      } catch (error) {
        if (controller.signal.aborted) return
        const classified = classifyInventoryError(error)
        if (classified.state === 'forbidden' || classified.state === 'auth-required') {
          setItems([])
        }
        setState(classified.state)
        setMessage(classified.message)
      }
    },
    [accessToken, storeId, warehouseId, ready],
  )

  useEffect(() => {
    setSelectedProduct(null)
    setSpecSummary({ status: 'idle', data: null, message: '' })
    void fetchOverview('')
    return () => {
      activeRequest.current?.abort()
      specRequest.current?.abort()
    }
  }, [fetchOverview])

  useEffect(() => {
    if (!selectedProduct) return undefined
    const onKeyDown = (event) => {
      if (event.key === 'Escape') setSelectedProduct(null)
    }
    window.addEventListener('keydown', onKeyDown)
    return () => window.removeEventListener('keydown', onKeyDown)
  }, [selectedProduct])

  const filteredItems = useMemo(() => {
    if (statusFilter === 'sellable') return items.filter((i) => i.sellableCount > 0)
    if (statusFilter === 'reserved') return items.filter((i) => i.reservedCount > 0)
    if (statusFilter === 'empty') return items.filter((i) => i.sellableCount <= 0)
    return items
  }, [items, statusFilter])

  const totals = useMemo(() => {
    return items.reduce(
      (acc, item) => ({
        skuCount: acc.skuCount + 1,
        sellable: acc.sellable + item.sellableCount,
        reserved: acc.reserved + item.reservedCount,
        accounting: acc.accounting + item.accountingStock,
      }),
      { skuCount: 0, sellable: 0, reserved: 0, accounting: 0 },
    )
  }, [items])

  async function requestAiSpecSummary(product) {
    if (!canUseAi || !product) return
    specRequest.current?.abort()
    const controller = new AbortController()
    specRequest.current = controller
    setSpecSummary({ status: 'loading', data: null, message: 'Đang tổng hợp thông số nổi bật…' })
    try {
      const data = await loadProductSpecSummary({
        accessToken,
        storeId,
        productId: product.productId,
        signal: controller.signal,
      })
      if (!controller.signal.aborted) {
        setSpecSummary({ status: 'success', data, message: '' })
      }
    } catch {
      if (!controller.signal.aborted) {
        setSpecSummary({
          status: 'error',
          data: null,
          message: 'Không thể tải bản tóm tắt; vui lòng xem bảng thông số gốc bên dưới.',
        })
      }
    }
  }

  function openDetail(product) {
    specRequest.current?.abort()
    setSelectedProduct(product)
    setSpecSummary({ status: 'idle', data: null, message: '' })
  }

  function handleSearch(e) {
    e.preventDefault()
    void fetchOverview(query)
  }

  function clearFilters() {
    setQuery('')
    setStatusFilter('all')
    void fetchOverview('')
  }

  const specEntries = selectedProduct
    ? Object.entries(specSummary.data?.specifications ?? selectedProduct.specifications ?? {}).filter(
        ([, val]) => val !== null && val !== undefined && String(val).trim() !== '',
      )
    : []

  return (
    <section className="inventory-page" aria-labelledby="inventory-title">
      <div className="inventory-page__toolbar">
        <div>
          <h2 id="inventory-title">Tổng quan danh mục &amp; tồn kho tại kho cửa hàng</h2>
          <p className="inventory-page__timestamp">
            {fetchedAt
              ? `Số liệu cập nhật lúc ${new Date(fetchedAt).toLocaleString('vi-VN', { timeZone: 'Asia/Ho_Chi_Minh' })}`
              : 'Dữ liệu đồng bộ trực tiếp từ hệ thống quản lý kho'}
          </p>
        </div>
        <div className="inventory-page__actions">
          {typeof onOpenQrLookup === 'function' && (
            <button type="button" className="inv-btn inv-btn--secondary" onClick={onOpenQrLookup}>
              <QrScanIcon size={15} />
              <span>Quét QR thiết bị</span>
            </button>
          )}
          <button
            type="button"
            className="inv-btn inv-btn--primary"
            onClick={() => fetchOverview(query)}
            disabled={!ready || state === 'loading'}
          >
            <RefreshIcon size={15} />
            <span>Làm mới</span>
          </button>
        </div>
      </div>

      {state === 'forbidden' || state === 'auth-required' ? (
        <div className="sasms-banner sasms-banner--danger" role="alert">
          <AlertCircleIcon size={18} />
          <span>{message}</span>
        </div>
      ) : (
        <>
          <div className="inventory-kpis">
            <article className="inv-kpi">
              <small>Số mã sản phẩm (SKU)</small>
              <strong className="tabular-nums">{state === 'loading' ? '—' : totals.skuCount}</strong>
            </article>
            <article className="inv-kpi inv-kpi--accent">
              <small>Khả dụng để bán</small>
              <strong className="tabular-nums">{state === 'loading' ? '—' : totals.sellable}</strong>
            </article>
            <article className="inv-kpi">
              <small>Đang giữ cho đơn</small>
              <strong className="tabular-nums">{state === 'loading' ? '—' : totals.reserved}</strong>
            </article>
            <article className="inv-kpi">
              <small>Tổng tồn sổ (Khả dụng + Giữ)</small>
              <strong className="tabular-nums">{state === 'loading' ? '—' : totals.accounting}</strong>
            </article>
          </div>

          <div className="inventory-filters">
            <form onSubmit={handleSearch} className="inventory-search-form" role="search">
              <div className="inventory-search-input">
                <SearchIcon size={17} />
                <input
                  value={query}
                  onChange={(e) => setQuery(e.target.value)}
                  placeholder="Tìm theo tên sản phẩm hoặc mã hàng…"
                  aria-label="Lọc theo tên hoặc mã hàng"
                />
              </div>
              <button type="submit" className="inv-btn inv-btn--secondary" disabled={state === 'loading'}>
                Tìm kiếm
              </button>
            </form>

            <div className="inventory-filter-pills" role="group" aria-label="Trạng thái tồn kho">
              {[
                { id: 'all', label: 'Tất cả' },
                { id: 'sellable', label: 'Còn bán' },
                { id: 'reserved', label: 'Đang giữ' },
                { id: 'empty', label: 'Hết hàng' },
              ].map((pill) => (
                <button
                  key={pill.id}
                  type="button"
                  className={`pos-filter-pill${statusFilter === pill.id ? ' pos-filter-pill--active' : ''}`}
                  onClick={() => setStatusFilter(pill.id)}
                >
                  {pill.label}
                </button>
              ))}
            </div>
          </div>

          {state === 'error' && (
            <div className="sasms-banner sasms-banner--danger" role="alert">
              <AlertCircleIcon size={17} />
              <div style={{ display: 'flex', alignItems: 'center', gap: 12, flexWrap: 'wrap' }}>
                <span>{message}</span>
                <button type="button" className="inv-btn inv-btn--secondary" onClick={() => fetchOverview(query)}>
                  Thử lại
                </button>
              </div>
            </div>
          )}

          {state === 'loading' ? (
            <div className="inventory-skeletons" aria-label="Đang tải danh sách tồn kho">
              {[1, 2, 3, 4].map((row) => (
                <div key={row} className="sasms-skeleton" style={{ height: 54 }} />
              ))}
            </div>
          ) : filteredItems.length === 0 ? (
            <div className="inventory-empty">
              <strong>Không tìm thấy sản phẩm phù hợp với bộ lọc</strong>
              <span>Thử xóa từ khóa hoặc chuyển bộ lọc trạng thái về “Tất cả”.</span>
              {(query || statusFilter !== 'all') && (
                <button type="button" className="inv-btn inv-btn--secondary" onClick={clearFilters}>
                  Xóa bộ lọc
                </button>
              )}
            </div>
          ) : (
            <>
              <div className="inventory-table-wrap">
                <table className="inventory-table">
                  <thead>
                    <tr>
                      <th>Sản phẩm</th>
                      <th>Mã SKU</th>
                      <th className="num">Giá niêm yết</th>
                      <th className="num">Khả dụng</th>
                      <th className="num">Đang giữ</th>
                      <th className="num">Tồn sổ</th>
                      <th>Trạng thái</th>
                      <th className="num">Thông số</th>
                    </tr>
                  </thead>
                  <tbody>
                    {filteredItems.map((item) => {
                      const badge = stockStatusInfo(item)
                      return (
                        <tr key={item.productId}>
                          <td>
                            <div className="inv-product-cell">
                              <ProductCategoryArtwork sku={item.sku} name={item.name} size={32} />
                              <div>
                                <strong>{item.name}</strong>
                                <small>Bảo hành {item.warrantyMonths} tháng</small>
                              </div>
                            </div>
                          </td>
                          <td>
                            <code className="inv-sku">{item.sku}</code>
                          </td>
                          <td className="num tabular-nums">{vnd.format(item.price)}</td>
                          <td className="num tabular-nums">
                            <strong>{item.sellableCount}</strong>
                          </td>
                          <td className="num tabular-nums">{item.reservedCount}</td>
                          <td className="num tabular-nums">{item.accountingStock}</td>
                          <td>
                            <span className={`sasms-badge sasms-badge--${badge.tone}`}>{badge.label}</span>
                          </td>
                          <td className="num">
                            <button
                              type="button"
                              className="inv-detail-btn"
                              onClick={() => openDetail(item)}
                            >
                              Xem thông số
                            </button>
                          </td>
                        </tr>
                      )
                    })}
                  </tbody>
                </table>
              </div>

              {/* Mobile responsive cards (no horizontal scroll needed) */}
              <ul className="inventory-mobile-cards" aria-label="Danh sách tồn kho">
                {filteredItems.map((item) => {
                  const badge = stockStatusInfo(item)
                  return (
                    <li key={item.productId} className="inv-mobile-card">
                      <div className="inv-mobile-card__top">
                        <div>
                          <code className="inv-sku">{item.sku}</code>
                          <strong>{item.name}</strong>
                        </div>
                        <span className={`sasms-badge sasms-badge--${badge.tone}`}>{badge.label}</span>
                      </div>
                      <div className="inv-mobile-card__metrics">
                        <div><small>Khả dụng</small><strong className="tabular-nums">{item.sellableCount}</strong></div>
                        <div><small>Đang giữ</small><strong className="tabular-nums">{item.reservedCount}</strong></div>
                        <div><small>Tồn sổ</small><strong className="tabular-nums">{item.accountingStock}</strong></div>
                      </div>
                      <div className="inv-mobile-card__foot">
                        <strong className="tabular-nums">{vnd.format(item.price)}</strong>
                        <button type="button" className="inv-detail-btn" onClick={() => openDetail(item)}>
                          Xem thông số
                        </button>
                      </div>
                    </li>
                  )
                })}
              </ul>
            </>
          )}
        </>
      )}

      {selectedProduct && (
        <div
          className="inv-drawer-backdrop"
          role="dialog"
          aria-modal="true"
          aria-labelledby="inv-detail-title"
          onClick={(e) => {
            if (e.target === e.currentTarget) setSelectedProduct(null)
          }}
        >
          <div className="inv-drawer">
            <header className="inv-drawer__header">
              <div>
                <code className="inv-sku">{selectedProduct.sku}</code>
                <h3 id="inv-detail-title">{selectedProduct.name}</h3>
              </div>
              <button
                type="button"
                className="pos-checkout-dialog__close"
                onClick={() => setSelectedProduct(null)}
                aria-label="Đóng chi tiết sản phẩm"
              >
                <CloseIcon size={18} />
              </button>
            </header>

            <div className="inv-drawer__body">
              <div className="inv-drawer__summary">
                <div><small>Giá niêm yết</small><strong className="tabular-nums">{vnd.format(selectedProduct.price)}</strong></div>
                <div><small>Khả dụng tại kho</small><strong className="tabular-nums">{selectedProduct.sellableCount}</strong></div>
                <div><small>Bảo hành tiêu chuẩn</small><strong><ShieldCheckIcon size={13} /> {selectedProduct.warrantyMonths} tháng</strong></div>
              </div>

              {canUseAi && (
                <div className="inv-ai-summary">
                  <div className="inv-ai-summary__head">
                    <strong><SparklesIcon size={15} /> Tóm tắt thông số kỹ thuật</strong>
                    <button
                      type="button"
                      className="inv-btn inv-btn--secondary"
                      onClick={() => requestAiSpecSummary(selectedProduct)}
                      disabled={specSummary.status === 'loading'}
                    >
                      {specSummary.status === 'loading' ? 'Đang tóm tắt…' : 'Tạo tóm tắt'}
                    </button>
                  </div>
                  {specSummary.status === 'success' && specSummary.data && (
                    <div className="inv-ai-summary__result">
                      <SpecSummaryContent data={specSummary.data} />
                    </div>
                  )}
                  {specSummary.status === 'error' && (
                    <p className="inv-ai-summary__err">{specSummary.message}</p>
                  )}
                </div>
              )}

              <div className="inv-specs-box">
                <h4>Bảng thông số kỹ thuật gốc</h4>
                {specEntries.length === 0 ? (
                  <p className="inv-specs-empty">Sản phẩm chưa có thông số kỹ thuật chi tiết trong danh mục.</p>
                ) : (
                  <dl className="inv-specs-list">
                    {specEntries.map(([key, val]) => (
                      <div key={key}>
                        <dt title={key}>{formatSpecificationLabel(key)}</dt>
                        <dd>{formatSpecificationValue(val)}</dd>
                      </div>
                    ))}
                  </dl>
                )}
              </div>
            </div>
          </div>
        </div>
      )}
    </section>
  )
}
