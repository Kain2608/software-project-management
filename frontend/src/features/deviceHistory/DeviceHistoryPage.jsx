import { useCallback, useEffect, useRef, useState } from 'react'
import { classifyHistoryError, loadDeviceHistory } from './deviceHistoryApi.js'
import { maskDeviceSerial } from '../qr/qrPayload.js'
import {
  AlertCircleIcon,
  ArrowRightIcon,
  BarcodeIcon,
  EyeIcon,
  EyeOffIcon,
  HistoryClockIcon,
  QrScanIcon,
  SearchIcon,
} from '../../shared/components/Icons.jsx'
import './deviceHistory.css'

const STATUS_META = {
  IN_STOCK: { label: 'Khả dụng trong kho', tone: 'success' },
  AVAILABLE: { label: 'Khả dụng trong kho', tone: 'success' },
  RESERVED: { label: 'Đang giữ cho đơn hàng', tone: 'warn' },
  SOLD: { label: 'Đã bán cho khách', tone: 'info' },
  RETURN_INSPECTION: { label: 'Đang kiểm tra đổi trả', tone: 'warn' },
  QUARANTINED: { label: 'Tạm cách ly kỹ thuật', tone: 'danger' },
  WARRANTY: { label: 'Đang xử lý bảo hành', tone: 'info' },
  EXCHANGED_OUT: { label: 'Đã cấp thay thế', tone: 'info' },
  SCRAPPED: { label: 'Đã thanh lý', tone: 'danger' },
}

const SOURCE_LABELS = {
  INVENTORY: 'Kho hàng',
  RETURN: 'Đổi trả',
  DELIVERY: 'Giao lắp',
  WARRANTY: 'Bảo hành',
}

const EVENT_STATE_LABELS = {
  ACTIVE: 'Đang hiệu lực',
  EXPIRED: 'Đã hết hạn',
  VOID: 'Hết hiệu lực',
  COMPLETED: 'Hoàn tất',
  ASSIGNED: 'Đã phân công',
  IN_TRANSIT: 'Đang vận chuyển',
  DELIVERED: 'Đã bàn giao',
  FAILED: 'Chưa thành công',
  REQUESTED: 'Đã tiếp nhận',
  APPROVED: 'Đã phê duyệt',
  REJECTED: 'Đã từ chối',
  PLANNED: 'Đã lên lịch',
}

function formatEventType(type, source) {
  if (type === 'RECEIVE' || type === 'IMPORT' || type === 'INBOUND') return 'Nhập kho thiết bị'
  if (type === 'RESERVE') return 'Giữ hàng tại quầy POS'
  if (type === 'SALE' || type === 'SOLD') return 'Xuất bán hoàn tất'
  if (type?.startsWith('RETURN_')) return 'Yêu cầu / Xử lý đổi trả'
  if (type?.startsWith('DELIVERY_')) return 'Điều phối & Giao lắp'
  if (type?.startsWith('WARRANTY_')) return 'Kích hoạt / Xử lý bảo hành'
  return `${type || 'Sự kiện'} (${SOURCE_LABELS[source] || source || 'Hệ thống'})`
}

function translateEventState(state) {
  if (!state) return null
  return EVENT_STATE_LABELS[String(state).toUpperCase()] || state
}

const ERROR_TEXT = {
  auth: 'Phiên đăng nhập không hợp lệ hoặc đã hết hạn.',
  forbidden: 'Tài khoản không có quyền xem lịch sử thiết bị này.',
  'not-found': 'Không tìm thấy thiết bị trong phạm vi cửa hàng được cấp.',
  error: 'Không thể tải lịch sử thiết bị. Vui lòng kiểm tra mã thiết bị hoặc kết nối máy chủ.',
}

export default function DeviceHistoryPage({
  accessToken,
  initialDeviceId = '',
  onOpenQrLookup = null,
}) {
  const [deviceId, setDeviceId] = useState(initialDeviceId || '')
  const [result, setResult] = useState(null)
  const [status, setStatus] = useState('idle') // 'idle' | 'loading' | 'success' | 'error'
  const [message, setMessage] = useState('')
  const [showFullSerial, setShowFullSerial] = useState(false)
  const request = useRef(null)

  const fetchHistory = useCallback(
    async (targetId) => {
      const trimmed = targetId.trim()
      if (!trimmed) {
        setStatus('error')
        setMessage('Vui lòng nhập mã thiết bị cần tra cứu.')
        return
      }
      request.current?.abort()
      const controller = new AbortController()
      request.current = controller
      setStatus('loading')
      setMessage('Đang tải dòng thời gian thiết bị…')
      setResult(null)
      try {
        const data = await loadDeviceHistory({
          deviceId: trimmed,
          accessToken,
          signal: controller.signal,
        })
        if (!controller.signal.aborted) {
          setResult(data)
          setStatus('success')
          setMessage('')
        }
      } catch (error) {
        if (!controller.signal.aborted) {
          const category = classifyHistoryError(error)
          setStatus('error')
          setMessage(ERROR_TEXT[category] || ERROR_TEXT.error)
        }
      }
    },
    [accessToken],
  )

  useEffect(() => {
    request.current?.abort()
    setResult(null)
    setStatus('idle')
    setMessage('')
    setShowFullSerial(false)
  }, [accessToken])

  useEffect(() => {
    if (initialDeviceId && accessToken) {
      setDeviceId(initialDeviceId)
      void fetchHistory(initialDeviceId)
    }
  }, [initialDeviceId, accessToken, fetchHistory])

  useEffect(() => () => request.current?.abort(), [])

  function submit(event) {
    event.preventDefault()
    void fetchHistory(deviceId)
  }

  const badge = result
    ? STATUS_META[result.status] || { label: result.status, tone: 'neutral' }
    : null

  return (
    <section className="history-page" aria-labelledby="history-page-title">
      <div className="history-page__header">
        <div>
          <h2 id="history-page-title">Lịch sử vòng đời thiết bị</h2>
          <p>
            Tra cứu theo dõi chuỗi sự kiện nhập kho, giữ hàng, xuất bán, giao lắp và bảo hành theo phạm vi cửa hàng.
          </p>
        </div>
        {typeof onOpenQrLookup === 'function' && (
          <button
            type="button"
            className="history-qr-shortcut"
            onClick={onOpenQrLookup}
          >
            <QrScanIcon size={16} />
            <span>Mở Quét QR để chọn thiết bị</span>
            <ArrowRightIcon size={14} />
          </button>
        )}
      </div>

      <form className="history-page__search" onSubmit={submit} role="search">
        <div className="history-page__input-wrap">
          <SearchIcon size={17} />
          <label htmlFor="history-device-id" className="sr-only">
            Mã định danh thiết bị
          </label>
          <input
            id="history-device-id"
            value={deviceId}
            onChange={(e) => setDeviceId(e.target.value)}
            placeholder="Nhập mã thiết bị cần tra cứu (hoặc mở từ mục Quét QR)…"
            aria-label="Mã thiết bị"
          />
        </div>
        <button type="submit" disabled={!accessToken || status === 'loading'}>
          {status === 'loading' ? 'Đang tải…' : 'Tra cứu lịch sử'}
        </button>
      </form>

      {!accessToken && (
        <div className="sasms-banner sasms-banner--warn" role="status">
          <AlertCircleIcon size={17} />
          <span>Cần phiên đăng nhập hợp lệ để tra cứu lịch sử thiết bị.</span>
        </div>
      )}

      {status === 'loading' && (
        <div className="history-skeletons" aria-hidden="true">
          <div className="sasms-skeleton" style={{ height: 96 }} />
          <div className="sasms-skeleton" style={{ height: 58 }} />
          <div className="sasms-skeleton" style={{ height: 58 }} />
        </div>
      )}

      {status === 'error' && message && (
        <div className="sasms-banner sasms-banner--danger" role="alert">
          <AlertCircleIcon size={17} />
          <span>{message}</span>
        </div>
      )}

      {status === 'idle' && accessToken && !result && (
        <div className="history-guide-box">
          <div className="history-guide-box__head">
            <HistoryClockIcon size={22} />
            <div>
              <strong>Hướng dẫn tra cứu nhanh lịch sử thiết bị</strong>
              <p>Thực hiện một trong hai cách dưới đây để xem dòng thời gian chi tiết của từng máy.</p>
            </div>
          </div>
          <div className="history-guide-steps">
            <article>
              <span>Bước 1</span>
              <strong>Quét tem QR thiết bị</strong>
              <p>Chuyển sang mục Quét QR &amp; Bảo hành, quét mã trên máy hoặc hóa đơn rồi chọn “Xem chi tiết vòng đời thiết bị”.</p>
            </article>
            <article>
              <span>Bước 2</span>
              <strong>Hoặc nhập mã thiết bị</strong>
              <p>Dán mã thiết bị vào ô tìm kiếm phía trên và nhấn “Tra cứu lịch sử”.</p>
            </article>
            <article>
              <span>Bước 3</span>
              <strong>Đối soát trạng thái thực</strong>
              <p>Hệ thống chỉ hiển thị các sự kiện trong phạm vi quyền của cửa hàng và vai trò hiện tại.</p>
            </article>
          </div>
        </div>
      )}

      {result && (
        <div className="history-result">
          <div className="history-device">
            <div className="history-device__head">
              <div>
                <small className="history-device__kicker">Hồ sơ thiết bị</small>
                <strong>{result.product_name}</strong>
              </div>
              {badge && <span className={`sasms-badge sasms-badge--${badge.tone}`}>{badge.label}</span>}
            </div>

            <dl className="history-device__grid">
              <div>
                <dt>Mã sản phẩm (SKU)</dt>
                <dd><code>{result.sku}</code></dd>
              </div>
              <div>
                <dt>Số Serial (bảo mật)</dt>
                <dd className="history-serial-cell">
                  <code>
                    <BarcodeIcon size={13} />{' '}
                    {showFullSerial ? result.serial : maskDeviceSerial(result.serial)}
                  </code>
                  {result.serial && (
                    <button
                      type="button"
                      className="history-serial-toggle"
                      onClick={() => setShowFullSerial((prev) => !prev)}
                      aria-label={showFullSerial ? 'Che số Serial' : 'Hiện đầy đủ Serial'}
                    >
                      {showFullSerial ? <EyeOffIcon size={13} /> : <EyeIcon size={13} />}
                      <span>{showFullSerial ? 'Che' : 'Hiện'}</span>
                    </button>
                  )}
                </dd>
              </div>
              {result.imei && (
                <div>
                  <dt>Số IMEI (bảo mật)</dt>
                  <dd><code>{showFullSerial ? result.imei : maskDeviceSerial(result.imei)}</code></dd>
                </div>
              )}
              <div>
                <dt>Ngày mua ghi nhận</dt>
                <dd>
                  {(() => {
                    const saleEvt = result.events?.find((e) => e?.type === 'SALE' || e?.type === 'SOLD')
                    if (saleEvt?.occurred_at) {
                      return new Date(saleEvt.occurred_at).toLocaleString('vi-VN', {
                        timeZone: 'Asia/Ho_Chi_Minh',
                      })
                    }
                    return result.status === 'SOLD' ? 'Đã bán (chưa rõ mốc giờ)' : 'Chưa phát sinh giao dịch bán'
                  })()}
                </dd>
              </div>
              <div>
                <dt>Sự kiện ghi nhận</dt>
                <dd className="tabular-nums">{result.events.length} mốc</dd>
              </div>
            </dl>
          </div>

          {result.events.length === 0 ? (
            <div className="history-empty-guide">
              <strong>Chưa có sự kiện vòng đời</strong>
              <span>Thiết bị này chưa phát sinh sự kiện nào trong phạm vi dữ liệu được phép xem.</span>
            </div>
          ) : (
            <ol className="history-timeline" aria-label="Dòng thời gian sự kiện thiết bị">
              {result.events.map((evt) => {
                const stateLabel = translateEventState(evt.state)
                return (
                  <li key={`${evt.source}-${evt.event_id}`} className="history-timeline__item">
                    <span className="history-timeline__dot" aria-hidden="true" />
                    <div className="history-timeline__content">
                      <div className="history-timeline__top">
                        <strong>{formatEventType(evt.type, evt.source)}</strong>
                        <time>{new Date(evt.occurred_at).toLocaleString('vi-VN', { timeZone: 'Asia/Ho_Chi_Minh' })}</time>
                      </div>
                      <div className="history-timeline__sub">
                        <span className="sasms-badge sasms-badge--neutral">
                          {SOURCE_LABELS[evt.source] || evt.source}
                        </span>
                        {stateLabel && (
                          <span className="history-timeline__state">Trạng thái: {stateLabel}</span>
                        )}
                      </div>
                    </div>
                  </li>
                )
              })}
            </ol>
          )}
        </div>
      )}
    </section>
  )
}
