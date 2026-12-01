const sources = {
  AI: 'Mô hình AI',
  CACHE: 'Kết quả AI đã lưu đệm',
  MOCK: 'Mô phỏng (MOCK)',
  RULE_FALLBACK: 'Quy tắc từ thông số gốc',
}

export default function SpecSummaryContent({ data }) {
  if (!data) return null
  return <div aria-live="polite">
    <p><strong>Nguồn:</strong> {sources[data.source] ?? 'Chưa xác định'}</p>
    {data.notice && <p>{data.notice}</p>}
    {data.highlights?.length > 0 && <ul>{data.highlights.map((line, i) => <li key={i}>{line}</li>)}</ul>}
    {data.target_audience && <p><strong>Phù hợp với:</strong> {data.target_audience}</p>}
    {data.specifications_fingerprint && <p><small>Phiên bản thông số <code>{data.specifications_fingerprint}</code></small></p>}
    {data.disclaimer && <p><small>{data.disclaimer}</small></p>}
  </div>
}
