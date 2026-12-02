export const SPEC_LABELS = Object.freeze({
  length_m: 'Chiều dài (m)',
  resolution: 'Độ phân giải',
  screen_inches: 'Kích thước màn hình (inch)',
  panel: 'Tấm nền',
  power_w: 'Công suất (W)',
  refresh_hz: 'Tần số quét (Hz)',
  connector: 'Cổng kết nối',
  standard: 'Chuẩn kết nối',
  capacity_btu: 'Công suất làm lạnh (BTU)',
  inverter: 'Công nghệ Inverter',
  color: 'Màu sắc',
  weight_kg: 'Khối lượng (kg)',
})

export function formatSpecificationLabel(key) {
  const normalized = String(key ?? '').trim()
  if (!normalized) return 'Thông số'
  return SPEC_LABELS[normalized] || normalized
}

export function formatSpecificationValue(value) {
  if (value === null || value === undefined) return '—'
  if (typeof value === 'boolean') return value ? 'Có' : 'Không'
  if (typeof value === 'number') return new Intl.NumberFormat('vi-VN').format(value)
  if (typeof value === 'object') return JSON.stringify(value)
  return String(value)
}

export function formatVnNumber(value) {
  if (value === null || value === undefined || value === '') return '—'
  const num = Number(value)
  if (!Number.isFinite(num)) return String(value)
  return new Intl.NumberFormat('vi-VN').format(num)
}
