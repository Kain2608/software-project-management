import { useCallback, useEffect, useMemo, useRef, useState } from 'react'
import {
  cancelAssistedOnlineOrder,
  createAssistedOnlineOrder,
  initiateOnlineSandboxPayment,
  loadOnlineCustomers,
  submitOnlineSandboxCallback,
} from './onlineOrderApi.js'
import {
  ONLINE_PAYMENT_METHODS,
  canStaffAssistOnline,
  computeCartTotals,
  resolveOnlineOrderModeCopy,
} from './onlineAssistedModel.js'
import { loadProductSpecSummary, loadStoreInventoryOverview } from '../inventory/inventoryOverviewApi.js'
import { classifyApiError } from '../../shared/api/errorClassifier.js'
import { ProductCategoryArtwork } from '../../shared/components/ProductArtwork.jsx'
import SpecSummaryContent from '../../shared/components/SpecSummaryContent.jsx'
import { formatSpecificationLabel, formatSpecificationValue } from '../../shared/utils/specLabels.js'
import { formatDateTime, formatVnd, translateOrderStatus } from '../../shared/utils/formatters.js'
import { generateUuidV4 } from '../../shared/utils/uuid.js'
import {
  AlertCircleIcon,
  CheckCircleIcon,
  CloseIcon,
  InfoIcon,
  RefreshIcon,
  SearchIcon,
  ShieldCheckIcon,
} from '../../shared/components/Icons.jsx'
import '../../shared/styles/workspaceComponents.css'
import './onlineOrder.css'

export default function OnlineOrderPage({ accessToken, storeId, warehouseId, userRole = null }) {
  const [query, setQuery] = useState('')
  const [products, setProducts] = useState([])
  const [customers, setCustomers] = useState([])
  const [selectedCustomerId, setSelectedCustomerId] = useState('')
  const [cart, setCart] = useState([])
  const [status, setStatus] = useState('idle')
  const [message, setMessage] = useState('')

  const [specProduct, setSpecProduct] = useState(null)
  const [specSummary, setSpecSummary] = useState({ status: 'idle', data: null, message: '' })

  const [orderBusy, setOrderBusy] = useState(false)
  const [actionError, setActionError] = useState('')
  const [actionNotice, setActionNotice] = useState('')
  const [activeOrder, setActiveOrder] = useState(null)
  const [paymentMethod, setPaymentMethod] = useState('BANK_TRANSFER')
  const [activePayment, setActivePayment] = useState(null)
  const [idempotencyKey, setIdempotencyKey] = useState(() => generateUuidV4())

  const controllerRef = useRef(null)
  const specRequest = useRef(null)
  const canAssist = canStaffAssistOnline(userRole)
  const modeCopy = resolveOnlineOrderModeCopy(userRole)
  const totals = useMemo(() => computeCartTotals(cart), [cart])

  const loadData = useCallback(
    async (searchText = '') => {
      if (!accessToken || !storeId || !warehouseId) {
        setStatus('auth-required')
        setMessage('Cần phiên đăng nhập hợp lệ và phạm vi kho cửa hàng để tải danh mục trực tuyến.')
        return
      }
      controllerRef.current?.abort()
      const controller = new AbortController()
      controllerRef.current = controller
      setStatus('loading')
      setMessage('')

      try {
        const overviewPromise = loadStoreInventoryOverview({
          accessToken,
          storeId,
          warehouseId,
          query: searchText,
          signal: controller.signal,
        })
        const customersPromise = canAssist
          ? loadOnlineCustomers({ accessToken, storeId, signal: controller.signal }).catch(() => [])
          : Promise.resolve([])

        const [overview, customerList] = await Promise.all([overviewPromise, customersPromise])
        if (controller.signal.aborted) return
        setProducts(overview.items)
        setCustomers(customerList)
        if (!selectedCustomerId && customerList.length > 0) {
          setSelectedCustomerId(customerList[0].id)
        }
        setStatus('success')
      } catch (error) {
        if (controller.signal.aborted) return
        const classified = classifyApiError(error, 'Không thể tải danh mục và tồn kho trực tuyến.')
        setStatus(classified.state)
        setMessage(classified.message)
      }
    },
    [accessToken, storeId, warehouseId, canAssist, selectedCustomerId],
  )

  useEffect(() => {
    void loadData('')
    return () => controllerRef.current?.abort()
  }, [loadData])

  useEffect(() => () => specRequest.current?.abort(), [accessToken, storeId])

  function closeSpecDrawer() {
    specRequest.current?.abort()
    setSpecProduct(null)
  }

  async function openSpecDrawer(product) {
    specRequest.current?.abort()
    const controller = new AbortController()
    specRequest.current = controller
    setSpecProduct(product)
    setSpecSummary({ status: 'loading', data: null, message: '' })
    try {
      const summary = await loadProductSpecSummary({
        accessToken,
        storeId,
        productId: product.productId,
        signal: controller.signal,
      })
      if (controller.signal.aborted) return
      setSpecSummary({ status: 'success', data: summary, message: '' })
    } catch (error) {
      if (controller.signal.aborted) return
      setSpecSummary({
        status: 'error',
        data: null,
        message: classifyApiError(error, 'Không tải được tóm tắt thông số tự động.').message,
      })
    }
  }

  function addToCart(product) {
    if (!product.active || product.sellableCount <= 0) return
    setActionError('')
    setCart((prev) => {
      const existing = prev.find((item) => item.productId === product.productId)
      if (existing) {
        const nextQty = Math.min(product.sellableCount, existing.quantity + 1)
        return prev.map((item) =>
          item.productId === product.productId ? { ...item, quantity: nextQty } : item,
        )
      }
      return [
        ...prev,
        {
          productId: product.productId,
          sku: product.sku,
          name: product.name,
          price: product.price,
          maxStock: product.sellableCount,
          quantity: 1,
        },
      ]
    })
  }

  function updateCartQty(productId, delta) {
    setCart((prev) =>
      prev
        .map((item) => {
          if (item.productId !== productId) return item
          const next = Math.min(item.maxStock, item.quantity + delta)
          return next <= 0 ? null : { ...item, quantity: next }
        })
        .filter(Boolean),
    )
  }

  async function handleCreateAssistedOrder(event) {
    event.preventDefault()
    setActionError('')
    setActionNotice('')
    if (!canAssist) return
    if (cart.length === 0) {
      setActionError('Vui lòng thêm ít nhất một sản phẩm còn hàng vào giỏ.')
      return
    }
    if (!selectedCustomerId) {
      setActionError('Vui lòng chọn khách hàng trước khi tạo đơn trực tuyến.')
      return
    }

    setOrderBusy(true)
    try {
      const created = await createAssistedOnlineOrder({
        accessToken,
        storeId,
        warehouseId,
        customerId: selectedCustomerId,
        idempotencyKey,
        items: cart,
      })
      setActiveOrder(created)
      setActivePayment(null)
      setCart([])
      setIdempotencyKey(generateUuidV4())
      setActionNotice(
        created.replayed
          ? `Đã tải lại đơn giữ hàng ${created.order_code} theo khóa chống trùng lặp.`
          : `Đã tạo đơn trực tuyến ${created.order_code} và giữ thiết bị trong 30 phút.`,
      )
      await loadData(query)
    } catch (error) {
      setActionError(classifyApiError(error, 'Không thể tạo đơn trực tuyến giữ hàng.').message)
    } finally {
      setOrderBusy(false)
    }
  }

  async function handleInitiateSandbox() {
    if (!activeOrder) return
    setOrderBusy(true)
    setActionError('')
    setActionNotice('')
    try {
      const payment = await initiateOnlineSandboxPayment({
        accessToken,
        orderId: activeOrder.order_id,
        method: paymentMethod,
      })
      setActivePayment(payment)
      setActionNotice(
        `Đã khởi tạo giao dịch mô phỏng ${payment.provider_reference} (${payment.payment_status}).`,
      )
    } catch (error) {
      setActionError(classifyApiError(error, 'Không thể khởi tạo thanh toán mô phỏng.').message)
    } finally {
      setOrderBusy(false)
    }
  }

  async function handleSandboxOutcome(outcome) {
    if (!activeOrder || !activePayment) return
    setOrderBusy(true)
    setActionError('')
    setActionNotice('')
    try {
      const updated = await submitOnlineSandboxCallback({
        accessToken,
        orderId: activeOrder.order_id,
        paymentId: activePayment.payment_id,
        outcome,
        providerReference: activePayment.provider_reference,
      })
      setActivePayment(updated)
      setActiveOrder((prev) => (prev ? { ...prev, status: updated.order_status } : prev))
      setActionNotice(
        updated.order_status === 'PAID'
          ? `Thanh toán mô phỏng thành công! Đơn ${activeOrder.order_code} đã chuyển sang ĐÃ THANH TOÁN (${updated.invoice_number || 'Đã cấp biên nhận'}).`
          : `Giao dịch mô phỏng chuyển sang ${updated.payment_status}; thu ngân có thể thử thanh toán lại hoặc hủy đơn để trả tồn kho.`,
      )
      await loadData(query)
    } catch (error) {
      setActionError(classifyApiError(error, 'Không thể xử lý kết quả thanh toán mô phỏng.').message)
    } finally {
      setOrderBusy(false)
    }
  }

  async function handleCancelOrder() {
    if (!activeOrder) return
    setOrderBusy(true)
    setActionError('')
    setActionNotice('')
    try {
      const res = await cancelAssistedOnlineOrder({
        accessToken,
        orderId: activeOrder.order_id,
      })
      setActiveOrder((prev) => (prev ? { ...prev, status: res.status } : prev))
      setActionNotice('Đã hủy đơn trực tuyến và trả thiết bị về trạng thái sẵn bán trong kho.')
      await loadData(query)
    } catch (error) {
      setActionError(
        classifyApiError(
          error,
          'Không thể hủy đơn: kiểm tra lại nếu đang có giao dịch thanh toán chờ xác nhận (PENDING) hoặc đơn đã hoàn tất.',
        ).message,
      )
    } finally {
      setOrderBusy(false)
    }
  }

  const orderStatusInfo = translateOrderStatus(activeOrder?.status)

  return (
    <section className="sasms-panel online-store" aria-label="Đặt hàng trực tuyến">
      <header className="sasms-panel__toolbar">
        <div className="sasms-panel__title-block">
          <h2>Đặt hàng trực tuyến & Thanh toán mô phỏng</h2>
          <p>{modeCopy.detail}</p>
        </div>
        <div className="sasms-panel__controls">
          <span className="sasms-pill sasms-pill--info">{modeCopy.modeBadge}</span>
          <button type="button" className="sasms-btn" onClick={() => void loadData(query)} disabled={status === 'loading'}>
            <RefreshIcon size={15} />
            <span>Làm mới</span>
          </button>
        </div>
      </header>

      <div className="sasms-banner sasms-banner--warn" role="note">
        <InfoIcon size={18} />
        <div>
          <strong>Phạm vi kênh trực tuyến hiện tại: </strong>
          Cổng tự đăng nhập khách hàng và cổng thanh toán ngân hàng thật đang chờ phê duyệt tích hợp. Màn hình này vận
          hành theo quy trình <strong>nhân viên hỗ trợ tạo đơn kênh trực tuyến (giữ hàng 30 phút)</strong> kết hợp{' '}
          <strong>mô phỏng thanh toán thử nghiệm</strong>.
        </div>
      </div>

      {status !== 'success' && message && (
        <div className="sasms-banner sasms-banner--danger" role="alert">
          <AlertCircleIcon size={18} />
          <span>{message}</span>
        </div>
      )}

      <form
        className="sasms-filter-bar"
        onSubmit={(e) => {
          e.preventDefault()
          void loadData(query)
        }}
      >
        <input
          type="search"
          className="sasms-input"
          value={query}
          onChange={(e) => setQuery(e.target.value)}
          placeholder="Tìm kiếm TV, máy lạnh, cáp HDMI theo mã SKU hoặc tên..."
          aria-label="Tìm sản phẩm trực tuyến"
        />
        <button type="submit" className="sasms-btn sasms-btn--primary" disabled={status === 'loading'}>
          <SearchIcon size={15} />
          <span>Tìm kiếm</span>
        </button>
      </form>

      <div className="online-store__layout">
        <div>
          {products.length === 0 ? (
            <div className="sasms-empty">Không có sản phẩm phù hợp điều kiện tìm kiếm trong kho cửa hàng.</div>
          ) : (
            <div className="online-catalog-grid">
              {products.map((product) => {
                const buyable = product.active && product.sellableCount > 0
                return (
                  <article key={product.productId} className="online-product-card">
                    <div className="online-product-card__head">
                      <ProductCategoryArtwork sku={product.sku} name={product.name} size={46} />
                      <div className="online-product-card__meta">
                        <span className="online-product-card__sku">{product.sku}</span>
                        <span className="online-product-card__name">{product.name}</span>
                      </div>
                    </div>

                    <div className="online-product-card__price-row">
                      <span className="online-product-card__price">{formatVnd(product.price)}</span>
                      <span
                        className={`sasms-pill ${
                          !product.active
                            ? ''
                            : product.sellableCount > 0
                              ? 'sasms-pill--success'
                              : 'sasms-pill--danger'
                        }`}
                      >
                        {!product.active
                          ? 'Ngừng bán'
                          : product.sellableCount > 0
                            ? `Còn ${product.sellableCount}`
                            : 'Hết hàng'}
                      </span>
                    </div>

                    <div className="online-product-card__actions">
                      <button type="button" className="sasms-btn" onClick={() => void openSpecDrawer(product)}>
                        Thông số
                      </button>
                      <button
                        type="button"
                        className="sasms-btn sasms-btn--primary"
                        onClick={() => addToCart(product)}
                        disabled={!buyable || !canAssist}
                        title={
                          !canAssist
                            ? 'Chỉ Thu ngân được phép thêm vào đơn giữ hàng trực tuyến'
                            : !buyable
                              ? 'Sản phẩm hiện không sẵn bán'
                              : 'Thêm vào giỏ giữ hàng'
                        }
                      >
                        Chọn mua
                      </button>
                    </div>
                  </article>
                )
              })}
            </div>
          )}
        </div>

        <aside className="online-cart-panel" aria-label="Giỏ hàng & thanh toán trực tuyến">
          <h3>Đơn hàng trực tuyến (Hỗ trợ tại quầy)</h3>

          {cart.length === 0 ? (
            <div className="sasms-empty">
              {canAssist
                ? 'Chưa có sản phẩm trong giỏ. Chọn sản phẩm sẵn bán bên trái để lập đơn giữ hàng 30 phút.'
                : 'Giỏ xem trước trống. Đăng nhập vai trò Thu ngân để lập đơn giữ hàng trực tuyến.'}
            </div>
          ) : (
            <ul className="sasms-list-compact">
              {cart.map((item) => (
                <li key={item.productId} className="online-cart-item">
                  <div>
                    <strong>{item.name}</strong>
                    <div style={{ fontSize: 12, color: 'var(--sasms-ink-500)' }}>
                      {item.sku} · {formatVnd(item.price)}
                    </div>
                  </div>
                  <div className="online-cart-qty">
                    <button type="button" onClick={() => updateCartQty(item.productId, -1)} aria-label="Giảm">
                      -
                    </button>
                    <span>{item.quantity}</span>
                    <button
                      type="button"
                      onClick={() => updateCartQty(item.productId, 1)}
                      disabled={item.quantity >= item.maxStock}
                      aria-label="Tăng"
                    >
                      +
                    </button>
                  </div>
                </li>
              ))}
            </ul>
          )}

          {canAssist && (
            <form onSubmit={handleCreateAssistedOrder} style={{ display: 'grid', gap: 12 }}>
              <div className="sasms-field">
                <label htmlFor="online-customer-select">Khách hàng nhận đơn & kích hoạt bảo hành</label>
                <select
                  id="online-customer-select"
                  className="sasms-select"
                  value={selectedCustomerId}
                  onChange={(e) => setSelectedCustomerId(e.target.value)}
                  disabled={orderBusy}
                >
                  {customers.length === 0 && <option value="">Không tìm thấy hồ sơ khách hàng</option>}
                  {customers.map((customer) => (
                    <option key={customer.id} value={customer.id}>
                      {customer.full_name} ({customer.masked_phone || customer.code})
                    </option>
                  ))}
                </select>
              </div>

              <div className="online-summary-box">
                <div className="online-summary-row">
                  <span>Số lượng sản phẩm</span>
                  <span>{totals.totalUnits} thiết bị</span>
                </div>
                <div className="online-summary-row">
                  <span>Tạm tính theo niêm yết</span>
                  <strong>{formatVnd(totals.totalAmount)}</strong>
                </div>
              </div>

              <button
                type="submit"
                className="sasms-btn sasms-btn--primary"
                disabled={orderBusy || cart.length === 0 || !selectedCustomerId}
              >
                {orderBusy ? 'Đang xử lý giữ hàng...' : 'Tạo đơn trực tuyến & giữ hàng 30 phút'}
              </button>
            </form>
          )}

          {actionError && (
            <div className="sasms-banner sasms-banner--danger" role="alert">
              <AlertCircleIcon size={17} />
              <span>{actionError}</span>
            </div>
          )}

          {actionNotice && (
            <div className="sasms-banner sasms-banner--success" role="status">
              <CheckCircleIcon size={17} />
              <span>{actionNotice}</span>
            </div>
          )}

          {activeOrder && (
            <div className="online-sandbox-box">
              <div className="online-summary-row">
                <strong>Đơn {activeOrder.order_code}</strong>
                <span className={`sasms-pill sasms-pill--${orderStatusInfo.tone}`}>{orderStatusInfo.label}</span>
              </div>
              <div style={{ fontSize: 12, color: 'var(--sasms-ink-700)', display: 'grid', gap: 4 }}>
                <span>Khách hàng: {activeOrder.customer_name || '—'} ({activeOrder.masked_customer_phone || '—'})</span>
                <span>Tổng thanh toán (máy chủ): <strong>{formatVnd(activeOrder.total_amount)}</strong></span>
                <span>Giữ hàng đến: {formatDateTime(activeOrder.hold_expires_at)}</span>
                {Array.isArray(activeOrder.allocated_devices) && activeOrder.allocated_devices.length > 0 && (
                  <span>
                    Serial giữ kho: {activeOrder.allocated_devices.map((d) => `${d.sku} (${d.masked_serial})`).join(', ')}
                  </span>
                )}
              </div>

              <div className="sasms-banner sasms-banner--info">
                <ShieldCheckIcon size={17} />
                <span>
                  <strong>Cổng thanh toán thử nghiệm:</strong> Kết quả bên dưới chỉ mô phỏng trạng thái chờ, thành công
                  hoặc thất bại trên môi trường kiểm thử nội bộ.
                </span>
              </div>

              {activeOrder.status === 'RESERVED' && !activePayment && (
                <>
                  <div className="sasms-field">
                    <label htmlFor="sandbox-method">Phương thức mô phỏng</label>
                    <select
                      id="sandbox-method"
                      className="sasms-select"
                      value={paymentMethod}
                      onChange={(e) => setPaymentMethod(e.target.value)}
                      disabled={orderBusy}
                    >
                      {ONLINE_PAYMENT_METHODS.map((opt) => (
                        <option key={opt.value} value={opt.value}>
                          {opt.label}
                        </option>
                      ))}
                    </select>
                  </div>
                  <div className="online-sandbox-actions">
                    <button type="button" className="sasms-btn sasms-btn--primary" onClick={handleInitiateSandbox} disabled={orderBusy}>
                      Khởi tạo thanh toán mô phỏng
                    </button>
                    <button type="button" className="sasms-btn sasms-btn--danger" onClick={handleCancelOrder} disabled={orderBusy}>
                      Hủy đơn & giải phóng kho
                    </button>
                  </div>
                </>
              )}

              {activePayment && (
                <div style={{ display: 'grid', gap: 8 }}>
                  <div className="online-summary-row">
                    <span>Mã tham chiếu mô phỏng</span>
                    <code>{activePayment.provider_reference}</code>
                  </div>
                  <div className="online-summary-row">
                    <span>Trạng thái giao dịch</span>
                    <strong>{activePayment.payment_status}</strong>
                  </div>

                  {activePayment.payment_status === 'PENDING' && (
                    <div className="online-sandbox-actions">
                      <button
                        type="button"
                        className="sasms-btn sasms-btn--primary"
                        onClick={() => void handleSandboxOutcome('CAPTURED')}
                        disabled={orderBusy}
                      >
                        Mô phỏng thành công
                      </button>
                      <button
                        type="button"
                        className="sasms-btn"
                        onClick={() => void handleSandboxOutcome('FAILED')}
                        disabled={orderBusy}
                      >
                        Mô phỏng thất bại
                      </button>
                      <button
                        type="button"
                        className="sasms-btn"
                        onClick={() => void handleSandboxOutcome('TIMEOUT')}
                        disabled={orderBusy}
                      >
                        Mô phỏng quá hạn
                      </button>
                      <button
                        type="button"
                        className="sasms-btn sasms-btn--danger"
                        onClick={handleCancelOrder}
                        disabled={orderBusy}
                      >
                        Thử hủy đơn khi đang PENDING
                      </button>
                    </div>
                  )}

                  {activePayment.payment_status === 'FAILED' && activeOrder.status === 'RESERVED' && (
                    <div className="online-sandbox-actions">
                      <button type="button" className="sasms-btn sasms-btn--primary" onClick={handleInitiateSandbox} disabled={orderBusy}>
                        Khởi tạo lại thanh toán mô phỏng
                      </button>
                      <button type="button" className="sasms-btn sasms-btn--danger" onClick={handleCancelOrder} disabled={orderBusy}>
                        Hủy đơn & giải phóng kho
                      </button>
                    </div>
                  )}
                </div>
              )}
            </div>
          )}
        </aside>
      </div>

      {specProduct && (
        <div className="sasms-drawer-backdrop" onClick={closeSpecDrawer}>
          <div className="sasms-drawer" role="dialog" aria-modal="true" aria-label="Thông số sản phẩm" onClick={(e) => e.stopPropagation()}>
            <header className="sasms-drawer__head">
              <div>
                <div style={{ fontSize: 12, color: 'var(--sasms-ink-500)' }}>{specProduct.sku}</div>
                <h3>{specProduct.name}</h3>
              </div>
              <button type="button" className="sasms-btn" onClick={closeSpecDrawer} aria-label="Đóng">
                <CloseIcon size={16} />
              </button>
            </header>
            <div className="sasms-drawer__body">
              <div className="online-summary-box">
                <div className="online-summary-row">
                  <span>Giá niêm yết</span>
                  <strong>{formatVnd(specProduct.price)}</strong>
                </div>
                <div className="online-summary-row">
                  <span>Bảo hành trên danh mục</span>
                  <span>{specProduct.warrantyMonths} tháng</span>
                </div>
              </div>

              {specSummary.status === 'success' && specSummary.data && (
                <div className="sasms-banner sasms-banner--info">
                  <div>
                    <strong>Tóm tắt tư vấn</strong>
                    <SpecSummaryContent data={specSummary.data} />
                  </div>
                </div>
              )}
              {specSummary.status === 'loading' && <p role="status">Đang tải tóm tắt…</p>}
              {specSummary.status === 'error' && <div role="alert">
                <p>{specSummary.message}</p><button type="button" onClick={() => openSpecDrawer(specProduct)}>Thử lại tóm tắt</button>
              </div>}

              <div>
                <h4 className="sasms-section-title" style={{ marginBottom: 8 }}>Thông số kỹ thuật chi tiết</h4>
                <ul className="sasms-list-compact">
                  {Object.entries(specSummary.data?.specifications ?? specProduct.specifications ?? {}).map(([key, val]) => (
                    <li key={key}>
                      <span>{formatSpecificationLabel(key)}</span>
                      <strong>{formatSpecificationValue(val)}</strong>
                    </li>
                  ))}
                  {Object.keys(specSummary.data?.specifications ?? specProduct.specifications ?? {}).length === 0 && (
                    <li>Chưa cập nhật thông số bổ sung.</li>
                  )}
                </ul>
              </div>
            </div>
          </div>
        </div>
      )}
    </section>
  )
}
