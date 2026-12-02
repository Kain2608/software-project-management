import { useCallback, useEffect, useRef, useState } from 'react'
import ModalOverlay from '../../shared/components/ModalOverlay.jsx'
import {
  listDeliveries,
  loadDeliveryDetail,
  loadPendingDeliveryOrders,
  loadTechnicians,
  recordDeliveryResult,
  scheduleDelivery,
} from './logisticsApi.js'
import { classifyApiError } from '../../shared/api/errorClassifier.js'
import {
  formatDateTime,
  formatVnd,
  translateDeliveryStatus,
} from '../../shared/utils/formatters.js'
import {
  AlertCircleIcon,
  CheckCircleIcon,
  CloseIcon,
  RefreshIcon,
  TruckIcon,
} from '../../shared/components/Icons.jsx'
import '../../shared/styles/workspaceComponents.css'

function toLocalDateTimeInput(offsetHours) {
  const date = new Date(Date.now() + offsetHours * 3600 * 1000)
  const pad = (n) => String(n).padStart(2, '0')
  return `${date.getFullYear()}-${pad(date.getMonth() + 1)}-${pad(date.getDate())}T${pad(date.getHours())}:${pad(date.getMinutes())}`
}

export default function LogisticsPage({ accessToken, storeId, userRole = null }) {
  const isDispatcher = userRole === 'DISPATCHER'
  const [statusFilter, setStatusFilter] = useState('')
  const [pendingOrders, setPendingOrders] = useState([])
  const [technicians, setTechnicians] = useState([])
  const [deliveries, setDeliveries] = useState([])
  const [loading, setLoading] = useState(false)
  const [errorMsg, setErrorMsg] = useState('')
  const [noticeMsg, setNoticeMsg] = useState('')

  const [scheduleTarget, setScheduleTarget] = useState(null)
  const [selectedTechId, setSelectedTechId] = useState('')
  const [startLocal, setStartLocal] = useState(() => toLocalDateTimeInput(2))
  const [endLocal, setEndLocal] = useState(() => toLocalDateTimeInput(3))
  const [addressInput, setAddressInput] = useState('')
  const [modalError, setModalError] = useState('')
  const [busy, setBusy] = useState(false)

  const [resultTarget, setResultTarget] = useState(null)
  const [resultOutcome, setResultOutcome] = useState('COMPLETED')
  const [evidenceInput, setEvidenceInput] = useState('')

  const [detailData, setDetailData] = useState(null)
  const controllerRef = useRef(null)
  const dialogTriggerRef = useRef(null)

  const loadWorkspace = useCallback(async () => {
    if (!accessToken) {
      setErrorMsg('Cần đăng nhập để truy cập phân hệ giao hàng & lắp đặt.')
      return
    }
    controllerRef.current?.abort()
    const controller = new AbortController()
    controllerRef.current = controller
    setLoading(true)
    setErrorMsg('')

    try {
      const deliveriesPromise = listDeliveries({
        accessToken,
        storeId,
        status: statusFilter,
        signal: controller.signal,
      })
      const pendingPromise = isDispatcher
        ? loadPendingDeliveryOrders({ accessToken, storeId, signal: controller.signal })
        : Promise.resolve([])
      const techPromise = isDispatcher
        ? loadTechnicians({ accessToken, storeId, signal: controller.signal })
        : Promise.resolve([])

      const [delRows, pendingRows, techRows] = await Promise.all([
        deliveriesPromise,
        pendingPromise,
        techPromise,
      ])
      if (controller.signal.aborted) return
      setDeliveries(delRows)
      setPendingOrders(pendingRows)
      setTechnicians(techRows)
    } catch (error) {
      if (controller.signal.aborted) return
      setErrorMsg(classifyApiError(error, 'Không tải được dữ liệu giao hàng & lắp đặt.').message)
    } finally {
      if (!controller.signal.aborted) setLoading(false)
    }
  }, [accessToken, storeId, statusFilter, isDispatcher])

  useEffect(() => {
    void loadWorkspace()
    return () => controllerRef.current?.abort()
  }, [loadWorkspace])

  function openScheduleModal(order, trigger) {
    dialogTriggerRef.current = trigger
    setScheduleTarget(order)
    setSelectedTechId(technicians[0]?.id || '')
    setStartLocal(toLocalDateTimeInput(2))
    setEndLocal(toLocalDateTimeInput(3))
    setAddressInput(order.customer_address || '')
    setModalError('')
  }

  async function submitSchedule(event) {
    event.preventDefault()
    if (!scheduleTarget) return
    setModalError('')
    setNoticeMsg('')
    if (!selectedTechId) {
      setModalError('Vui lòng chọn kỹ thuật viên phụ trách.')
      return
    }
    const startDate = new Date(startLocal)
    const endDate = new Date(endLocal)
    if (Number.isNaN(startDate.getTime()) || Number.isNaN(endDate.getTime()) || endDate <= startDate) {
      setModalError('Khung giờ kết thúc phải sau khung giờ bắt đầu.')
      return
    }
    if (!addressInput.trim()) {
      setModalError('Vui lòng nhập địa chỉ giao hàng & lắp đặt.')
      return
    }
    setBusy(true)
    try {
      await scheduleDelivery({
        accessToken,
        orderId: scheduleTarget.order_id,
        technicianId: selectedTechId,
        scheduledStart: startDate.toISOString(),
        scheduledEnd: endDate.toISOString(),
        address: addressInput.trim(),
      })
      setNoticeMsg(`Đã phân công giao lắp cho đơn ${scheduleTarget.order_code} và đưa tin nhắn thông báo vào hàng đợi.`)
      setScheduleTarget(null)
      await loadWorkspace()
    } catch (error) {
      setModalError(classifyApiError(error, 'Không thể lập lịch giao lắp.').message)
    } finally {
      setBusy(false)
    }
  }

  function openResultModal(delivery, trigger) {
    dialogTriggerRef.current = trigger
    setResultTarget(delivery)
    setResultOutcome('COMPLETED')
    setEvidenceInput('')
    setModalError('')
  }

  async function submitResult(event) {
    event.preventDefault()
    if (!resultTarget) return
    setModalError('')
    setNoticeMsg('')
    if (!evidenceInput.trim()) {
      setModalError('Vui lòng nhập mã biên bản hoặc ghi chú minh chứng bàn giao/lỗi.')
      return
    }
    setBusy(true)
    try {
      await recordDeliveryResult({
        accessToken,
        deliveryId: resultTarget.delivery_id,
        result: resultOutcome,
        evidenceReference: evidenceInput.trim(),
      })
      setNoticeMsg(
        resultOutcome === 'COMPLETED'
          ? `Đã hoàn tất giao lắp cho đơn ${resultTarget.order_code}. Thiết bị yêu cầu lắp đặt đã đủ điều kiện xem xét kích hoạt bảo hành.`
          : `Đã ghi nhận giao lắp thất bại cho đơn ${resultTarget.order_code}. Điều phối viên có thể xếp lịch giao lại.`,
      )
      setResultTarget(null)
      await loadWorkspace()
    } catch (error) {
      setModalError(classifyApiError(error, 'Không thể ghi nhận kết quả giao lắp.').message)
    } finally {
      setBusy(false)
    }
  }

  async function openDetail(deliveryId, trigger) {
    dialogTriggerRef.current = trigger
    try {
      const data = await loadDeliveryDetail({ accessToken, deliveryId })
      setDetailData(data)
    } catch (error) {
      setErrorMsg(classifyApiError(error, 'Không tải được chi tiết vận đơn.').message)
    }
  }

  return (
    <section className="sasms-panel" aria-label="Giao hàng và Lắp đặt">
      <header className="sasms-panel__toolbar">
        <div className="sasms-panel__title-block">
          <h2>{isDispatcher ? 'Điều phối Giao hàng & Lắp đặt' : 'Lịch Giao hàng & Lắp đặt được phân công'}</h2>
          <p>
            {isDispatcher
              ? 'Phân công kỹ thuật viên với kiểm tra khoảng đệm 30 phút giữa các ca và theo dõi trạng thái bàn giao.'
              : 'Xem chi tiết vận đơn được giao cho bạn và cập nhật biên bản hoàn tất hoặc thất bại.'}
          </p>
        </div>
        <div className="sasms-panel__controls">
          <button type="button" className="sasms-btn" onClick={() => void loadWorkspace()} disabled={loading}>
            <RefreshIcon size={15} />
            <span>Làm mới</span>
          </button>
        </div>
      </header>

      {errorMsg && (
        <div className="sasms-banner sasms-banner--danger" role="alert">
          <AlertCircleIcon size={18} />
          <span>{errorMsg}</span>
        </div>
      )}

      {noticeMsg && (
        <div className="sasms-banner sasms-banner--success" role="status">
          <CheckCircleIcon size={18} />
          <span>{noticeMsg}</span>
        </div>
      )}

      {isDispatcher && (
        <div style={{ display: 'grid', gap: 12 }}>
          <h3 className="sasms-section-title">
            Đơn hàng đã thanh toán chờ điều phối ({pendingOrders.length})
          </h3>
          {pendingOrders.length === 0 ? (
            <div className="sasms-empty">
              Hiện không có đơn đã thanh toán nào đang chờ phân công giao lắp (hoặc thiếu thiết bị đã bán).
            </div>
          ) : (
            <div className="sasms-table-wrap">
              <table className="sasms-table">
                <thead>
                  <tr>
                    <th>Đơn hàng</th>
                    <th>Khách hàng</th>
                    <th>Thiết bị</th>
                    <th>Ghi chú trước đó</th>
                    <th>Thao tác</th>
                  </tr>
                </thead>
                <tbody>
                  {pendingOrders.map((order) => (
                    <tr key={order.order_id}>
                      <td>
                        <strong>{order.order_code}</strong>
                        <div style={{ fontSize: 11, color: 'var(--sasms-ink-500)' }}>
                          {formatVnd(order.total_amount)} · {formatDateTime(order.paid_at)}
                        </div>
                      </td>
                      <td>
                        <div>{order.customer_name || 'Chưa gắn khách hàng'}</div>
                        <small style={{ color: 'var(--sasms-ink-500)' }}>
                          {order.masked_customer_phone || '—'} · {order.customer_address || 'Chưa có địa chỉ'}
                        </small>
                      </td>
                      <td>
                        <span>{order.sold_device_count} thiết bị</span>
                        {order.requires_installation && (
                          <div style={{ marginTop: 4 }}>
                            <span className="sasms-pill sasms-pill--info">Yêu cầu lắp đặt</span>
                          </div>
                        )}
                      </td>
                      <td>
                        {order.previous_delivery_status === 'FAILED' ? (
                          <span className="sasms-pill sasms-pill--warn">Cần xếp lịch giao lại</span>
                        ) : (
                          <span>Chờ xếp lịch lần đầu</span>
                        )}
                      </td>
                      <td>
                        <button
                          type="button"
                          className="sasms-btn sasms-btn--primary"
                          onClick={(event) => openScheduleModal(order, event.currentTarget)}
                          disabled={technicians.length === 0}
                          title={technicians.length === 0 ? 'Chưa có kỹ thuật viên khả dụng tại cửa hàng' : undefined}
                        >
                          <TruckIcon size={15} />
                          <span>Lập lịch giao lắp</span>
                        </button>
                      </td>
                    </tr>
                  ))}
                </tbody>
              </table>
            </div>
          )}
        </div>
      )}

      <div style={{ display: 'grid', gap: 12 }}>
        <div className="sasms-panel__toolbar" style={{ alignItems: 'center' }}>
          <h3 className="sasms-section-title">Danh sách vận đơn ({deliveries.length})</h3>
          <select
            className="sasms-select"
            style={{ maxWidth: 220 }}
            value={statusFilter}
            onChange={(e) => setStatusFilter(e.target.value)}
            aria-label="Lọc trạng thái vận đơn"
          >
            <option value="">Tất cả trạng thái</option>
            <option value="ASSIGNED">Đã phân công</option>
            <option value="DELIVERED">Hoàn tất giao lắp</option>
            <option value="FAILED">Thất bại</option>
          </select>
        </div>

        {deliveries.length === 0 ? (
          <div className="sasms-empty">Chưa có vận đơn nào phù hợp điều kiện lọc.</div>
        ) : (
          <div className="sasms-table-wrap">
            <table className="sasms-table">
              <thead>
                <tr>
                  <th>Đơn hàng</th>
                  <th>Địa chỉ giao lắp</th>
                  <th>Khung giờ</th>
                  <th>Kỹ thuật viên</th>
                  <th>Trạng thái</th>
                  <th>Thao tác</th>
                </tr>
              </thead>
              <tbody>
                {deliveries.map((del) => {
                  const delInfo = translateDeliveryStatus(del.delivery_status)
                  const actionable = del.assignment_status === 'ASSIGNED'
                    && (del.delivery_status === 'ASSIGNED' || del.delivery_status === 'IN_TRANSIT')
                  return (
                    <tr key={del.delivery_id}>
                      <td>
                        <strong>{del.order_code}</strong>
                        <div style={{ fontSize: 11, color: 'var(--sasms-ink-500)' }}>
                          {del.customer_name || '—'} · {del.device_count} thiết bị
                        </div>
                      </td>
                      <td style={{ maxWidth: 220 }}>{del.address_snapshot}</td>
                      <td style={{ fontSize: 12 }}>
                        <div>Từ: {formatDateTime(del.scheduled_at)}</div>
                        <div>Đến: {formatDateTime(del.scheduled_end_at)}</div>
                      </td>
                      <td>{del.technician_name || '—'}</td>
                      <td>
                        <span className={`sasms-pill sasms-pill--${delInfo.tone}`}>{delInfo.label}</span>
                        {del.result_reference && (
                          <div style={{ fontSize: 11, color: 'var(--sasms-ink-500)', marginTop: 4 }}>
                            Biên bản: {del.result_reference}
                          </div>
                        )}
                      </td>
                      <td>
                        <div style={{ display: 'flex', gap: 6, flexWrap: 'wrap' }}>
                          <button type="button" className="sasms-btn" onClick={(event) => void openDetail(del.delivery_id, event.currentTarget)}>
                            Chi tiết
                          </button>
                          {actionable && (
                            <button
                              type="button"
                              className="sasms-btn sasms-btn--primary"
                              onClick={(event) => openResultModal(del, event.currentTarget)}
                            >
                              Ghi nhận kết quả
                            </button>
                          )}
                        </div>
                      </td>
                    </tr>
                  )
                })}
              </tbody>
            </table>
          </div>
        )}
      </div>

      {scheduleTarget && (
        <ModalOverlay className="sasms-modal-backdrop" label="Lập lịch giao lắp"
          onClose={() => setScheduleTarget(null)} returnFocus={dialogTriggerRef.current}>
          <form
            className="sasms-modal"
            onSubmit={submitSchedule}
          >
            <div className="sasms-panel__toolbar">
              <h3 style={{ margin: 0 }}>Lập lịch giao lắp · {scheduleTarget.order_code}</h3>
              <button type="button" className="sasms-btn" onClick={() => setScheduleTarget(null)} aria-label="Đóng" data-initial-focus>
                <CloseIcon size={16} />
              </button>
            </div>

            <div className="sasms-field">
              <label htmlFor="schedule-tech">Kỹ thuật viên phụ trách</label>
              <select
                id="schedule-tech"
                className="sasms-select"
                value={selectedTechId}
                onChange={(e) => setSelectedTechId(e.target.value)}
              >
                {technicians.map((tech) => (
                  <option key={tech.id} value={tech.id}>
                    {tech.full_name} ({tech.active_assignments} ca đang nhận)
                  </option>
                ))}
              </select>
            </div>

            <div className="sasms-field">
              <label htmlFor="schedule-start">Bắt đầu giao lắp</label>
              <input
                id="schedule-start"
                type="datetime-local"
                className="sasms-input"
                value={startLocal}
                onChange={(e) => setStartLocal(e.target.value)}
                required
              />
            </div>

            <div className="sasms-field">
              <label htmlFor="schedule-end">Dự kiến kết thúc (kiểm tra đệm 30 phút)</label>
              <input
                id="schedule-end"
                type="datetime-local"
                className="sasms-input"
                value={endLocal}
                onChange={(e) => setEndLocal(e.target.value)}
                required
              />
            </div>

            <div className="sasms-field">
              <label htmlFor="schedule-address">Địa chỉ giao nhận & lắp đặt</label>
              <textarea
                id="schedule-address"
                className="sasms-textarea"
                value={addressInput}
                onChange={(e) => setAddressInput(e.target.value)}
                maxLength={2000}
                required
              />
            </div>

            {modalError && (
              <div className="sasms-banner sasms-banner--danger" role="alert">
                <AlertCircleIcon size={17} />
                <span>{modalError}</span>
              </div>
            )}

            <div style={{ display: 'flex', justifyContent: 'flex-end', gap: 8 }}>
              <button type="button" className="sasms-btn" onClick={() => setScheduleTarget(null)}>
                Hủy
              </button>
              <button type="submit" className="sasms-btn sasms-btn--primary" disabled={busy}>
                {busy ? 'Đang xếp lịch...' : 'Xác nhận phân công'}
              </button>
            </div>
          </form>
        </ModalOverlay>
      )}

      {resultTarget && (
        <ModalOverlay className="sasms-modal-backdrop" label="Ghi nhận kết quả giao lắp"
          onClose={() => setResultTarget(null)} returnFocus={dialogTriggerRef.current}>
          <form
            className="sasms-modal"
            onSubmit={submitResult}
          >
            <div className="sasms-panel__toolbar">
              <h3 style={{ margin: 0 }}>Kết quả bàn giao · {resultTarget.order_code}</h3>
              <button type="button" className="sasms-btn" onClick={() => setResultTarget(null)} aria-label="Đóng" data-initial-focus>
                <CloseIcon size={16} />
              </button>
            </div>

            <div className="sasms-field">
              <label htmlFor="delivery-outcome">Kết quả thực hiện</label>
              <select
                id="delivery-outcome"
                className="sasms-select"
                value={resultOutcome}
                onChange={(e) => setResultOutcome(e.target.value)}
              >
                <option value="COMPLETED">Hoàn tất giao hàng & lắp đặt (COMPLETED)</option>
                <option value="FAILED">Giao lắp không thành công (FAILED)</option>
              </select>
            </div>

            <div className="sasms-field">
              <label htmlFor="delivery-evidence">Mã biên bản / minh chứng bàn giao</label>
              <textarea
                id="delivery-evidence"
                className="sasms-textarea"
                value={evidenceInput}
                onChange={(e) => setEvidenceInput(e.target.value)}
                placeholder="Ví dụ: BB-LAPDAT-2026-001 · Khách hàng đã ký nghiệm thu..."
                maxLength={2000}
                required
              />
            </div>

            {modalError && (
              <div className="sasms-banner sasms-banner--danger" role="alert">
                <AlertCircleIcon size={17} />
                <span>{modalError}</span>
              </div>
            )}

            <div style={{ display: 'flex', justifyContent: 'flex-end', gap: 8 }}>
              <button type="button" className="sasms-btn" onClick={() => setResultTarget(null)}>
                Đóng
              </button>
              <button type="submit" className="sasms-btn sasms-btn--primary" disabled={busy}>
                {busy ? 'Đang lưu...' : 'Lưu kết quả'}
              </button>
            </div>
          </form>
        </ModalOverlay>
      )}

      {detailData && (
        <ModalOverlay className="sasms-drawer-backdrop" label="Chi tiết vận đơn"
          onClose={() => setDetailData(null)} returnFocus={dialogTriggerRef.current}>
          <div className="sasms-drawer">
            <header className="sasms-drawer__head">
              <div>
                <div style={{ fontSize: 12, color: 'var(--sasms-ink-500)' }}>Vận đơn của {detailData.delivery.order_code}</div>
                <h3>{detailData.delivery.customer_name || 'Khách hàng'}</h3>
              </div>
              <button type="button" className="sasms-btn" onClick={() => setDetailData(null)} aria-label="Đóng" data-initial-focus>
                <CloseIcon size={16} />
              </button>
            </header>
            <div className="sasms-drawer__body">
              <div>
                <h4 className="sasms-section-title" style={{ marginBottom: 8 }}>Thiết bị giao lắp</h4>
                <ul className="sasms-list-compact">
                  {detailData.devices.map((d) => (
                    <li key={d.device_id}>
                      <div>
                        <strong>{d.product_name}</strong>
                        <div style={{ fontSize: 12, color: 'var(--sasms-ink-500)' }}>
                          {d.sku} · <code>{d.masked_serial}</code>
                        </div>
                      </div>
                      <span className="sasms-pill">
                        {d.requires_installation ? 'Cần lắp đặt' : 'Giao tiêu chuẩn'}
                      </span>
                    </li>
                  ))}
                </ul>
              </div>
              <div>
                <h4 className="sasms-section-title" style={{ marginBottom: 8 }}>Nhật ký điều phối</h4>
                <ul className="sasms-list-compact">
                  {detailData.timeline.map((ev) => (
                    <li key={`${ev.source}-${ev.id}`}>
                      <div>
                        <strong>{ev.event_type}</strong>
                        <div style={{ fontSize: 11, color: 'var(--sasms-ink-500)' }}>{ev.source}</div>
                      </div>
                      <small>{formatDateTime(ev.occurred_at)}</small>
                    </li>
                  ))}
                </ul>
              </div>
            </div>
          </div>
        </ModalOverlay>
      )}
    </section>
  )
}
