import { useCallback, useEffect, useRef, useState } from 'react'
import {
  activateDeviceWarranty,
  loadWarrantyOverview,
  translateWarrantyBlocker,
} from './warrantyApi.js'
import { classifyApiError } from '../../shared/api/errorClassifier.js'
import { formatDateOnly, formatDateTime, translateSmsStatus } from '../../shared/utils/formatters.js'
import {
  AlertCircleIcon,
  CheckCircleIcon,
  InfoIcon,
  RefreshIcon,
  SearchIcon,
  ShieldCheckIcon,
} from '../../shared/components/Icons.jsx'
import '../../shared/styles/workspaceComponents.css'

export default function WarrantyPage({ accessToken, storeId }) {
  const [query, setQuery] = useState('')
  const [overview, setOverview] = useState({ warranties: [], soldDevices: [], claims: [], policies: [] })
  const [loading, setLoading] = useState(false)
  const [errorMsg, setErrorMsg] = useState('')
  const [noticeMsg, setNoticeMsg] = useState('')
  const [busyDeviceId, setBusyDeviceId] = useState(null)

  const controllerRef = useRef(null)

  const fetchOverview = useCallback(async () => {
    if (!accessToken) {
      setErrorMsg('Cần đăng nhập với quyền quản lý bảo hành để xem dữ liệu.')
      return
    }
    controllerRef.current?.abort()
    const controller = new AbortController()
    controllerRef.current = controller
    setLoading(true)
    setErrorMsg('')
    try {
      const data = await loadWarrantyOverview({
        accessToken,
        storeId,
        query,
        signal: controller.signal,
      })
      if (controller.signal.aborted) return
      setOverview(data)
    } catch (error) {
      if (controller.signal.aborted) return
      setErrorMsg(classifyApiError(error, 'Không tải được dữ liệu bảo hành.').message)
    } finally {
      if (!controller.signal.aborted) setLoading(false)
    }
  }, [accessToken, storeId, query])

  useEffect(() => {
    void fetchOverview()
    return () => controllerRef.current?.abort()
  }, [fetchOverview])

  async function handleActivate(device) {
    setBusyDeviceId(device.device_id)
    setErrorMsg('')
    setNoticeMsg('')
    try {
      const res = await activateDeviceWarranty({
        accessToken,
        deviceId: device.device_id,
      })
      setNoticeMsg(
        res.message || `Đã kích hoạt bảo hành cho thiết bị ${device.sku} (${device.masked_serial}).`,
      )
      await fetchOverview()
    } catch (error) {
      setErrorMsg(classifyApiError(error, 'Không thể kích hoạt bảo hành cho thiết bị này.').message)
    } finally {
      setBusyDeviceId(null)
    }
  }

  return (
    <section className="sasms-panel" aria-label="Quản lý bảo hành">
      <header className="sasms-panel__toolbar">
        <div className="sasms-panel__title-block">
          <h2>Quản lý Bảo hành Điện tử</h2>
          <p>Kiểm tra điều kiện kích hoạt bảo hành thiết bị đã bán, hồ sơ hiệu lực và theo dõi yêu cầu bảo hành.</p>
        </div>
        <div className="sasms-panel__controls">
          <button type="button" className="sasms-btn" onClick={() => void fetchOverview()} disabled={loading}>
            <RefreshIcon size={15} />
            <span>Làm mới</span>
          </button>
        </div>
      </header>

      <div className="sasms-banner sasms-banner--info" role="note">
        <InfoIcon size={18} />
        <div>
          <strong>Chính sách bảo hành hiện hành: </strong>
          {overview.policies.length > 0
            ? overview.policies.map((p) => `${p.name} (${p.duration_months} tháng)`).join(' · ')
            : 'Tiêu chuẩn 12 tháng'}
          . Sản phẩm không yêu cầu lắp đặt tính từ thời điểm thanh toán; sản phẩm có lắp đặt tính từ thời điểm hoàn
          tất lắp đặt. Các đề xuất điều chỉnh thời hạn theo từng sản phẩm (như 24 tháng) hiện đang chờ phê duyệt.
        </div>
      </div>

      <form
        className="sasms-filter-bar"
        onSubmit={(e) => {
          e.preventDefault()
          void fetchOverview()
        }}
      >
        <input
          type="search"
          className="sasms-input"
          value={query}
          onChange={(e) => setQuery(e.target.value)}
          placeholder="Tìm theo mã đơn, SKU sản phẩm hoặc tên khách hàng..."
          aria-label="Tìm bảo hành"
        />
        <button type="submit" className="sasms-btn sasms-btn--primary" disabled={loading}>
          <SearchIcon size={15} />
          <span>Tìm kiếm</span>
        </button>
      </form>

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

      <div style={{ display: 'grid', gap: 12 }}>
        <h3 className="sasms-section-title">Thiết bị đã bán & Điều kiện kích hoạt ({overview.soldDevices.length})</h3>
        {overview.soldDevices.length === 0 ? (
          <div className="sasms-empty">Chưa có thiết bị đã bán nào trong phạm vi lọc.</div>
        ) : (
          <div className="sasms-table-wrap">
            <table className="sasms-table">
              <thead>
                <tr>
                  <th>Thiết bị</th>
                  <th>Đơn hàng</th>
                  <th>Khách hàng</th>
                  <th>Lắp đặt</th>
                  <th>Điều kiện & Chính sách</th>
                  <th>Thao tác</th>
                </tr>
              </thead>
              <tbody>
                {overview.soldDevices.map((dev) => {
                  const alreadyActivated = Boolean(dev.existing_warranty_id)
                  return (
                    <tr key={dev.device_id}>
                      <td>
                        <strong>{dev.product_name}</strong>
                        <div style={{ fontSize: 12, color: 'var(--sasms-ink-500)' }}>
                          {dev.sku} · <code>{dev.masked_serial}</code>
                        </div>
                      </td>
                      <td>
                        <strong>{dev.order_code}</strong>
                        <div style={{ fontSize: 11, color: 'var(--sasms-ink-500)' }}>
                          {dev.order_channel} · {formatDateTime(dev.sold_at)}
                        </div>
                      </td>
                      <td>{dev.customer_name || <span style={{ color: 'var(--sasms-danger-text)' }}>Chưa gắn khách hàng</span>}</td>
                      <td>
                        {dev.requires_installation ? (
                          <div>
                            <span className={`sasms-pill ${dev.installation_completed_at ? 'sasms-pill--success' : 'sasms-pill--warn'}`}>
                              {dev.installation_completed_at ? 'Đã hoàn tất lắp đặt' : 'Cần lắp đặt'}
                            </span>
                            {dev.delivery_status && (
                              <div style={{ fontSize: 11, color: 'var(--sasms-ink-500)', marginTop: 4 }}>
                                Vận đơn: {dev.delivery_status}
                              </div>
                            )}
                          </div>
                        ) : (
                          <span className="sasms-pill">Không cần lắp đặt</span>
                        )}
                      </td>
                      <td>
                        {alreadyActivated ? (
                          <span className="sasms-pill sasms-pill--success">Đã kích hoạt ({dev.existing_warranty_status})</span>
                        ) : dev.eligible_for_activation ? (
                          <span className="sasms-pill sasms-pill--info">Đủ điều kiện kích hoạt 12 tháng</span>
                        ) : (
                          <div style={{ display: 'grid', gap: 4 }}>
                            {dev.blockers.map((blocker) => (
                              <span key={blocker} className="sasms-pill sasms-pill--danger">
                                {translateWarrantyBlocker(blocker)}
                              </span>
                            ))}
                          </div>
                        )}
                        {dev.policy_mismatch_note && (
                          <div style={{ fontSize: 11, color: 'var(--sasms-warn-text)', marginTop: 4 }}>
                            {dev.policy_mismatch_note}
                          </div>
                        )}
                      </td>
                      <td>
                        {alreadyActivated ? (
                          <span style={{ fontSize: 12, color: 'var(--sasms-ink-500)' }}>Đang hiệu lực</span>
                        ) : (
                          <button
                            type="button"
                            className="sasms-btn sasms-btn--primary"
                            disabled={!dev.eligible_for_activation || busyDeviceId === dev.device_id}
                            onClick={() => void handleActivate(dev)}
                            title={
                              dev.eligible_for_activation
                                ? 'Kích hoạt bảo hành chính thức'
                                : 'Thiết bị chưa đáp ứng đủ điều kiện bắt buộc'
                            }
                          >
                            <ShieldCheckIcon size={15} />
                            <span>{busyDeviceId === dev.device_id ? 'Đang xử lý...' : 'Kích hoạt bảo hành'}</span>
                          </button>
                        )}
                      </td>
                    </tr>
                  )
                })}
              </tbody>
            </table>
          </div>
        )}
      </div>

      <div style={{ display: 'grid', gap: 12 }}>
        <h3 className="sasms-section-title">Hồ sơ bảo hành đã kích hoạt ({overview.warranties.length})</h3>
        {overview.warranties.length === 0 ? (
          <div className="sasms-empty">Chưa có thiết bị nào được kích hoạt bảo hành.</div>
        ) : (
          <div className="sasms-table-wrap">
            <table className="sasms-table">
              <thead>
                <tr>
                  <th>Sản phẩm / Serial</th>
                  <th>Khách hàng</th>
                  <th>Chính sách</th>
                  <th>Hiệu lực</th>
                  <th>Thông báo SMS</th>
                </tr>
              </thead>
              <tbody>
                {overview.warranties.map((w) => {
                  const smsInfo = translateSmsStatus(w.sms_status)
                  return (
                    <tr key={w.warranty_id}>
                      <td>
                        <strong>{w.product_name}</strong>
                        <div style={{ fontSize: 12, color: 'var(--sasms-ink-500)' }}>
                          {w.sku} · <code>{w.masked_serial}</code> · Đơn {w.order_code}
                        </div>
                      </td>
                      <td>
                        <div>{w.customer_name}</div>
                        <small style={{ color: 'var(--sasms-ink-500)' }}>{w.masked_customer_phone || '—'}</small>
                      </td>
                      <td>
                        <strong>{w.policy_code}</strong> ({w.policy_duration_months} tháng)
                        <div style={{ fontSize: 11, color: 'var(--sasms-ink-500)' }}>
                          Mốc tính: {w.activation_basis === 'INSTALLATION_COMPLETED' ? 'Hoàn tất lắp đặt' : 'Đã thanh toán'}
                        </div>
                      </td>
                      <td>
                        {formatDateOnly(w.starts_on)} → {formatDateOnly(w.ends_on)}
                        <div style={{ marginTop: 4 }}>
                          <span className="sasms-pill sasms-pill--success">{w.status}</span>
                        </div>
                      </td>
                      <td>
                        <span className={`sasms-pill sasms-pill--${smsInfo.tone}`}>{smsInfo.label}</span>
                      </td>
                    </tr>
                  )
                })}
              </tbody>
            </table>
          </div>
        )}
      </div>

      <div style={{ display: 'grid', gap: 12 }}>
        <h3 className="sasms-section-title">Yêu cầu xử lý bảo hành (Chỉ xem)</h3>
        {overview.claims.length === 0 ? (
          <div className="sasms-empty">
            Chưa phát sinh phiếu tiếp nhận khiếu nại bảo hành nào. Quy trình tạo phiếu bảo hành trực tiếp thuộc giai đoạn mở rộng tiếp theo.
          </div>
        ) : (
          <div className="sasms-table-wrap">
            <table className="sasms-table">
              <thead>
                <tr>
                  <th>Mã phiếu</th>
                  <th>Thiết bị</th>
                  <th>Mô tả</th>
                  <th>Trạng thái</th>
                  <th>Ngày mở</th>
                </tr>
              </thead>
              <tbody>
                {overview.claims.map((claim) => (
                  <tr key={claim.id}>
                    <td><code>{claim.code}</code></td>
                    <td>{claim.device_sku} · {claim.masked_serial}</td>
                    <td>{claim.description}</td>
                    <td><span className="sasms-pill">{claim.status}</span></td>
                    <td>{formatDateTime(claim.opened_at)}</td>
                  </tr>
                ))}
              </tbody>
            </table>
          </div>
        )}
      </div>
    </section>
  )
}
