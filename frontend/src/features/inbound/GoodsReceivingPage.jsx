import { useCallback, useEffect, useMemo, useRef, useState } from 'react'
import '../inventory/inventoryOverview.css'
import {
  canOpenConfirmBatch,
  canReceiveGoodsRole,
  computeDraftFingerprint,
  computeReceiptItemRemainingQty,
  createUuidV4,
  formatReceiptStatusLabel,
  isCanonicalUuid,
  parseBulkSerialLines,
  validateBatchDraft,
} from './receivingModel.js'
import { formatVnNumber } from '../../shared/utils/specLabels.js'
import {
  classifyReceivingError,
  loadOpenGoodsReceipts,
  loadWarehouseStockSummary,
  submitReceiveDeviceBatch,
} from './receivingApi.js'
import {
  AlertCircleIcon,
  AlertTriangleIcon,
  BarcodeIcon,
  BoxesIcon,
  CheckCircleIcon,
  CloseIcon,
  InfoIcon,
  PackageInboundIcon,
  PlusIcon,
  RefreshIcon,
  ShieldCheckIcon,
  TrashIcon,
} from '../../shared/components/Icons.jsx'
import './goodsReceiving.css'

export default function GoodsReceivingPage({
  accessToken = null,
  storeId = null,
  warehouseId = null,
  userRole = null,
  onOpenInventoryOverview = null,
}) {
  const authenticated = typeof accessToken === 'string' && accessToken.trim().length > 0
  const canReceive = canReceiveGoodsRole(userRole)

  const [receiptSupport, setReceiptSupport] = useState('loading') // 'loading' | 'supported' | 'forbidden' | 'missing-api' | 'error'
  const [receipts, setReceipts] = useState([])
  const [selectedReceiptId, setSelectedReceiptId] = useState('')
  const [receiptItemId, setReceiptItemId] = useState('')
  const [stockItems, setStockItems] = useState([])
  const [stockLoadedAt, setStockLoadedAt] = useState(null)

  const [singleSerial, setSingleSerial] = useState('')
  const [singleImei, setSingleImei] = useState('')
  const [bulkText, setBulkText] = useState('')
  const [draftRows, setDraftRows] = useState([])

  const [confirmOpen, setConfirmOpen] = useState(false)
  const [submitState, setSubmitState] = useState('idle') // 'idle' | 'submitting' | 'success' | 'error'
  const [submitMessage, setSubmitMessage] = useState('')
  const [confirmedBatch, setConfirmedBatch] = useState(null)
  const [lastConfirmedContext, setLastConfirmedContext] = useState(null)

  const idempotencyRef = useRef({ fingerprint: null, key: null })
  const submitLockRef = useRef(false)

  const refreshReceiptsAndStock = useCallback(async () => {
    if (!authenticated || !warehouseId) {
      setReceiptSupport('error')
      return
    }
    setReceiptSupport('loading')
    try {
      const [receiptRes, stockRes] = await Promise.all([
        loadOpenGoodsReceipts({ accessToken, warehouseId, status: 'OPEN' }),
        loadWarehouseStockSummary({ accessToken, storeId, warehouseId }).catch(() => ({
          fetchedAt: null,
          items: [],
        })),
      ])
      setStockItems(stockRes.items || [])
      setStockLoadedAt(stockRes.fetchedAt || null)
      if (receiptRes.forbidden) {
        setReceipts([])
        setReceiptSupport('forbidden')
      } else if (receiptRes.supported) {
        setReceipts(receiptRes.receipts)
        setReceiptSupport('supported')
        if (receiptRes.receipts.length > 0) {
          const matchedReceipt =
            receiptRes.receipts.find((r) => (r.receipt_id || r.id) === selectedReceiptId) ||
            receiptRes.receipts[0]
          setSelectedReceiptId(matchedReceipt.receipt_id || matchedReceipt.id || '')
          const matchedItem =
            matchedReceipt.items?.find((it) => (it.receipt_item_id || it.id) === receiptItemId) ||
            matchedReceipt.items?.[0]
          setReceiptItemId(matchedItem ? matchedItem.receipt_item_id || matchedItem.id || '' : '')
        } else {
          setSelectedReceiptId('')
          setReceiptItemId('')
        }
      } else {
        setReceipts([])
        setReceiptSupport('missing-api')
      }
    } catch {
      setReceiptSupport('error')
    }
  }, [accessToken, authenticated, receiptItemId, selectedReceiptId, storeId, warehouseId])

  useEffect(() => {
    void refreshReceiptsAndStock()
  }, [accessToken, warehouseId])

  const selectedReceipt = useMemo(
    () => receipts.find((r) => (r.receipt_id || r.id) === selectedReceiptId) || null,
    [receipts, selectedReceiptId],
  )

  const selectedReceiptItem = useMemo(() => {
    if (!selectedReceipt?.items) return null
    return selectedReceipt.items.find((it) => (it.receipt_item_id || it.id) === receiptItemId) || null
  }, [selectedReceipt, receiptItemId])

  const selectedRemainingQty = useMemo(
    () => computeReceiptItemRemainingQty(selectedReceiptItem),
    [selectedReceiptItem],
  )

  const validation = useMemo(
    () =>
      validateBatchDraft(draftRows, {
        remainingQty: selectedRemainingQty,
      }),
    [draftRows, selectedRemainingQty],
  )

  const canSubmitBatch = useMemo(
    () =>
      canOpenConfirmBatch({
        canReceive,
        receiptSupport,
        selectedReceipt,
        selectedReceiptItem,
        receiptItemId,
        validation,
        submitState,
      }),
    [canReceive, receiptSupport, selectedReceipt, selectedReceiptItem, receiptItemId, validation, submitState],
  )

  const disabledSubmitReason = useMemo(() => {
    if (!canReceive) return 'Tài khoản hiện tại không có quyền xác nhận nhập kho.'
    if (receiptSupport === 'supported' && (!selectedReceipt || !selectedReceiptItem)) {
      return 'Chọn phiếu nhập và sản phẩm nhận hàng trước khi xác nhận.'
    }
    if (!isCanonicalUuid(receiptItemId)) {
      return 'Chọn sản phẩm trong phiếu nhập hoặc nhập mã dòng phiếu hợp lệ.'
    }
    if (Number.isInteger(selectedRemainingQty) && selectedRemainingQty <= 0) {
      return 'Dòng sản phẩm này đã nhận đủ số lượng dự kiến.'
    }
    if (draftRows.length === 0) {
      return 'Thêm ít nhất 1 thiết bị hợp lệ để kích hoạt nút Xác nhận nhập kho.'
    }
    if (!validation.readyToSubmit) {
      return validation.sizeError || 'Cần xử lý các dòng Serial/IMEI lỗi trước khi xác nhận.'
    }
    return ''
  }, [canReceive, receiptSupport, selectedReceipt, selectedReceiptItem, receiptItemId, selectedRemainingQty, draftRows.length, validation])

  useEffect(() => {
    if (!confirmOpen) return undefined
    const onKeyDown = (event) => {
      if (event.key === 'Escape' && submitState !== 'submitting') {
        setConfirmOpen(false)
      }
    }
    window.addEventListener('keydown', onKeyDown)
    return () => window.removeEventListener('keydown', onKeyDown)
  }, [confirmOpen, submitState])

  const fingerprint = useMemo(
    () => computeDraftFingerprint(receiptItemId, validation.payloadDevices),
    [receiptItemId, validation.payloadDevices],
  )

  if (idempotencyRef.current.fingerprint !== fingerprint) {
    idempotencyRef.current = { fingerprint, key: createUuidV4() }
  }

  function addSingleRow(event) {
    event.preventDefault()
    if (!singleSerial.trim() && !singleImei.trim()) return
    setDraftRows((prev) => [...prev, { serial: singleSerial, imei: singleImei }])
    setSingleSerial('')
    setSingleImei('')
    setConfirmedBatch(null)
    setSubmitMessage('')
  }

  function importBulkRows() {
    const parsed = parseBulkSerialLines(bulkText)
    if (parsed.length === 0) return
    setDraftRows((prev) => [...prev, ...parsed])
    setBulkText('')
    setConfirmedBatch(null)
    setSubmitMessage('')
  }

  function removeDraftRow(index) {
    setDraftRows((prev) => prev.filter((_, i) => i !== index))
    setConfirmedBatch(null)
  }

  function clearDraft() {
    setDraftRows([])
    setConfirmedBatch(null)
    setSubmitState('idle')
    setSubmitMessage('')
  }

  function openConfirmModal() {
    if (!canSubmitBatch) return
    setConfirmOpen(true)
  }

  async function submitBatch() {
    if (!canSubmitBatch || submitLockRef.current) return
    const batchContext = {
      receiptCode: selectedReceipt?.code || null,
      productName: selectedReceiptItem?.product_name || null,
      sku: selectedReceiptItem?.sku || null,
    }

    submitLockRef.current = true
    setSubmitState('submitting')
    setSubmitMessage('')
    try {
      const result = await submitReceiveDeviceBatch({
        accessToken,
        receiptItemId,
        idempotencyKey: idempotencyRef.current.key,
        devices: validation.payloadDevices,
      })
      setConfirmedBatch(result)
      setLastConfirmedContext(batchContext)
      setSubmitState('success')
      setSubmitMessage(
        `Đã xác nhận nhập kho ${formatVnNumber(result.received_count)} thiết bị vào hệ thống${batchContext.receiptCode ? ` (phiếu ${batchContext.receiptCode})` : ''}.`,
      )
      setConfirmOpen(false)
      setDraftRows([])
      await refreshReceiptsAndStock()
    } catch (error) {
      const classified = classifyReceivingError(error)
      setConfirmOpen(false)
      setSubmitState('error')
      setSubmitMessage(classified.message)
    } finally {
      submitLockRef.current = false
    }
  }

  return (
    <section className="inbound-page" aria-labelledby="inbound-page-title">
      <div className="inbound-page__header">
        <div>
          <h2 id="inbound-page-title">Nhập kho theo lô Serial / IMEI</h2>
          <p>
            Kiểm tra chuẩn Serial/IMEI, phát hiện mã trùng trước khi xác nhận và cập nhật tồn kho theo từng dòng phiếu nhập.
          </p>
        </div>

        <div className="inbound-page__actions">
          {typeof onOpenInventoryOverview === 'function' && (
            <button type="button" className="inv-btn inv-btn--secondary" onClick={onOpenInventoryOverview}>
              <BoxesIcon size={15} />
              <span>Xem tồn kho</span>
            </button>
          )}
          <button
            type="button"
            className="inv-btn inv-btn--secondary"
            onClick={refreshReceiptsAndStock}
            disabled={!authenticated || receiptSupport === 'loading'}
          >
            <RefreshIcon size={15} />
            <span>Làm mới phiếu &amp; tồn</span>
          </button>
        </div>
      </div>

      {!canReceive && (
        <div className="sasms-banner sasms-banner--warn" role="status">
          <ShieldCheckIcon size={18} />
          <span>
            <strong>Giới hạn phân quyền:</strong> Chức năng xác nhận nhập kho chỉ khả dụng cho tài khoản <strong>Nhân viên kho</strong>. Tài khoản hiện tại đang ở chế độ xem giao diện.
          </span>
        </div>
      )}

      {receiptSupport === 'missing-api' && (
        <div className="sasms-banner sasms-banner--info" role="note">
          <InfoIcon size={18} />
          <span>
            <strong>Chưa tải được danh sách phiếu nhập tự động:</strong> Bạn vẫn có thể nhập trực tiếp mã dòng phiếu nhập hợp lệ bên dưới để tiếp tục.
          </span>
        </div>
      )}

      {submitState === 'error' && submitMessage && (
        <div className="sasms-banner sasms-banner--danger" role="alert">
          <AlertCircleIcon size={17} />
          <span>{submitMessage}</span>
        </div>
      )}

      {confirmedBatch && submitState === 'success' && (
        <div className="inbound-success-card" role="status">
          <div className="inbound-success-card__head">
            <CheckCircleIcon size={20} />
            <div>
              <strong>Nhập kho hoàn tất ({formatReceiptStatusLabel(confirmedBatch.status)})</strong>
              <p>{submitMessage}</p>
            </div>
          </div>
          <div className="inbound-success-card__meta">
            <span>Số lượng đã nhập: <strong>{formatVnNumber(confirmedBatch.received_count)}</strong></span>
            <span>
              Phiếu nhập:{' '}
              <strong>
                {lastConfirmedContext?.receiptCode || confirmedBatch.receipt_item_id}
              </strong>
              {lastConfirmedContext?.sku ? ` · ${lastConfirmedContext.sku}` : ''}
            </span>
            <span>Thiết bị tạo mới: <strong>{formatVnNumber(confirmedBatch.device_ids?.length || 0)}</strong> máy</span>
          </div>
        </div>
      )}

      <div className="inbound-grid">
        <div className="inbound-panel">
          <h3>1. Thông tin phiếu nhập &amp; dòng sản phẩm</h3>

          {receiptSupport === 'loading' ? (
            <div className="inventory-skeletons" aria-label="Đang tải phiếu nhập kho">
              <div className="sasms-skeleton" style={{ height: 42 }} />
              <div className="sasms-skeleton" style={{ height: 84 }} />
            </div>
          ) : receiptSupport === 'forbidden' ? (
            <div className="sasms-banner sasms-banner--info" role="status">
              <ShieldCheckIcon size={17} />
              <span>
                Tài khoản hiện tại không có quyền xem danh sách phiếu nhập chi tiết và ghi nhận thiết bị mới.
              </span>
            </div>
          ) : receiptSupport === 'supported' && receipts.length === 0 ? (
            <div className="inventory-empty">
              <PackageInboundIcon size={24} />
              <strong>Chưa có phiếu nhập kho đang mở</strong>
              <span>Không tìm thấy phiếu nhập nào còn chờ tiếp nhận thiết bị tại kho hiện tại.</span>
            </div>
          ) : receiptSupport === 'supported' && receipts.length > 0 ? (
            <div className="inbound-form-stack">
              <label className="inbound-field">
                <span>Phiếu nhập hàng đang mở</span>
                <select
                  aria-label="Phiếu nhập hàng đang mở"
                  value={selectedReceiptId}
                  onChange={(e) => {
                    const nextId = e.target.value
                    setSelectedReceiptId(nextId)
                    const rec = receipts.find((r) => (r.receipt_id || r.id) === nextId)
                    const nextItem = rec?.items?.[0]
                    setReceiptItemId(nextItem ? nextItem.receipt_item_id || nextItem.id : '')
                  }}
                >
                  {receipts.map((rec) => {
                    const id = rec.receipt_id || rec.id
                    return (
                      <option key={id} value={id}>
                        {rec.code || id} · {rec.warehouse_name || rec.warehouse_code || 'Kho'} · PO {rec.po_code || '—'}
                      </option>
                    )
                  })}
                </select>
              </label>

              {selectedReceipt && (
                <div className="inbound-receipt-meta">
                  <span>
                    Mã phiếu: <strong>{selectedReceipt.code}</strong> ({formatReceiptStatusLabel(selectedReceipt.status)})
                  </span>
                  <span>
                    Kho: <strong>{selectedReceipt.warehouse_name || selectedReceipt.warehouse_code}</strong>{' '}
                    {selectedReceipt.warehouse_code ? <code>({selectedReceipt.warehouse_code})</code> : null}
                  </span>
                  <span>
                    PO: <code>{selectedReceipt.po_code || '—'}</code>
                  </span>
                  <span>
                    Nhà cung cấp: <strong>{selectedReceipt.supplier_name || '—'}</strong>
                  </span>
                </div>
              )}

              <div className="inbound-receipt-lines" role="radiogroup" aria-label="Danh sách sản phẩm trong phiếu nhập">
                {(selectedReceipt?.items || []).map((item) => {
                  const id = item.receipt_item_id || item.id
                  const expected = Number.isInteger(item.expected_qty) ? item.expected_qty : 0
                  const received = Number.isInteger(item.received_qty) ? item.received_qty : 0
                  const remaining = Number.isInteger(item.remaining_qty)
                    ? item.remaining_qty
                    : Math.max(0, expected - received)
                  const active = id === receiptItemId
                  return (
                    <button
                      key={id}
                      type="button"
                      role="radio"
                      aria-checked={active}
                      className={`inbound-receipt-line${active ? ' inbound-receipt-line--active' : ''}`}
                      onClick={() => setReceiptItemId(id)}
                    >
                      <div className="inbound-receipt-line__title">
                        <strong>{item.product_name}</strong>
                        <small>{item.sku}</small>
                      </div>
                      <div className="inbound-receipt-line__qty tabular-nums">
                        <span>Dự kiến: <strong>{formatVnNumber(expected)}</strong></span>
                        <span>Đã nhận: <strong>{formatVnNumber(received)}</strong></span>
                        <span>Còn lại: <strong>{formatVnNumber(remaining)}</strong></span>
                      </div>
                    </button>
                  )
                })}
              </div>

              {selectedReceiptItem && (
                <dl className="inbound-receipt-summary">
                  <div>
                    <dt>Số lượng dự kiến</dt>
                    <dd className="tabular-nums">{formatVnNumber(selectedReceiptItem.expected_qty)}</dd>
                  </div>
                  <div>
                    <dt>Đã nhận trước đó</dt>
                    <dd className="tabular-nums">{formatVnNumber(selectedReceiptItem.received_qty ?? 0)}</dd>
                  </div>
                  <div>
                    <dt>Còn phải nhận</dt>
                    <dd className="tabular-nums">{formatVnNumber(selectedRemainingQty ?? 0)}</dd>
                  </div>
                </dl>
              )}
            </div>
          ) : (
            <div className="inbound-form-stack">
              <label className="inbound-field">
                <span>Mã dòng phiếu nhập hàng (UUID) *</span>
                <input
                  value={receiptItemId}
                  onChange={(e) => setReceiptItemId(e.target.value)}
                  placeholder="Nhập mã dòng phiếu nhập đang mở…"
                  spellCheck="false"
                />
                {receiptItemId && !isCanonicalUuid(receiptItemId) && (
                  <small className="inbound-field__error">Mã dòng phiếu nhập chưa đúng chuẩn UUID.</small>
                )}
              </label>

              {stockItems.length > 0 && (
                <div className="inbound-stock-ref">
                  <div className="inbound-stock-ref__head">
                    <strong>Tồn kho tham chiếu hiện tại</strong>
                    {stockLoadedAt && (
                      <small>
                        {new Date(stockLoadedAt).toLocaleTimeString('vi-VN', { timeZone: 'Asia/Ho_Chi_Minh' })}
                      </small>
                    )}
                  </div>
                  <ul>
                    {stockItems.map((s) => (
                      <li key={s.productId}>
                        <span><code>{s.sku}</code> · {s.name}</span>
                        <strong className="tabular-nums">
                          {formatVnNumber(s.sellableCount)} khả dụng / {formatVnNumber(s.accountingStock)} tổng
                        </strong>
                      </li>
                    ))}
                  </ul>
                </div>
              )}
            </div>
          )}
        </div>

        <div className="inbound-panel">
          <h3>2. Thêm Serial / IMEI vào lô nhập</h3>

          <form className="inbound-single-form" onSubmit={addSingleRow}>
            <label className="inbound-field">
              <span>Số Serial *</span>
              <input
                value={singleSerial}
                onChange={(e) => setSingleSerial(e.target.value)}
                placeholder="Nhập hoặc quét Serial (giữ nguyên hoa/thường & số 0 đầu)"
              />
            </label>
            <label className="inbound-field">
              <span>IMEI 15 số (tùy chọn)</span>
              <input
                value={singleImei}
                onChange={(e) => setSingleImei(e.target.value)}
                placeholder="15 chữ số đạt Luhn MOD-10"
              />
            </label>
            <button type="submit" className="inv-btn inv-btn--primary" disabled={!singleSerial.trim()}>
              <PlusIcon size={15} />
              <span>Thêm dòng</span>
            </button>
          </form>

          <div className="inbound-bulk-box">
            <label className="inbound-field">
              <span>Hoặc dán nhanh nhiều Serial cùng lúc (mỗi dòng 1 máy: SERIAL hoặc SERIAL,IMEI)</span>
              <textarea
                rows={4}
                value={bulkText}
                onChange={(e) => setBulkText(e.target.value)}
                placeholder={'VD:\nSN001-DEMO-TV\nSN002-DEMO-TV,490154203237518'}
                spellCheck="false"
              />
            </label>
            <button
              type="button"
              className="inv-btn inv-btn--secondary"
              disabled={!bulkText.trim()}
              onClick={importBulkRows}
            >
              <BarcodeIcon size={15} />
              <span>Phân tích &amp; thêm vào bảng xem trước</span>
            </button>
          </div>
        </div>
      </div>

      <div className="inbound-panel">
        <div className="inbound-preview-head">
          <div>
            <h3>3. Xem trước &amp; kiểm tra hợp lệ trước khi nhập kho</h3>
            <p>
              Tổng <strong>{formatVnNumber(validation.totalCount)}</strong> dòng · Hợp lệ:{' '}
              <strong className="inbound-count-ok">{formatVnNumber(validation.validCount)}</strong> · Lỗi:{' '}
              <strong className={validation.errorCount > 0 ? 'inbound-count-err' : ''}>
                {formatVnNumber(validation.errorCount)}
              </strong>
              {validation.sizeError && draftRows.length > 0 ? (
                <span className="inbound-err-text"> · {validation.sizeError}</span>
              ) : null}
            </p>
            {disabledSubmitReason && <p className="inbound-disabled-hint">{disabledSubmitReason}</p>}
          </div>
          <div className="inbound-page__actions">
            {draftRows.length > 0 && (
              <button
                type="button"
                className="inv-btn inv-btn--secondary"
                disabled={submitState === 'submitting'}
                onClick={clearDraft}
              >
                <TrashIcon size={15} />
                <span>Xóa nháp</span>
              </button>
            )}
            <button
              type="button"
              className="inv-btn inv-btn--primary"
              disabled={!canSubmitBatch}
              aria-disabled={!canSubmitBatch}
              onClick={openConfirmModal}
            >
              <PackageInboundIcon size={15} />
              <span>{submitState === 'submitting' ? 'Đang xác nhận nhập kho…' : 'Xác nhận nhập kho'}</span>
            </button>
          </div>
        </div>

        {validation.rows.length === 0 ? (
          <div className="inventory-empty">
            <BarcodeIcon size={24} />
            <strong>Chưa có Serial/IMEI nào trong danh sách chờ nhập</strong>
            <span>Nhập từng dòng hoặc dán danh sách nhiều thiết bị ở mục 2 để kiểm tra hợp lệ và xem trước.</span>
          </div>
        ) : (
          <div className="inventory-table-wrap">
            <table className="inventory-table">
              <thead>
                <tr>
                  <th>#</th>
                  <th>Serial</th>
                  <th>IMEI</th>
                  <th>Trạng thái kiểm tra</th>
                  <th className="num">Xóa</th>
                </tr>
              </thead>
              <tbody>
                {validation.rows.map((row, idx) => (
                  <tr key={`${row.serial}-${idx}`}>
                    <td className="tabular-nums">{idx + 1}</td>
                    <td>
                      <code>{row.serial || '—'}</code>
                    </td>
                    <td>
                      <code>{row.imei || 'Không áp dụng'}</code>
                    </td>
                    <td>
                      {row.valid ? (
                        <div className="inbound-status-col">
                          <span className="sasms-badge sasms-badge--success">Hợp lệ</span>
                          {row.warnings.map((w, i) => (
                            <small key={i} className="inbound-warn-text">{w}</small>
                          ))}
                        </div>
                      ) : (
                        <div className="inbound-status-col">
                          <span className="sasms-badge sasms-badge--danger">Lỗi dữ liệu</span>
                          {row.errors.map((err, i) => (
                            <small key={i} className="inbound-err-text">{err}</small>
                          ))}
                        </div>
                      )}
                    </td>
                    <td className="num">
                      <button
                        type="button"
                        className="catalog-icon-btn"
                        aria-label={`Xóa dòng ${idx + 1}`}
                        onClick={() => removeDraftRow(idx)}
                      >
                        <TrashIcon size={14} />
                      </button>
                    </td>
                  </tr>
                ))}
              </tbody>
            </table>
          </div>
        )}
      </div>

      {confirmOpen && (
        <div
          className="inbound-confirm-backdrop"
          role="dialog"
          aria-modal="true"
          aria-labelledby="inbound-confirm-title"
          onClick={(e) => {
            if (e.target === e.currentTarget && submitState !== 'submitting') setConfirmOpen(false)
          }}
        >
          <div className="inbound-confirm-dialog">
            <div className="inbound-confirm-dialog__head">
              <div className="inbound-confirm-dialog__title">
                <AlertTriangleIcon size={20} />
                <h3 id="inbound-confirm-title">Xác nhận nhập kho nguyên tử</h3>
              </div>
              <button
                type="button"
                className="catalog-close-btn"
                disabled={submitState === 'submitting'}
                onClick={() => setConfirmOpen(false)}
                aria-label="Đóng xác nhận"
              >
                <CloseIcon size={18} />
              </button>
            </div>
            <p>
              Hệ thống sẽ ghi nhận <strong>{formatVnNumber(validation.validCount)}</strong> thiết bị mới vào{' '}
              {selectedReceipt?.code ? (
                <>
                  phiếu nhập <strong>{selectedReceipt.code}</strong>
                  {selectedReceiptItem?.sku ? (
                    <>
                      {' '}(sản phẩm <strong>{selectedReceiptItem.product_name}</strong> · <code>{selectedReceiptItem.sku}</code>)
                    </>
                  ) : null}
                </>
              ) : (
                <>
                  dòng phiếu nhập <code>{receiptItemId}</code>
                </>
              )}{' '}
              và tự động cập nhật tồn kho khả dụng.
            </p>
            <p className="inbound-confirm-dialog__note">
              Nếu bất kỳ Serial hoặc IMEI nào đã tồn tại trong hệ thống, toàn bộ lô sẽ được hoàn tác nguyên vẹn để tránh nhập trùng.
            </p>
            <div className="inbound-confirm-dialog__footer">
              <button
                type="button"
                className="inv-btn inv-btn--secondary"
                disabled={submitState === 'submitting'}
                onClick={() => setConfirmOpen(false)}
              >
                Quay lại kiểm tra
              </button>
              <button
                type="button"
                className="inv-btn inv-btn--primary"
                disabled={submitState === 'submitting'}
                onClick={submitBatch}
              >
                {submitState === 'submitting' ? 'Đang xử lý…' : 'Đồng ý nhập kho'}
              </button>
            </div>
          </div>
        </div>
      )}
    </section>
  )
}
