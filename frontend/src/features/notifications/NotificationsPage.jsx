import { useCallback, useEffect, useRef, useState } from 'react'
import {
  loadSmsOutbox,
  requeueSmsNotification,
  translateSmsEventType,
} from './notificationsApi.js'
import { classifyApiError } from '../../shared/api/errorClassifier.js'
import { formatDateTime, translateSmsStatus } from '../../shared/utils/formatters.js'
import {
  AlertCircleIcon,
  CheckCircleIcon,
  InfoIcon,
  RefreshIcon,
} from '../../shared/components/Icons.jsx'
import '../../shared/styles/workspaceComponents.css'

export default function NotificationsPage({ accessToken, storeId }) {
  const [statusFilter, setStatusFilter] = useState('')
  const [outbox, setOutbox] = useState({
    smsMode: 'DISABLED',
    providerConfigured: false,
    simulationNotice: '',
    items: [],
  })
  const [loading, setLoading] = useState(false)
  const [errorMsg, setErrorMsg] = useState('')
  const [noticeMsg, setNoticeMsg] = useState('')
  const [busyEventId, setBusyEventId] = useState(null)

  const controllerRef = useRef(null)

  const fetchOutbox = useCallback(async () => {
    if (!accessToken) {
      setErrorMsg('Cần đăng nhập với quyền theo dõi giao nhận hoặc bảo hành để xem hàng đợi SMS.')
      return
    }
    controllerRef.current?.abort()
    const controller = new AbortController()
    controllerRef.current = controller
    setLoading(true)
    setErrorMsg('')
    try {
      const data = await loadSmsOutbox({
        accessToken,
        storeId,
        status: statusFilter,
        signal: controller.signal,
      })
      if (controller.signal.aborted) return
      setOutbox(data)
    } catch (error) {
      if (controller.signal.aborted) return
      setErrorMsg(classifyApiError(error, 'Không tải được hàng đợi thông báo SMS.').message)
    } finally {
      if (!controller.signal.aborted) setLoading(false)
    }
  }, [accessToken, storeId, statusFilter])

  useEffect(() => {
    void fetchOutbox()
    return () => controllerRef.current?.abort()
  }, [fetchOutbox])

  async function handleRequeue(item) {
    setBusyEventId(item.id)
    setErrorMsg('')
    setNoticeMsg('')
    try {
      const res = await requeueSmsNotification({ accessToken, eventId: item.id })
      setNoticeMsg(res.message || 'Đã đưa thông báo vào hàng đợi gửi lại.')
      await fetchOutbox()
    } catch (error) {
      setErrorMsg(classifyApiError(error, 'Không thể gửi lại thông báo này.').message)
    } finally {
      setBusyEventId(null)
    }
  }

  return (
    <section className="sasms-panel" aria-label="Thông báo SMS">
      <header className="sasms-panel__toolbar">
        <div className="sasms-panel__title-block">
          <h2>Giám sát Thông báo SMS</h2>
          <p>Theo dõi hàng đợi tin nhắn kích hoạt bảo hành và lịch giao lắp (số điện thoại được che theo quy tắc bảo mật).</p>
        </div>
        <div className="sasms-panel__controls">
          <span className={`sasms-pill ${outbox.providerConfigured ? 'sasms-pill--success' : 'sasms-pill--warn'}`}>
            Chế độ SMS: {outbox.smsMode}
          </span>
          <select
            className="sasms-select"
            style={{ width: 200 }}
            value={statusFilter}
            onChange={(e) => setStatusFilter(e.target.value)}
            aria-label="Lọc trạng thái SMS"
          >
            <option value="">Tất cả trạng thái</option>
            <option value="QUEUED">Đang chờ gửi (QUEUED)</option>
            <option value="MOCK_ACCEPTED">Mô phỏng (MOCK_ACCEPTED)</option>
            <option value="FAILED">Thất bại (FAILED)</option>
            <option value="ACCEPTED">Đã tiếp nhận (ACCEPTED)</option>
            <option value="UNKNOWN">Chờ đối soát (UNKNOWN)</option>
          </select>
          <button type="button" className="sasms-btn" onClick={() => void fetchOutbox()} disabled={loading}>
            <RefreshIcon size={15} />
            <span>Làm mới</span>
          </button>
        </div>
      </header>

      <div className={`sasms-banner ${outbox.providerConfigured ? 'sasms-banner--info' : 'sasms-banner--warn'}`} role="note">
        <InfoIcon size={18} />
        <span>
          {outbox.simulationNotice ||
            'Hệ thống đang chạy ở chế độ nội bộ hoặc mô phỏng — không gửi tin nhắn thật tới thuê bao di động.'}
        </span>
      </div>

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

      {outbox.items.length === 0 ? (
        <div className="sasms-empty">
          Chưa có sự kiện thông báo SMS nào trong hàng đợi cho bộ lọc hiện tại.
        </div>
      ) : (
        <div className="sasms-table-wrap">
          <table className="sasms-table">
            <thead>
              <tr>
                <th>Loại sự kiện</th>
                <th>Đơn hàng</th>
                <th>Số nhận (đã che)</th>
                <th>Trạng thái gửi</th>
                <th>Số lần thử</th>
                <th>Mã tham chiếu / Lỗi</th>
                <th>Thao tác</th>
              </tr>
            </thead>
            <tbody>
              {outbox.items.map((item) => {
                const statusInfo = translateSmsStatus(item.notification_status)
                return (
                  <tr key={item.id}>
                    <td>
                      <strong>{translateSmsEventType(item.event_type)}</strong>
                      <div style={{ fontSize: 11, color: 'var(--sasms-ink-500)' }}>
                        {formatDateTime(item.created_at)}
                      </div>
                    </td>
                    <td>{item.order_code || '—'}</td>
                    <td><code>{item.masked_destination || '—'}</code></td>
                    <td>
                      <span className={`sasms-pill sasms-pill--${statusInfo.tone}`}>{statusInfo.label}</span>
                    </td>
                    <td>{item.attempts} / {item.max_attempts}</td>
                    <td style={{ fontSize: 12 }}>
                      {item.provider_reference && <div>Ref: <code>{item.provider_reference}</code></div>}
                      {item.error_code && <div style={{ color: 'var(--sasms-danger-text)' }}>Lỗi: {item.error_code}</div>}
                      {!item.provider_reference && !item.error_code && '—'}
                    </td>
                    <td>
                      {item.can_requeue ? (
                        <button
                          type="button"
                          className="sasms-btn sasms-btn--primary"
                          disabled={busyEventId === item.id}
                          onClick={() => void handleRequeue(item)}
                        >
                          {busyEventId === item.id ? 'Đang gửi lại...' : 'Gửi lại'}
                        </button>
                      ) : (
                        <span style={{ fontSize: 12, color: 'var(--sasms-ink-500)' }}>
                          {item.notification_status === 'FAILED' && item.attempts >= item.max_attempts
                            ? 'Đã hết lượt thử'
                            : '—'}
                        </span>
                      )}
                    </td>
                  </tr>
                )
              })}
            </tbody>
          </table>
        </div>
      )}
    </section>
  )
}
