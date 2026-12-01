import { useEffect, useRef, useState } from 'react'
import { httpClient } from '../../shared/api/httpClient.js'
import ModalOverlay from '../../shared/components/ModalOverlay.jsx'
import './returns.css'

const root = '/v1/returns'
const money = new Intl.NumberFormat('vi-VN', { style: 'currency', currency: 'VND' })
const labels = {
  REQUESTED: 'Chờ phê duyệt', APPROVED: 'Đã duyệt', REJECTED: 'Từ chối',
  INSPECTED: 'Đã kiểm tra', INSPECTION_REJECTED: 'Kiểm tra không đạt',
  REFUND_PENDING: 'Đang chờ kết quả hoàn tiền', REFUND_FAILED: 'Hoàn tiền thất bại', COMPLETED: 'Hoàn thành',
  RETURN_INSPECTION: 'Khu kiểm tra hàng trả', SOLD: 'Đã bán',
  PENDING: 'Chờ xác nhận', FAILED: 'Thất bại', CONFIRMED: 'Đã xác nhận mô phỏng',
  REFUND: 'Hoàn tiền', EXCHANGE: 'Đổi thiết bị',
}
const eligibilityLabels = {
  HANDOVER_UNVERIFIED: 'Chưa xác minh được bàn giao hoặc hoàn tất lắp đặt.',
  RET07_WINDOW: 'Thiết bị ngoài thời hạn RET-07.',
  DEVICE_NOT_ELIGIBLE: 'Thiết bị chưa đủ điều kiện.',
  NOT_PAID_OR_IDENTIFIER_NOT_IN_ORDER: 'Đơn chưa thanh toán hoặc mã thiết bị không thuộc đơn.',
  RETURN_EXISTS: 'Thiết bị đã có hồ sơ đổi trả.',
}
const actionLabels = { decision: 'Ghi quyết định', inspection: 'Ghi kiểm tra', exchange: 'Đổi thiết bị', refunds: 'Khởi tạo hoàn tiền sandbox' }
const events = {
  requested: 'Tiếp nhận hồ sơ', approved: 'Duyệt', rejected: 'Từ chối', inspected: 'Kiểm tra thiết bị',
  exchanged: 'Đã cấp thiết bị thay', refund_pending: 'Tạo khoản hoàn PENDING', refund_failed: 'Khoản hoàn thất bại',
  refund_confirmed: 'Xác nhận hoàn tiền mô phỏng',
}

function request(path, accessToken, options = {}) {
  return httpClient.request({ ...options, url: root + path,
    headers: { ...options.headers, Authorization: 'Bearer ' + accessToken },
  }).then(({ data }) => data)
}
function errorText(error) {
  switch (error?.response?.status) {
    case 400: return 'Kiểm tra lại thông tin nhập.'
    case 401:
    case 403: return 'Phiên hoặc quyền hiện tại không cho phép thao tác này.'
    case 404: return 'Không tìm thấy hồ sơ hoặc đơn trong phạm vi được cấp.'
    case 409: return 'Hồ sơ đã thay đổi hoặc chưa thỏa điều kiện. Hãy tải lại và kiểm tra.'
    default: return 'Không thể xử lý yêu cầu. Vui lòng thử lại.'
  }
}

function Intake({ token, onDone }) {
  const [eligibility, setEligibility] = useState(null)
  const [pending, setPending] = useState(false)
  const [error, setError] = useState('')
  const key = useRef(null)
  async function submit(event) {
    event.preventDefault()
    if (pending) return
    const form = Object.fromEntries(new FormData(event.currentTarget))
    const { order, identifier, ...rest } = form
    const ready = eligibility?.version === order + '\n' + identifier && eligibility.result.eligible
    setError('')
    setPending(true)
    try {
      if (!ready) {
        const result = await request('/eligibility?' + new URLSearchParams({ order, identifier }), token)
        setEligibility({ ...result, version: order + '\n' + identifier })
      } else {
        const data = { orderId: eligibility.orderId, identifier, ...rest,
          technicalFault: rest.technicalFault === 'on', userDamage: rest.userDamage === 'on' }
        const payload = JSON.stringify(data)
        if (key.current?.payload !== payload) key.current = { payload, value: crypto.randomUUID() }
        const result = await request('', token, { method: 'POST', data, headers: { 'Idempotency-Key': key.current.value } })
        onDone(result.id)
      }
    } catch (error) { setError(errorText(error)) }
    finally { setPending(false) }
  }
  return <form onSubmit={submit} className="returns-form">
    <label>Mã đơn hoặc UUID <input name="order" required maxLength={100} onChange={() => setEligibility(null)} /></label>
    <label>Serial hoặc IMEI <input name="identifier" required maxLength={128} onChange={() => setEligibility(null)} /></label>
    {eligibility && <p role="status">{eligibility.result.eligible ?
      'Đủ điều kiện sơ bộ. Kỹ thuật viên cần xác minh lỗi sau khi duyệt.' :
      eligibilityLabels[eligibility.result.reason] ?? 'Thiết bị chưa đủ điều kiện.'}</p>}
    {eligibility?.result.eligible && <>
      <label>Phương án <select name="remedy"><option value="REFUND">Hoàn tiền</option><option value="EXCHANGE">Đổi thiết bị</option></select></label>
      <label>Lý do <textarea name="reason" required minLength={3} maxLength={240} /></label>
      <label>Tình trạng ban đầu <textarea name="condition" required minLength={3} maxLength={240} /></label>
      <label>Mã bằng chứng <input name="evidenceRef" required pattern="[A-Za-z0-9][A-Za-z0-9._\\-]{2,79}" /></label>
      <label className="returns-check"><input type="checkbox" name="technicalFault" required /> Có báo cáo lỗi kỹ thuật</label>
      <label className="returns-check"><input type="checkbox" name="userDamage" /> Có dấu hiệu hư do người dùng</label>
    </>}
    {error && <p role="alert">{error}</p>}
    <button className="returns-primary" disabled={pending}>{pending ? 'Đang xử lý…' :
      eligibility?.result.eligible ? 'Lưu hồ sơ' : 'Kiểm tra điều kiện'}</button>
  </form>
}

function ActionForm({ name, item, token, onDone, onClose }) {
  const [pending, setPending] = useState(false)
  const [error, setError] = useState('')
  const key = useRef(null)
  async function submit(event) {
    event.preventDefault()
    if (pending) return
    const form = Object.fromEntries(new FormData(event.currentTarget))
    const data = { revision: item.revision, ...form }
    if (name === 'decision') data.approve = form.approve === 'true'
    if (name === 'inspection') data.technicalFault = form.technicalFault === 'true'
    setPending(true)
    setError('')
    try {
      key.current ??= crypto.randomUUID()
      await request('/' + item.id + '/' + name, token, { method: 'POST', data,
        ...(name === 'refunds' && { headers: { 'Idempotency-Key': key.current } }) })
      onDone(item.id)
    } catch (error) { setError(errorText(error)) }
    finally { setPending(false) }
  }
  return <form onSubmit={submit} className="returns-form">
    {name === 'decision' && <label>Quyết định <select name="approve" defaultValue="true">
      <option value="true">Phê duyệt</option><option value="false">Từ chối</option>
    </select></label>}
    {name === 'inspection' && <>
      <label>Kết luận <select name="technicalFault" defaultValue="true">
        <option value="true">Lỗi kỹ thuật đủ điều kiện</option><option value="false">Không đủ điều kiện</option>
      </select></label>
      <label>Mã bằng chứng kiểm tra <input name="evidenceRef" required pattern="[A-Za-z0-9][A-Za-z0-9._\\-]{2,79}" /></label>
    </>}
    {['decision','inspection'].includes(name) && <label>Ghi chú <textarea name="note" required minLength={3} maxLength={240} /></label>}
    {name === 'exchange' && <label>Serial thay thế <input name="replacementSerial" required maxLength={128} /></label>}
    {name === 'refunds' && <p>Khoản hoàn mô phỏng {money.format(item.amount)} sẽ ở trạng thái PENDING cho đến khi có kết quả ký từ sandbox.</p>}
    {error && <p role="alert">{error}</p>}
    <div className="returns-actions">
      <button data-initial-focus type="button" onClick={onClose}>Quay lại</button>
      <button className="returns-primary" disabled={pending}>{pending ? 'Đang lưu…' : 'Xác nhận'}</button>
    </div>
  </form>
}

export default function ReturnsManagementPage({ accessToken, storeId, permissions }) {
  const [search, setSearch] = useState('')
  const [status, setStatus] = useState('')
  const [filter, setFilter] = useState({ q: '', status: '', offset: 0 })
  const [selected, setSelected] = useState('')
  const [dialog, setDialog] = useState(null)
  const [version, setVersion] = useState(0)
  const [list, setList] = useState({})
  const [detail, setDetail] = useState({})
  const token = accessToken
  useEffect(() => {
    const controller = new AbortController()
    request('?' + new URLSearchParams({ store: storeId, ...filter }), token, { signal: controller.signal }).then(
      (data) => { if (!controller.signal.aborted) setList({ version, filter, data }) },
      (error) => { if (!controller.signal.aborted) setList({ version, filter, error }) },
    )
    return () => controller.abort()
  }, [storeId, token, filter, version])
  useEffect(() => {
    if (!selected) return
    const controller = new AbortController()
    request('/' + selected, token, { signal: controller.signal }).then(
      (data) => { if (!controller.signal.aborted) setDetail({ version, selected, data }) },
      (error) => { if (!controller.signal.aborted) setDetail({ version, selected, error }) },
    )
    return () => controller.abort()
  }, [selected, token, version])
  const reload = () => setVersion((v) => v + 1)
  const done = (id) => { setDialog(null); setSelected(id); reload() }
  const show = (name, event) => setDialog({ name, trigger: event.currentTarget })
  const item = detail.version === version && detail.selected === selected ? detail.data?.item : null
  const readyList = list.version === version && list.filter === filter ? list : {}
  return <section className="returns-page" aria-label="Quản lý đổi trả">
    <div className="returns-card">
      <div className="returns-heading"><h2>Hồ sơ đổi trả</h2>
        {permissions.includes('returns.intake') && <button className="returns-primary" onClick={(e) => show('intake',e)}>Tiếp nhận yêu cầu</button>}
      </div>
      <form className="returns-actions" onSubmit={(event) => { event.preventDefault(); setFilter({ q: search, status, offset: 0 }) }}>
        <label>Tìm hồ sơ <input value={search} onChange={(e) => setSearch(e.target.value)} maxLength={100} /></label>
        <label>Trạng thái <select value={status} onChange={(e) => setStatus(e.target.value)}>
          <option value="">Tất cả</option>
          {Object.entries(labels).slice(0,8).map(([key,value]) => <option key={key} value={key}>{value}</option>)}
        </select></label>
        <button>Lọc</button>
      </form>
      {readyList.error ? <><p role="alert">{errorText(readyList.error)}</p><button onClick={reload}>Thử lại</button></> :
        !readyList.data ? <p role="status">Đang tải hồ sơ…</p> :
          !readyList.data.length ? <p>Chưa có hồ sơ phù hợp.</p> :
            <ul className="returns-list">{readyList.data.map((row) => <li key={row.id}>
              <button aria-current={row.id===selected ? 'true' : undefined} onClick={() => setSelected(row.id)}>
                {row.orderCode} · {row.serial}</button><span>{labels[row.status]}</span>
            </li>)}</ul>}
      <div className="returns-actions">
        {filter.offset > 0 && <button onClick={() => setFilter({ ...filter, offset: filter.offset-50 })}>Trang trước</button>}
        {readyList.data?.length === 50 && <button onClick={() => setFilter({ ...filter, offset: filter.offset+50 })}>Trang tiếp</button>}
      </div>
    </div>
    {selected && <article className="returns-card">
      {!item ? (detail.error && detail.selected === selected && detail.version === version ?
        <><p role="alert">{errorText(detail.error)}</p><button onClick={reload}>Thử lại</button></> :
        <p role="status">Đang tải chi tiết…</p>) : <>
        <h2>Chi tiết hồ sơ</h2>
        <p className="returns-code">{item.code}</p>
        <dl>{[
          ['Đơn gốc',item.orderCode],['Serial',item.serial],['Trạng thái',labels[item.status]],
          ['Thiết bị',labels[item.deviceStatus] ?? item.deviceStatus],['Phương án',labels[item.remedy]],
          ['Bằng chứng',item.evidenceRef],['Lý do',item.reason],['Quyết định',item.decisionReason],
          ['Serial thay thế',item.replacementSerial],['Số tiền đủ điều kiện',money.format(item.amount)],
        ].filter(([,value]) => value).map(([title,value]) => <div key={title}><dt>{title}</dt><dd>{value}</dd></div>)}</dl>
        {item.refund && <p className="returns-notice">Hoàn tiền sandbox · {labels[item.refund.status]} · {money.format(item.refund.amount)}<br />
          Mã khoản hoàn <code>{item.refund.id}</code>
          {item.refund.status==='PENDING' && <><br />Mã hồ sơ sandbox <code>{item.id}</code></>}</p>}
        <div className="returns-actions">
          {item.status==='REQUESTED' && item.canDecide && <button onClick={(e) => show('decision',e)}>Duyệt hoặc từ chối</button>}
          {item.status==='APPROVED' && item.canInspect && <button onClick={(e) => show('inspection',e)}>Ghi kiểm tra</button>}
          {item.status==='INSPECTED' && item.remedy==='EXCHANGE' && item.canExchange && <button onClick={(e) => show('exchange',e)}>Đổi thiết bị</button>}
          {['INSPECTED','REFUND_FAILED'].includes(item.status) && item.remedy==='REFUND' && item.canRefund &&
            <button onClick={(e) => show('refunds',e)}>Khởi tạo hoàn tiền sandbox</button>}
          <button onClick={reload}>Cập nhật hồ sơ</button>
        </div>
        <h3>Lịch sử xử lý</h3>
        <ol>{detail.data.history.map((event,index) => <li key={event.at + index}>
          {events[event.action.split('.').at(-1)] ?? event.action} · {event.actorName} · {new Date(event.at).toLocaleString('vi-VN')}
          {event.metadata?.note && <span> · {event.metadata.note}</span>}
        </li>)}</ol>
      </>}
    </article>}
    {dialog && <ModalOverlay className="returns-dialog" label={dialog.name==='intake' ? 'Tiếp nhận yêu cầu' : actionLabels[dialog.name]}
      onClose={() => setDialog(null)} returnFocus={dialog.trigger}>
      <div className="returns-page returns-card">
        <div className="returns-heading"><h2>{dialog.name==='intake' ? 'Tiếp nhận yêu cầu' : actionLabels[dialog.name]}</h2>
          <button type="button" onClick={() => setDialog(null)}>Đóng</button>
        </div>
        {dialog.name==='intake' ? <Intake token={token} onDone={done} /> :
          item && <ActionForm name={dialog.name} item={item} token={token} onClose={() => setDialog(null)} onDone={done} />}
      </div>
    </ModalOverlay>}
  </section>
}
