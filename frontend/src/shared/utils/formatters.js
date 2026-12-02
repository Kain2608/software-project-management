const vndFormatter = new Intl.NumberFormat('vi-VN', {
  style: 'currency',
  currency: 'VND',
  maximumFractionDigits: 0,
})

const dateTimeFormatter = new Intl.DateTimeFormat('vi-VN', {
  dateStyle: 'short',
  timeStyle: 'short',
})

const dateFormatter = new Intl.DateTimeFormat('vi-VN', {
  dateStyle: 'short',
})

export function formatVnd(amount) {
  if (amount === null || amount === undefined || amount === '') return '—'
  const numeric = Number(amount)
  if (!Number.isFinite(numeric)) return String(amount)
  return vndFormatter.format(numeric)
}

export function formatDateTime(value) {
  if (!value) return '—'
  const date = new Date(value)
  if (Number.isNaN(date.getTime())) return String(value)
  return dateTimeFormatter.format(date)
}

export function formatDateOnly(value) {
  if (!value) return '—'
  const date = new Date(value)
  if (Number.isNaN(date.getTime())) return String(value)
  return dateFormatter.format(date)
}

export function formatChannelLabel(channel) {
  if (channel === 'ONLINE') return 'Trực tuyến'
  if (channel === 'POS') return 'Tại quầy'
  return channel || '—'
}

export function translateOrderStatus(status) {
  switch (status) {
    case 'DRAFT':
      return { label: 'Đơn nháp', tone: 'neutral' }
    case 'RESERVED':
      return { label: 'Đang giữ hàng', tone: 'warn' }
    case 'PAID':
      return { label: 'Đã thanh toán', tone: 'success' }
    case 'CANCELLED':
      return { label: 'Đã hủy', tone: 'danger' }
    default:
      return { label: status || '—', tone: 'neutral' }
  }
}

export function translateDeliveryStatus(status) {
  switch (status) {
    case 'PLANNED':
      return { label: 'Đã lên kế hoạch', tone: 'neutral' }
    case 'ASSIGNED':
      return { label: 'Đã phân công', tone: 'info' }
    case 'IN_TRANSIT':
      return { label: 'Đang giao lắp', tone: 'warn' }
    case 'DELIVERED':
      return { label: 'Hoàn tất giao lắp', tone: 'success' }
    case 'FAILED':
      return { label: 'Giao lắp thất bại', tone: 'danger' }
    case 'CANCELLED':
      return { label: 'Đã hủy', tone: 'neutral' }
    default:
      return { label: status || 'Chưa điều phối', tone: 'neutral' }
  }
}

export function translateSmsStatus(status) {
  switch (status) {
    case 'QUEUED':
      return { label: 'Đang chờ gửi', tone: 'warn' }
    case 'PROCESSING':
      return { label: 'Đang xử lý', tone: 'info' }
    case 'ACCEPTED':
      return { label: 'Nhà mạng tiếp nhận', tone: 'success' }
    case 'MOCK_ACCEPTED':
      return { label: 'Mô phỏng thành công', tone: 'info' }
    case 'FAILED':
      return { label: 'Gửi thất bại', tone: 'danger' }
    case 'UNKNOWN':
      return { label: 'Chờ đối soát', tone: 'warn' }
    default:
      return { label: status || '—', tone: 'neutral' }
  }
}
