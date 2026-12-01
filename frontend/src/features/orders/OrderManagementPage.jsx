import { useCallback, useEffect, useRef, useState } from 'react'
import ModalOverlay from '../../shared/components/ModalOverlay.jsx'
import {
  cancelOrderAction,
  expireOrderAction,
  listOrders,
  loadOrderDetail,
} from './orderManagementApi.js'
import { classifyApiError } from '../../shared/api/errorClassifier.js'
import {
  formatChannelLabel,
  formatDateTime,
  formatVnd,
  translateDeliveryStatus,
  translateOrderStatus,
} from '../../shared/utils/formatters.js'
import {
  AlertCircleIcon,
  CheckCircleIcon,
  CloseIcon,
  RefreshIcon,
  SearchIcon,
} from '../../shared/components/Icons.jsx'
import '../../shared/styles/workspaceComponents.css'

export default function OrderManagementPage({ accessToken, storeId, userRole = null }) {
  const [query, setQuery] = useState('')
  const [channelFilter, setChannelFilter] = useState('')
  const [statusFilter, setStatusFilter] = useState('')
  const [orders, setOrders] = useState([])
  const [totalCount, setTotalCount] = useState(0)
  const [status, setStatus] = useState('idle')
  const [message, setMessage] = useState('')

  const [selectedDetail, setSelectedDetail] = useState(null)
  const [detailLoading, setDetailLoading] = useState(false)
  const [detailError, setDetailError] = useState('')
  const [actionBusy, setActionBusy] = useState(false)
  const [actionMessage, setActionMessage] = useState('')

  const controllerRef = useRef(null)
  const dialogTriggerRef = useRef(null)
  const canMutateOrder = userRole === 'CASHIER'

  const fetchOrders = useCallback(async () => {
    if (!accessToken) {
      setStatus('auth-required')
      setMessage('Cần đăng nhập để tra cứu danh sách đơn hàng.')
      return
    }
    controllerRef.current?.abort()
    const controller = new AbortController()
    controllerRef.current = controller
    setStatus('loading')
    setMessage('')

    try {
      const res = await listOrders({
        accessToken,
        storeId,
        channel: channelFilter,
        status: statusFilter,
        query,
        signal: controller.signal,
      })
      if (controller.signal.aborted) return
      setOrders(res.items)
      setTotalCount(res.totalCount)
      setStatus('success')
    } catch (error) {
      if (controller.signal.aborted) return
      const classified = classifyApiError(error, 'Không tải được danh sách đơn hàng.')
      setStatus(classified.state)
      setMessage(classified.message)
    }
  }, [accessToken, storeId, channelFilter, statusFilter, query])

  useEffect(() => {
    void fetchOrders()
    return () => controllerRef.current?.abort()
  }, [fetchOrders])

  async function handleOpenDetail(orderId, trigger) {
    dialogTriggerRef.current = trigger
    setDetailLoading(true)
    setDetailError('')
    setActionMessage('')
    try {
      const detail = await loadOrderDetail({ accessToken, orderId })
      setSelectedDetail(detail)
    } catch (error) {
      setDetailError(classifyApiError(error, 'Không tải được chi tiết đơn hàng.').message)
    } finally {
      setDetailLoading(false)
    }
  }

  async function handleCancelOrExpire(kind) {
    if (!selectedDetail?.order?.id || !canMutateOrder) return
    setActionBusy(true)
    setDetailError('')
    setActionMessage('')
    try {
      const fn = kind === 'cancel' ? cancelOrderAction : expireOrderAction
      const res = await fn({ accessToken, orderId: selectedDetail.order.id })
      setActionMessage(res.message || 'Đã cập nhật trạng thái đơn hàng.')
      const refreshed = await loadOrderDetail({ accessToken, orderId: selectedDetail.order.id })
      setSelectedDetail(refreshed)
      await fetchOrders()
    } catch (error) {
      setDetailError(classifyApiError(error, 'Không thể thực hiện thao tác trên đơn hàng này.').message)
    } finally {
      setActionBusy(false)
    }
  }

  return (
    <section className="sasms-panel" aria-label="Quản lý đơn hàng">
      <header className="sasms-panel__toolbar">
        <div className="sasms-panel__title-block">
          <h2>Quản lý đơn hàng cửa hàng</h2>
          <p>Theo dõi đơn tại quầy và đơn trực tuyến, tình trạng giữ hàng, thanh toán, hóa đơn và giao lắp.</p>
        </div>
        <div className="sasms-panel__controls">
          <span className="sasms-pill">Tổng số: {totalCount}</span>
          <button type="button" className="sasms-btn" onClick={() => void fetchOrders()} disabled={status === 'loading'}>
            <RefreshIcon size={15} />
            <span>Làm mới</span>
          </button>
        </div>
      </header>

      <form
        className="sasms-filter-bar"
        onSubmit={(e) => {
          e.preventDefault()
          void fetchOrders()
        }}
      >
        <input
          type="search"
          className="sasms-input"
          value={query}
          onChange={(e) => setQuery(e.target.value)}
          placeholder="Tìm theo mã đơn hoặc tên/mã khách hàng..."
          aria-label="Tìm kiếm đơn hàng"
        />
        <select
          className="sasms-select"
          value={channelFilter}
          onChange={(e) => setChannelFilter(e.target.value)}
          aria-label="Lọc kênh bán"
        >
          <option value="">Tất cả kênh</option>
          <option value="POS">Tại quầy (POS)</option>
          <option value="ONLINE">Trực tuyến (ONLINE)</option>
        </select>
        <select
          className="sasms-select"
          value={statusFilter}
          onChange={(e) => setStatusFilter(e.target.value)}
          aria-label="Lọc trạng thái đơn"
        >
          <option value="">Tất cả trạng thái</option>
          <option value="RESERVED">Đang giữ hàng</option>
          <option value="PAID">Đã thanh toán</option>
          <option value="CANCELLED">Đã hủy</option>
          <option value="DRAFT">Đơn nháp</option>
        </select>
        <button type="submit" className="sasms-btn sasms-btn--primary" disabled={status === 'loading'}>
          <SearchIcon size={15} />
          <span>Lọc</span>
        </button>
      </form>

      {message && (
        <div className="sasms-banner sasms-banner--danger" role="alert">
          <AlertCircleIcon size={18} />
          <span>{message}</span>
        </div>
      )}

      {detailError && !selectedDetail && (
        <div className="sasms-banner sasms-banner--danger" role="alert">
          <AlertCircleIcon size={18} />
          <span>{detailError}</span>
        </div>
      )}

      {orders.length === 0 && status === 'success' ? (
        <div className="sasms-empty">Chưa có đơn hàng nào khớp bộ lọc hiện tại.</div>
      ) : (
        <div className="sasms-table-wrap">
          <table className="sasms-table">
            <thead>
              <tr>
                <th>Mã đơn</th>
                <th>Kênh</th>
                <th>Khách hàng</th>
                <th>Tổng tiền</th>
                <th>Trạng thái</th>
                <th>Thanh toán</th>
                <th>Giao lắp</th>
                <th>Thao tác</th>
              </tr>
            </thead>
            <tbody>
              {orders.map((order) => {
                const statusInfo = translateOrderStatus(order.status)
                const delInfo = translateDeliveryStatus(order.delivery_status)
                return (
                  <tr key={order.id}>
                    <td>
                      <strong>{order.code}</strong>
                      <div style={{ fontSize: 11, color: 'var(--sasms-ink-500)' }}>
                        {formatDateTime(order.created_at)}
                      </div>
                    </td>
                    <td>
                      <span className={`sasms-pill ${order.channel === 'ONLINE' ? 'sasms-pill--info' : ''}`}>
                        {formatChannelLabel(order.channel)}
                      </span>
                    </td>
                    <td>
                      <div>{order.customer_name || 'Khách lẻ tại quầy'}</div>
                      {order.masked_customer_phone && (
                        <small style={{ color: 'var(--sasms-ink-500)' }}>{order.masked_customer_phone}</small>
                      )}
                    </td>
                    <td>
                      <strong>{formatVnd(order.total_amount)}</strong>
                    </td>
                    <td>
                      <span className={`sasms-pill sasms-pill--${statusInfo.tone}`}>{statusInfo.label}</span>
                      {order.status === 'RESERVED' && order.hold_expires_at && (
                        <div style={{ fontSize: 11, color: 'var(--sasms-ink-500)', marginTop: 4 }}>
                          Hạn giữ: {formatDateTime(order.hold_expires_at)}
                        </div>
                      )}
                    </td>
                    <td>
                      {order.latest_payment_status ? (
                        <span>
                          {order.latest_payment_method} · <strong>{order.latest_payment_status}</strong>
                        </span>
                      ) : (
                        '—'
                      )}
                    </td>
                    <td>
                      <span className={`sasms-pill sasms-pill--${delInfo.tone}`}>{delInfo.label}</span>
                    </td>
                    <td>
                      <button
                        type="button"
                        className="sasms-btn"
                        onClick={(event) => void handleOpenDetail(order.id, event.currentTarget)}
                        disabled={detailLoading}
                      >
                        Chi tiết
                      </button>
                    </td>
                  </tr>
                )
              })}
            </tbody>
          </table>
        </div>
      )}

      {selectedDetail && (
        <ModalOverlay className="sasms-drawer-backdrop" label="Chi tiết đơn hàng"
          onClose={() => setSelectedDetail(null)} returnFocus={dialogTriggerRef.current}>
          <div className="sasms-drawer">
            <header className="sasms-drawer__head">
              <div>
                <div style={{ fontSize: 12, color: 'var(--sasms-ink-500)' }}>
                  {formatChannelLabel(selectedDetail.order.channel)} · {formatDateTime(selectedDetail.order.created_at)}
                </div>
                <h3>Đơn {selectedDetail.order.code}</h3>
              </div>
              <button type="button" className="sasms-btn" onClick={() => setSelectedDetail(null)} aria-label="Đóng" data-initial-focus>
                <CloseIcon size={16} />
              </button>
            </header>

            <div className="sasms-drawer__body">
              {detailError && (
                <div className="sasms-banner sasms-banner--danger" role="alert">
                  <AlertCircleIcon size={17} />
                  <span>{detailError}</span>
                </div>
              )}
              {actionMessage && (
                <div className="sasms-banner sasms-banner--success" role="status">
                  <CheckCircleIcon size={17} />
                  <span>{actionMessage}</span>
                </div>
              )}

              <div className="sasms-kpi-grid">
                <div className="sasms-kpi-card">
                  <span>Trạng thái đơn</span>
                  <strong>{translateOrderStatus(selectedDetail.order.status).label}</strong>
                </div>
                <div className="sasms-kpi-card">
                  <span>Tổng thanh toán</span>
                  <strong>{formatVnd(selectedDetail.order.total_amount)}</strong>
                </div>
              </div>

              {canMutateOrder && (selectedDetail.order.status === 'DRAFT' || selectedDetail.order.status === 'RESERVED') && (
                <div style={{ display: 'flex', gap: 8, flexWrap: 'wrap' }}>
                  <button
                    type="button"
                    className="sasms-btn sasms-btn--danger"
                    onClick={() => void handleCancelOrExpire('cancel')}
                    disabled={actionBusy}
                  >
                    Hủy đơn & giải phóng tồn kho
                  </button>
                  <button
                    type="button"
                    className="sasms-btn"
                    onClick={() => void handleCancelOrExpire('expire')}
                    disabled={actionBusy}
                  >
                    Kiểm tra & thu hồi quá hạn giữ
                  </button>
                </div>
              )}

              <div>
                <h4 className="sasms-section-title" style={{ marginBottom: 8 }}>Sản phẩm đặt mua</h4>
                <ul className="sasms-list-compact">
                  {selectedDetail.items.map((item) => (
                    <li key={item.id}>
                      <div>
                        <strong>{item.product_name}</strong>
                        <div style={{ fontSize: 12, color: 'var(--sasms-ink-500)' }}>
                          {item.sku} · SL: {item.quantity} × {formatVnd(item.unit_price)}
                          {item.requires_installation ? ' · Yêu cầu lắp đặt' : ''}
                        </div>
                      </div>
                      <strong>{formatVnd(item.line_total)}</strong>
                    </li>
                  ))}
                </ul>
              </div>

              <div>
                <h4 className="sasms-section-title" style={{ marginBottom: 8 }}>Thiết bị gắn đơn</h4>
                {selectedDetail.devices.length === 0 ? (
                  <p style={{ fontSize: 13, color: 'var(--sasms-ink-500)', margin: 0 }}>Chưa gắn thiết bị.</p>
                ) : (
                  <ul className="sasms-list-compact">
                    {selectedDetail.devices.map((dev) => (
                      <li key={dev.device_id}>
                        <div>
                          <code>{dev.masked_serial}</code> · <span>{dev.sku}</span>
                        </div>
                        <span className="sasms-pill">{dev.device_status}</span>
                      </li>
                    ))}
                  </ul>
                )}
              </div>

              <div>
                <h4 className="sasms-section-title" style={{ marginBottom: 8 }}>Thanh toán & Biên nhận</h4>
                {selectedDetail.payments.length === 0 && !selectedDetail.invoice ? (
                  <p style={{ fontSize: 13, color: 'var(--sasms-ink-500)', margin: 0 }}>Chưa có bản ghi thanh toán.</p>
                ) : (
                  <ul className="sasms-list-compact">
                    {selectedDetail.payments.map((p) => (
                      <li key={p.id}>
                        <div>
                          <strong>{p.method}</strong> · {p.provider_reference || 'Thanh toán nội bộ'}
                        </div>
                        <span>
                          {formatVnd(p.amount)} · <strong>{p.status}</strong>
                        </span>
                      </li>
                    ))}
                    {selectedDetail.invoice && (
                      <li>
                        <div>
                          Biên nhận: <code>{selectedDetail.invoice.number}</code>
                        </div>
                        <span>{selectedDetail.invoice.status}</span>
                      </li>
                    )}
                  </ul>
                )}
              </div>

              <div>
                <h4 className="sasms-section-title" style={{ marginBottom: 8 }}>Lịch sử sự kiện</h4>
                {selectedDetail.timeline.length === 0 ? (
                  <p style={{ fontSize: 13, color: 'var(--sasms-ink-500)', margin: 0 }}>Chưa có log sự kiện.</p>
                ) : (
                  <ul className="sasms-list-compact">
                    {selectedDetail.timeline.map((ev) => (
                      <li key={`${ev.source}-${ev.id}`}>
                        <div>
                          <strong>{ev.event_type}</strong>
                          <div style={{ fontSize: 11, color: 'var(--sasms-ink-500)' }}>
                            {ev.source} {ev.actor_name ? `· ${ev.actor_name}` : ''}
                          </div>
                        </div>
                        <div style={{ textAlign: 'right', fontSize: 12 }}>
                          <div>{ev.status}</div>
                          <small style={{ color: 'var(--sasms-ink-500)' }}>{formatDateTime(ev.occurred_at)}</small>
                        </div>
                      </li>
                    ))}
                  </ul>
                )}
              </div>
            </div>
          </div>
        </ModalOverlay>
      )}
    </section>
  )
}
