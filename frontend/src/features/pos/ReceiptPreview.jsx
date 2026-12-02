import WarrantyQrCode from '../qr/WarrantyQrCode.jsx'
import { PrinterIcon, SasmsLogoMark } from '../../shared/components/Icons.jsx'

function shortIdentifier(value) {
  if (typeof value !== 'string' || value.length < 16) return value ?? '—'
  return `${value.slice(0, 8)}…${value.slice(-6)}`
}

function formatVnd(value) {
  if (!Number.isFinite(value)) return '—'
  return new Intl.NumberFormat('vi-VN', {
    style: 'currency',
    currency: 'VND',
    maximumFractionDigits: 0,
  }).format(value)
}

function resolveItemLabel(item, itemLookup) {
  const key = typeof item?.sku_id === 'string' ? item.sku_id.toLowerCase() : ''
  const matched = key && itemLookup ? itemLookup.get(key) : null
  const identifier = shortIdentifier(item?.sku_id || item?.product_id)
  return {
    name: item?.product_name || matched?.product_name || matched?.name || `Sản phẩm (${identifier})`,
    sku: item?.sku || matched?.sku || identifier,
  }
}

export default function ReceiptPreview({
  receipt,
  orderCode = null,
  invoiceNumber = null,
  paymentMethod = null,
  paidAt = null,
  itemLookup = null,
  showPrintButton = true,
  ariaLabel = 'Biên nhận bán hàng SASMS',
}) {
  if (!receipt) return null

  const effectivePaidAt = paidAt || receipt.paid_at
  const formattedTime = effectivePaidAt
    ? new Date(effectivePaidAt).toLocaleString('vi-VN', { timeZone: 'Asia/Ho_Chi_Minh' })
    : '—'
  const totalAmount = Number.isFinite(receipt.total_minor) ? receipt.total_minor : 0
  const resolvedInvoiceNumber = receipt.invoice_number || invoiceNumber

  return (
    <article className="receipt-preview" aria-label={ariaLabel}>
      <header className="receipt-preview__header">
        <div className="receipt-preview__brand">
          <SasmsLogoMark size={28} />
          <div>
            <strong>SASMS</strong>
            <span>BIÊN NHẬN BÁN HÀNG</span>
          </div>
        </div>
        <div className="receipt-preview__store-meta">
          {receipt.store_code && <span>Cửa hàng {receipt.store_code}</span>}
          <span>Đơn: {receipt.order_code || orderCode || shortIdentifier(receipt.order_id)}</span>
          {resolvedInvoiceNumber && <span>Số phiếu: {resolvedInvoiceNumber}</span>}
        </div>
      </header>

      <dl className="receipt-preview__meta">
        <div>
          <dt>Thời gian giao dịch</dt>
          <dd>{formattedTime}</dd>
        </div>
        {paymentMethod && (
          <div>
            <dt>Phương thức thanh toán</dt>
            <dd>{paymentMethod === 'CASH' ? 'Tiền mặt' : paymentMethod}</dd>
          </div>
        )}
        <div>
          <dt>Trạng thái đơn</dt>
          <dd>Đã thanh toán</dd>
        </div>
      </dl>

      {Array.isArray(receipt.items) && receipt.items.length > 0 && (
        <ul className="receipt-preview__items">
          {receipt.items.map((item, index) => {
            const label = resolveItemLabel(item, itemLookup)
            return (
              <li key={item.device_id || `${item.sku_id}-${index}`}>
                <div className="receipt-preview__item-info">
                  <strong>{label.name}</strong>
                  <span>SL: 1 · SKU: {label.sku} · Serial: {item.serial_masked || '****'}</span>
                </div>
                <strong className="tabular-nums">{formatVnd(item.price_minor)}</strong>
              </li>
            )
          })}
        </ul>
      )}

      <div className="receipt-preview__total-row">
        <span>Tổng thanh toán</span>
        <strong className="tabular-nums">{formatVnd(totalAmount)}</strong>
      </div>

      {receipt.lookup_qr_token && (
        <div className="receipt-preview__warranty-qr">
          <p className="receipt-preview__qr-label">MÃ QR TRA CỨU BẢO HÀNH</p>
          <WarrantyQrCode
            payload={receipt.lookup_qr_token}
            size={136}
            ariaLabel="Mã QR tra cứu bảo hành thiết bị"
          />
          <div className="receipt-preview__qr-code">{receipt.lookup_qr_token}</div>
          <small>Quét mã bằng camera hoặc trình tra cứu QR của cửa hàng để xem trạng thái thiết bị.</small>
        </div>
      )}

      <p className="receipt-preview__disclaimer">
        Đây là biên nhận POS trong ứng dụng; không thay thế hóa đơn điện tử đã phát hành theo quy định thuế.
      </p>

      {showPrintButton && (
        <div className="receipt-preview__actions">
          <button
            type="button"
            className="receipt-preview__print-btn"
            onClick={() => window.print()}
          >
            <PrinterIcon size={16} />
            <span>In hóa đơn (khổ 80mm)</span>
          </button>
        </div>
      )}
    </article>
  )
}
