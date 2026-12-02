import { BrowserQRCodeReader } from '@zxing/browser'
import { useCallback, useEffect, useRef, useState } from 'react'

import {
  classifyLookupError,
  createLatestQrLookupGate,
  createQrLookupContext,
  isQrLookupRequestCurrent,
  lookupQrDevice,
} from './qrApi.js'
import { abbreviateQrToken, maskDeviceSerial, validateQrPayload } from './qrPayload.js'
import { loadDeviceHistory } from '../deviceHistory/deviceHistoryApi.js'
import { httpClient } from '../../shared/api/httpClient.js'
import {
  AlertCircleIcon,
  ArrowRightIcon,
  CameraIcon,
  CameraOffIcon,
  CheckCircleIcon,
  HistoryClockIcon,
  InfoIcon,
  QrScanIcon,
  SearchIcon,
  ShieldCheckIcon,
} from '../../shared/components/Icons.jsx'
import './qr-scanner.css'

const CAMERA_CONSTRAINTS = {
  audio: false,
  video: { facingMode: { ideal: 'environment' } },
}

const DEVICE_STATUS_META = {
  IN_STOCK: { label: 'Khả dụng trong kho', tone: 'success' },
  AVAILABLE: { label: 'Khả dụng trong kho', tone: 'success' },
  RESERVED: { label: 'Đang giữ cho đơn hàng', tone: 'warn' },
  SOLD: { label: 'Đã bán cho khách', tone: 'info' },
  RETURN_INSPECTION: { label: 'Đang kiểm tra đổi trả', tone: 'warn' },
  QUARANTINED: { label: 'Tạm cách ly kỹ thuật', tone: 'danger' },
  WARRANTY: { label: 'Đang xử lý bảo hành', tone: 'info' },
  SCRAPPED: { label: 'Đã thanh lý / Hủy', tone: 'danger' },
}

const WARRANTY_STATUS_LABELS = {
  ACTIVE: { label: 'Còn hiệu lực bảo hành', tone: 'success' },
  EXPIRED: { label: 'Đã hết hạn bảo hành', tone: 'danger' },
  NOT_ACTIVATED: { label: 'Chưa kích hoạt bảo hành', tone: 'neutral' },
  PENDING: { label: 'Chờ kích hoạt bảo hành', tone: 'warn' },
  VOID: { label: 'Hết hiệu lực', tone: 'danger' },
}

function cameraErrorMessage(error) {
  if (error?.name === 'NotAllowedError' || error?.name === 'SecurityError') {
    return 'Trình duyệt chưa được cấp quyền camera. Hãy cấp quyền hoặc sử dụng ô nhập mã thủ công.'
  }
  if (error?.name === 'NotFoundError' || error?.name === 'OverconstrainedError') {
    return 'Không tìm thấy camera phù hợp trên thiết bị này. Bạn có thể nhập mã QR thủ công bên cạnh.'
  }
  return 'Không thể khởi động camera. Bạn vẫn có thể kiểm tra mã QR bằng ô nhập thủ công.'
}

function shortIdentifier(value) {
  if (typeof value !== 'string' || value.length < 16) return value ?? '—'
  return `${value.slice(0, 8)}…${value.slice(-6)}`
}

function formatDateVi(value) {
  if (!value) return '—'
  const date = new Date(value)
  if (Number.isNaN(date.getTime())) return String(value)
  return date.toLocaleDateString('vi-VN', { timeZone: 'Asia/Ho_Chi_Minh' })
}

function formatEventTime(value) {
  if (!value) return '—'
  const date = new Date(value)
  if (Number.isNaN(date.getTime())) return '—'
  return date.toLocaleString('vi-VN', { timeZone: 'Asia/Ho_Chi_Minh' })
}

function eventLabel(type, source) {
  if (type === 'RECEIVE' || type === 'IMPORT' || type === 'INBOUND') return 'Nhập kho thiết bị'
  if (type === 'RESERVE') return 'Giữ hàng tại quầy'
  if (type === 'SALE' || type === 'SOLD') return 'Hoàn tất xuất bán'
  if (type === 'RETURN_REQUESTED' || type?.startsWith('RETURN_')) return 'Ghi nhận trả hàng'
  if (type?.startsWith('DELIVERY_')) return 'Điều phối / Giao lắp'
  if (type?.startsWith('WARRANTY_')) return 'Kích hoạt / Xử lý bảo hành'
  return `${type || 'Sự kiện'} (${source || 'Hệ thống'})`
}

export default function QrCameraScanner({
  accessToken = null,
  storeId = null,
  onOpenDeviceHistory = null,
}) {
  const videoRef = useRef(null)
  const controlsRef = useRef(null)
  const sessionRef = useRef(0)
  const mountedRef = useRef(true)
  const lastDecodedPayloadRef = useRef(null)
  const lastLookupPayloadRef = useRef(null)
  const lookupInFlightRef = useRef(false)
  const lookupGateRef = useRef(null)
  const lookupContextRef = useRef(createQrLookupContext(accessToken))

  if (lookupGateRef.current === null) {
    lookupGateRef.current = createLatestQrLookupGate()
  }
  lookupContextRef.current = createQrLookupContext(accessToken)

  const [cameraState, setCameraState] = useState('idle')
  const [cameraMessage, setCameraMessage] = useState('Camera đang tắt. Nhấn "Bắt đầu quét" để mở ống kính.')
  const [manualPayload, setManualPayload] = useState('')
  const [validationResult, setValidationResult] = useState(null)
  const [lookupState, setLookupState] = useState('idle')
  const [lookupMessage, setLookupMessage] = useState('')
  const [device, setDevice] = useState(null)
  const [deviceDetails, setDeviceDetails] = useState(null)

  const authenticated = typeof accessToken === 'string' && accessToken.length > 0

  const releaseCamera = useCallback(() => {
    controlsRef.current?.stop()
    controlsRef.current = null

    const stream = videoRef.current?.srcObject
    if (typeof MediaStream !== 'undefined' && stream instanceof MediaStream) {
      stream.getTracks().forEach((track) => track.stop())
      videoRef.current.srcObject = null
    }
  }, [])

  const stopCamera = useCallback(() => {
    sessionRef.current += 1
    releaseCamera()
    lastDecodedPayloadRef.current = null
    lastLookupPayloadRef.current = null
    setCameraState('idle')
    setCameraMessage('Đã tắt camera.')
  }, [releaseCamera])

  const enrichDeviceOptional = useCallback(
    async (qrDevice, signal) => {
      // Optional best-effort enrichment from Device History API and Catalog API;
      // never alters authoritative QR result or fabricates missing warranty data.
      try {
        const history = await loadDeviceHistory({
          deviceId: qrDevice.device_id,
          accessToken,
          limit: 20,
          offset: 0,
          signal,
        })
        if (!signal.aborted && mountedRef.current) {
          setDeviceDetails((prev) => ({
            productName: history.product_name || qrDevice.product_name || prev?.productName || null,
            sku: history.sku || qrDevice.sku || prev?.sku || null,
            serial: history.serial || null,
            imei: history.imei || null,
            warrantyMonths: qrDevice.warranty_months ?? prev?.warrantyMonths ?? null,
            events: Array.isArray(history.events) ? history.events : [],
            historyStatus: 'loaded',
          }))
        }
        return
      } catch {
        // Fallback: try reading catalog product metadata when storeId is in scope
      }

      if (!storeId || signal.aborted) {
        if (!signal.aborted && mountedRef.current) {
          setDeviceDetails((prev) => ({
            ...(prev || {}),
            productName: qrDevice.product_name || prev?.productName || null,
            sku: qrDevice.sku || prev?.sku || null,
            warrantyMonths: qrDevice.warranty_months ?? prev?.warrantyMonths ?? null,
            events: [],
            historyStatus: 'unavailable',
          }))
        }
        return
      }
      try {
        const { data } = await httpClient.get('/v1/products', {
          headers: { Authorization: `Bearer ${accessToken}` },
          params: { store_id: storeId, limit: 100, offset: 0 },
          signal,
        })
        const matched = Array.isArray(data?.items)
          ? data.items.find(
              (p) =>
                typeof p?.product_id === 'string' &&
                p.product_id.toLowerCase() === String(qrDevice.product_id || '').toLowerCase(),
            )
          : null
        if (!signal.aborted && mountedRef.current) {
          setDeviceDetails({
            productName: qrDevice.product_name || matched?.name || null,
            sku: qrDevice.sku || matched?.sku || null,
            serial: null,
            imei: null,
            warrantyMonths: qrDevice.warranty_months ?? matched?.warranty_months ?? null,
            events: [],
            historyStatus: 'unavailable',
          })
        }
      } catch {
        if (!signal.aborted && mountedRef.current) {
          setDeviceDetails({
            productName: qrDevice.product_name || null,
            sku: qrDevice.sku || null,
            serial: null,
            imei: null,
            warrantyMonths: qrDevice.warranty_months ?? null,
            events: [],
            historyStatus: 'unavailable',
          })
        }
      }
    },
    [accessToken, storeId],
  )

  const lookupPayload = useCallback(
    async (payload) => {
      if (!authenticated) {
        lookupGateRef.current.invalidate()
        lookupInFlightRef.current = false
        setLookupState('auth-required')
        setLookupMessage('Cần phiên đăng nhập hợp lệ trước khi tra cứu thiết bị.')
        setDevice(null)
        setDeviceDetails(null)
        return
      }
      if (lookupInFlightRef.current || lastLookupPayloadRef.current === payload) return

      lookupInFlightRef.current = true
      lastLookupPayloadRef.current = payload
      const requestContext = createQrLookupContext(accessToken)
      const request = lookupGateRef.current.start()
      setLookupState('loading')
      setLookupMessage('Đang tra cứu hồ sơ thiết bị từ hệ thống…')
      setDevice(null)
      setDeviceDetails(null)

      try {
        const result = await lookupQrDevice(payload, accessToken, request.signal)
        if (
          !mountedRef.current ||
          !isQrLookupRequestCurrent(
            lookupGateRef.current,
            request,
            requestContext,
            lookupContextRef.current,
          )
        ) {
          return
        }
        setDevice(result)
        setLookupState('success')
        setLookupMessage('Đã xác minh thông tin thiết bị hợp lệ.')
        void enrichDeviceOptional(result, request.signal)
      } catch (error) {
        if (
          !mountedRef.current ||
          !isQrLookupRequestCurrent(
            lookupGateRef.current,
            request,
            requestContext,
            lookupContextRef.current,
          )
        ) {
          return
        }
        const classified = classifyLookupError(error)
        setLookupState(classified.state)
        setLookupMessage(classified.message)
        setDevice(null)
        setDeviceDetails(null)
        lastLookupPayloadRef.current = null
      } finally {
        if (lookupGateRef.current.isCurrent(request)) {
          lookupInFlightRef.current = false
        }
      }
    },
    [accessToken, authenticated, enrichDeviceOptional],
  )

  useEffect(() => {
    lookupGateRef.current.invalidate()
    lookupInFlightRef.current = false
    lastLookupPayloadRef.current = null
    setLookupState('idle')
    setLookupMessage('')
    setDevice(null)
    setDeviceDetails(null)
  }, [accessToken])

  useEffect(() => {
    mountedRef.current = true
    return () => {
      mountedRef.current = false
      sessionRef.current += 1
      lookupGateRef.current.invalidate()
      releaseCamera()
    }
  }, [releaseCamera])

  const handleDecodedPayload = useCallback(
    (rawPayload, controls) => {
      if (rawPayload === lastDecodedPayloadRef.current) return

      lastDecodedPayloadRef.current = rawPayload
      const result = validateQrPayload(rawPayload)
      setManualPayload(rawPayload)
      setValidationResult(result)

      if (!result.valid) {
        setCameraMessage('Đã quét mã nhưng định dạng không khớp chuẩn SASMS.')
        return
      }

      sessionRef.current += 1
      controls.stop()
      controlsRef.current = null
      releaseCamera()
      setCameraState('decoded')
      setCameraMessage('Đã nhận diện mã QR hợp lệ. Đang tra cứu thiết bị…')
      void lookupPayload(rawPayload)
    },
    [lookupPayload, releaseCamera],
  )

  const startCamera = useCallback(async () => {
    if (!navigator.mediaDevices?.getUserMedia || !videoRef.current) {
      setCameraState('error')
      setCameraMessage('Trình duyệt hiện tại không hỗ trợ truy cập camera. Vui lòng nhập mã thủ công.')
      return
    }

    sessionRef.current += 1
    const currentSession = sessionRef.current
    releaseCamera()
    lastDecodedPayloadRef.current = null
    lastLookupPayloadRef.current = null
    lookupGateRef.current.invalidate()
    lookupInFlightRef.current = false
    setValidationResult(null)
    setLookupState('idle')
    setLookupMessage('')
    setDevice(null)
    setDeviceDetails(null)
    setCameraState('requesting')
    setCameraMessage('Đang yêu cầu quyền truy cập camera…')

    const reader = new BrowserQRCodeReader(undefined, {
      delayBetweenScanAttempts: 150,
      delayBetweenScanSuccess: 800,
    })

    try {
      const stream = await navigator.mediaDevices.getUserMedia(CAMERA_CONSTRAINTS)
      if (!mountedRef.current || sessionRef.current !== currentSession) {
        stream.getTracks().forEach((track) => track.stop())
        return
      }
      const video = videoRef.current
      video.srcObject = stream
      const controls = await reader.decodeFromVideoElement(
        video,
        (result, _error, activeControls) => {
          if (result && mountedRef.current && sessionRef.current === currentSession) {
            handleDecodedPayload(result.getText(), activeControls)
          }
        },
      )

      if (!mountedRef.current || sessionRef.current !== currentSession) {
        controls.stop()
        return
      }

      controlsRef.current = controls
      setCameraState('scanning')
      setCameraMessage('Camera đang hoạt động. Đưa tem mã QR vào chính giữa khung quét.')
    } catch (error) {
      if (!mountedRef.current || sessionRef.current !== currentSession) return

      releaseCamera()
      setCameraState('error')
      setCameraMessage(cameraErrorMessage(error))
    }
  }, [handleDecodedPayload, releaseCamera])

  const checkManualPayload = (event) => {
    event?.preventDefault()
    const result = validateQrPayload(manualPayload)
    setValidationResult(result)
    if (result.valid) void lookupPayload(manualPayload)
  }

  const cameraActive = cameraState === 'requesting' || cameraState === 'scanning'
  const deviceStatusInfo = device
    ? DEVICE_STATUS_META[device.status] || { label: device.status, tone: 'neutral' }
    : null
  const warrantyStatusInfo = device?.warranty_status
    ? WARRANTY_STATUS_LABELS[device.warranty_status] || { label: device.warranty_status, tone: 'info' }
    : null

  return (
    <section className="qr-panel" aria-labelledby="qr-scanner-title">
      <div className="qr-heading">
        <div>
          <h2 id="qr-scanner-title">Quét QR &amp; Kiểm tra bảo hành thiết bị</h2>
          <p className="qr-lead">
            Quét mã QR dán trên thiết bị hoặc nhập mã thủ công để kiểm tra trạng thái tồn kho và thời hạn bảo hành chính hãng.
          </p>
        </div>
      </div>

      {!authenticated && (
        <div className="sasms-banner sasms-banner--warn" role="status">
          <AlertCircleIcon size={17} />
          <span>Chưa có phiên đăng nhập. Bạn vẫn có thể kiểm tra định dạng mã cục bộ; tra cứu dữ liệu thiết bị yêu cầu xác thực.</span>
        </div>
      )}

      <div className="qr-layout">
        <div className="qr-camera-card">
          <div className={`qr-preview qr-preview--${cameraState}`}>
            <video ref={videoRef} muted playsInline aria-label="Hình ảnh camera quét mã QR" />
            <div className="qr-viewfinder" aria-hidden="true">
              <i className="qr-corner qr-corner--tl" />
              <i className="qr-corner qr-corner--tr" />
              <i className="qr-corner qr-corner--bl" />
              <i className="qr-corner qr-corner--br" />
              <span className="qr-scan-beam" />
            </div>
            {!cameraActive && cameraState !== 'decoded' && (
              <div className="qr-preview-placeholder">
                <span className="qr-camera-icon" aria-hidden="true">
                  <QrScanIcon size={26} />
                </span>
                <strong>Khung quét mã QR</strong>
                <small>Camera chỉ bật khi bạn nhấn “Bắt đầu quét” và sẽ tự tắt ngay khi nhận diện xong mã hợp lệ.</small>
              </div>
            )}
          </div>

          <div className="qr-camera-status" role="status" aria-live="polite">
            <span className={`qr-status-dot qr-status-dot--${cameraState}`} />
            <span>{cameraMessage}</span>
          </div>

          <div className="qr-actions">
            <button
              className="qr-button qr-button--primary"
              type="button"
              onClick={startCamera}
              disabled={cameraActive}
            >
              <CameraIcon size={16} />
              <span>{cameraState === 'requesting' ? 'Đang mở camera…' : 'Bắt đầu quét'}</span>
            </button>
            <button
              className="qr-button qr-button--secondary"
              type="button"
              onClick={stopCamera}
              disabled={!cameraActive}
            >
              <CameraOffIcon size={16} />
              <span>Dừng camera</span>
            </button>
          </div>
        </div>

        <div className="qr-manual-card">
          <form className="qr-manual-form" onSubmit={checkManualPayload}>
            <div>
              <h3>Nhập mã QR thủ công</h3>
              <p>Sử dụng khi máy tính không có camera hoặc cần kiểm tra nhanh mã bảo hành trên hóa đơn.</p>
            </div>

            <label className="qr-field" htmlFor="manual-qr-payload">
              <span>Mã QR thiết bị</span>
              <textarea
                id="manual-qr-payload"
                value={manualPayload}
                onChange={(event) => {
                  lookupGateRef.current.invalidate()
                  lookupInFlightRef.current = false
                  setManualPayload(event.target.value)
                  setValidationResult(null)
                  lastLookupPayloadRef.current = null
                  setLookupState('idle')
                  setLookupMessage('')
                  setDevice(null)
                  setDeviceDetails(null)
                }}
                placeholder="Dán hoặc nhập mã tem QR (VD: SASMS:DEVICE:…)"
                rows="3"
                spellCheck="false"
              />
            </label>

            <button
              className="qr-button qr-button--dark"
              type="submit"
              disabled={lookupState === 'loading'}
            >
              <SearchIcon size={16} />
              <span>{lookupState === 'loading' ? 'Đang tra cứu…' : 'Kiểm tra và tra cứu'}</span>
            </button>
          </form>

          {validationResult && (
            <div
              className={`qr-result qr-result--${validationResult.valid ? 'valid' : 'invalid'}`}
              role={validationResult.valid ? 'status' : 'alert'}
            >
              <div className="qr-result__head">
                {validationResult.valid ? <CheckCircleIcon size={16} /> : <AlertCircleIcon size={16} />}
                <strong>{validationResult.valid ? 'Định dạng mã QR hợp lệ' : 'Mã QR không hợp lệ'}</strong>
              </div>
              <span>
                {validationResult.valid
                  ? `Mã nhận diện: ${abbreviateQrToken(validationResult.qrToken)}`
                  : validationResult.message}
              </span>
            </div>
          )}

          {lookupState !== 'idle' && (
            <div className={`qr-lookup qr-lookup--${lookupState}`} aria-live="polite">
              <div className="qr-lookup__head">
                <strong>
                  {lookupState === 'success'
                    ? 'Hồ sơ thiết bị'
                    : lookupState === 'loading'
                      ? 'Đang tra cứu…'
                      : lookupState === 'empty'
                        ? 'Không tìm thấy thiết bị'
                        : lookupState === 'auth-required'
                          ? 'Yêu cầu đăng nhập'
                          : lookupState === 'forbidden'
                            ? 'Không có quyền truy cập'
                            : 'Tra cứu thất bại'}
                </strong>
                {deviceStatusInfo && (
                  <span className={`sasms-badge sasms-badge--${deviceStatusInfo.tone}`}>
                    {deviceStatusInfo.label}
                  </span>
                )}
              </div>

              {lookupState === 'loading' ? (
                <div style={{ display: 'grid', gap: 8, marginTop: 8 }}>
                  <div className="sasms-skeleton" style={{ height: 18, width: '65%' }} />
                  <div className="sasms-skeleton" style={{ height: 48 }} />
                </div>
              ) : (
                <span className="qr-lookup__msg">{lookupMessage}</span>
              )}

              {lookupState === 'success' && device && (
                <>
                  {(() => {
                    const resolvedName = device.product_name || deviceDetails?.productName || 'Thiết bị điện máy SASMS'
                    const resolvedSku = device.sku || deviceDetails?.sku || null
                    const resolvedMonths = device.warranty_months ?? deviceDetails?.warrantyMonths ?? null
                    const saleEvent = deviceDetails?.events?.find(
                      (evt) => evt?.type === 'SALE' || evt?.type === 'SOLD',
                    )
                    const resolvedSoldAt = device.sold_at || saleEvent?.occurred_at || null
                    const maskedSerial = deviceDetails?.serial ? maskDeviceSerial(deviceDetails.serial) : null

                    return (
                      <>
                        <div className="qr-device-highlight">
                          <strong>{resolvedName}</strong>
                          <div className="qr-device-highlight__sub">
                            {resolvedSku && <span>SKU: <code>{resolvedSku}</code></span>}
                            <span>
                              Serial (bảo mật):{' '}
                              <code>{maskedSerial || 'Ẩn theo cấu hình tra cứu QR'}</code>
                            </span>
                            {deviceDetails?.imei && (
                              <span>IMEI: <code>{maskDeviceSerial(deviceDetails.imei)}</code></span>
                            )}
                          </div>
                        </div>

                        <dl className="qr-device-grid">
                          <div>
                            <dt>Mã định danh thiết bị</dt>
                            <dd>{shortIdentifier(device.device_id)}</dd>
                          </div>
                          <div>
                            <dt>Kho quản lý</dt>
                            <dd>{shortIdentifier(device.warehouse_id)}</dd>
                          </div>
                          <div>
                            <dt>Ngày mua</dt>
                            <dd>
                              {resolvedSoldAt
                                ? formatEventTime(resolvedSoldAt)
                                : device.status === 'SOLD'
                                  ? 'Đã bán (chưa có mốc giờ)'
                                  : 'Chưa phát sinh giao dịch bán'}
                            </dd>
                          </div>
                          <div>
                            <dt>Chính sách sản phẩm</dt>
                            <dd>
                              {resolvedMonths != null
                                ? `${resolvedMonths} tháng${device.requires_installation ? ' · Cần lắp đặt' : ''}`
                                : 'Chưa có thông tin chính sách'}
                            </dd>
                          </div>
                          {warrantyStatusInfo ? (
                            <>
                              <div>
                                <dt>Tình trạng bảo hành thực tế</dt>
                                <dd>
                                  <span className={`sasms-badge sasms-badge--${warrantyStatusInfo.tone}`}>
                                    <ShieldCheckIcon size={12} /> {warrantyStatusInfo.label}
                                  </span>
                                </dd>
                              </div>
                              <div>
                                <dt>Chính sách &amp; Thời hạn kích hoạt</dt>
                                <dd>
                                  {device.policy_name ? `${device.policy_name} · ` : ''}
                                  {formatDateVi(device.warranty_starts_on)} – {formatDateVi(device.warranty_ends_on)}
                                </dd>
                              </div>
                            </>
                          ) : (
                            <div className="qr-device-grid__full">
                              <dt>Trạng thái bảo hành thực tế</dt>
                              <dd>
                                <span className="sasms-badge sasms-badge--neutral">
                                  Chưa kích hoạt bản ghi bảo hành
                                </span>
                                {device.status === 'SOLD' && (
                                  <p className="qr-warranty-explain">
                                    <InfoIcon size={13} />
                                    <span>
                                      Chưa có bản ghi kích hoạt trong hồ sơ bảo hành (đơn bán tại quầy chưa gắn định danh khách hàng hoặc chưa hoàn tất giao lắp). Không tự suy diễn ngày hết hạn.
                                    </span>
                                  </p>
                                )}
                              </dd>
                            </div>
                          )}
                        </dl>

                        {deviceDetails?.events && deviceDetails.events.length > 0 ? (
                          <div className="qr-mini-timeline">
                            <h5>
                              <HistoryClockIcon size={14} /> Lịch sử nhập kho, giữ hàng, bán hàng &amp; hậu mãi
                            </h5>
                            <ol>
                              {deviceDetails.events.map((evt) => (
                                <li key={`${evt.source}-${evt.event_id}`}>
                                  <span>{eventLabel(evt.type, evt.source)}</span>
                                  <time>{formatEventTime(evt.occurred_at)}</time>
                                </li>
                              ))}
                            </ol>
                          </div>
                        ) : deviceDetails?.historyStatus === 'unavailable' ? (
                          <p className="qr-history-unavailable">
                            <InfoIcon size={14} />
                            <span>
                              Chưa tải được dòng sự kiện chi tiết (API lịch sử thiết bị đang tắt hoặc tài khoản chưa đủ quyền xem từng mốc).
                            </span>
                          </p>
                        ) : null}
                      </>
                    )
                  })()}

                  {typeof onOpenDeviceHistory === 'function' && (
                    <button
                      type="button"
                      className="qr-history-link"
                      onClick={() => onOpenDeviceHistory(device.device_id)}
                    >
                      <span>Xem chi tiết vòng đời thiết bị</span>
                      <ArrowRightIcon size={15} />
                    </button>
                  )}
                </>
              )}
            </div>
          )}

          <div className="qr-contract-note">
            <strong>Quy chuẩn tem QR thiết bị</strong>
            <code>SASMS:DEVICE:&lt;mã-thiết-bị&gt;</code>
            <span>Nhập nguyên văn mã in trên tem thiết bị, không tự thêm khoảng trắng ở đầu hoặc cuối.</span>
          </div>
        </div>
      </div>
    </section>
  )
}
