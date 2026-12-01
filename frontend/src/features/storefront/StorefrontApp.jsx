import { useEffect, useRef, useState } from 'react'
import axios from 'axios'
import { createEmployeeOidc } from '../../app/employeeOidc.js'
import { createEmployeeRequestScope } from '../../app/employeeRequestScope.js'
import ModalOverlay from '../../shared/components/ModalOverlay.jsx'
import SpecSummaryContent from '../../shared/components/SpecSummaryContent.jsx'
import './storefront.css'

const env = import.meta.env
const root = '/v1/storefront'
const client = axios.create({ baseURL: env.VITE_API_BASE_URL ?? '/api', timeout: 8000 })
const money = new Intl.NumberFormat('vi-VN', { style: 'currency', currency: 'VND' })
const labels = {
  RESERVED: 'Đang giữ hàng', PAID: 'Đã thanh toán', CANCELLED: 'Đã hủy', CAPTURED: 'Đã nhận thanh toán',
  UNPAID: 'Chưa thanh toán', PENDING: 'Chờ xác nhận', FAILED: 'Thất bại', NOT_SCHEDULED: 'Chưa xếp lịch',
  PLANNED: 'Đã lên lịch', ASSIGNED: 'Đã phân công', IN_TRANSIT: 'Đang giao', DELIVERED: 'Đã giao',
}

function api(path, session, options) {
  return client.request({
    ...options,
    url: root + path,
    headers: session ? { ...options?.headers, Authorization: 'Bearer ' + session.accessToken } : options?.headers,
  }).then(({ data }) => data)
}

const CART_KEY = 'sasms.storefront.public-cart'
function readPublicCart() {
  try {
    const entries = JSON.parse(window.sessionStorage.getItem(CART_KEY))
    if (!Array.isArray(entries) || entries.length > 4) return []
    const valid = entries.filter(({ sku, name, quantity, price }) => typeof sku === 'string' && sku.length <= 64 &&
      typeof name === 'string' && Number.isInteger(quantity) && quantity > 0 && quantity <= 4 &&
      Number.isFinite(price) && price > 0)
    return valid.reduce((total, item) => total + item.quantity, 0) <= 4 ? valid : []
  } catch { return [] }
}

function errorLabel(error) {
  switch (error?.response?.status) {
    case 401: return 'Phiên đăng nhập đã hết hoặc tài khoản chưa được cấp quyền.'
    case 400: return 'Kiểm tra lại thông tin nhận hàng và số lượng thiết bị.'
    case 404: return 'Không tìm thấy nội dung bạn yêu cầu.'
    case 409: return 'Đơn đã thay đổi hoặc thiết bị hiện không đủ tồn. Hãy kiểm tra lại.'
    case 429: return 'Bạn đã đạt giới hạn giữ hàng hoặc gửi quá nhiều yêu cầu. Vui lòng thử lại sau.'
    default: return 'Chưa tải hoặc lưu được dữ liệu. Vui lòng thử lại.'
  }
}

function useLoad(path, session) {
  const [version, setVersion] = useState(0)
  const [result, setResult] = useState({})
  useEffect(() => {
    const controller = new AbortController()
    if (path) api(path, session, { signal: controller.signal }).then(
      (data) => { if (!controller.signal.aborted) setResult({ path, session, version, data }) },
      (error) => { if (!controller.signal.aborted) setResult({ path, session, version, error }) },
    )
    return () => controller.abort()
  }, [path, session, version])
  return { ...(result.path === path && result.session === session && result.version === version ? result : {}),
    retry: () => setVersion((value) => value + 1) }
}

function Remote({ load, children, empty }) {
  if (load.error) return <div className="shop-state"><p role="alert">{errorLabel(load.error)}</p>
    <button onClick={load.retry}>Thử lại</button></div>
  if (!load.data) return <p className="shop-state" role="status">Đang tải dữ liệu…</p>
  if (Array.isArray(load.data) && !load.data.length) return <p className="shop-state">{empty}</p>
  return children(load.data)
}

function ProductList({ go }) {
  const [query, setQuery] = useState('')
  const [filter, setFilter] = useState({ query: '', offset: 0 })
  const load = useLoad('/catalog?' + new URLSearchParams({ q: filter.query, offset: filter.offset }))
  return <section>
    <h1>Danh mục điện máy</h1>
    <form className="shop-search" onSubmit={(event) => { event.preventDefault(); setFilter({ query, offset: 0 }) }}>
      <label htmlFor="shop-query">Tìm tên sản phẩm hoặc SKU</label>
      <div><input id="shop-query" value={query} maxLength={80} onChange={(event) => setQuery(event.target.value)} />
        <button className="shop-primary">Tìm kiếm</button></div>
    </form>
    <Remote load={load} empty="Không tìm thấy sản phẩm phù hợp.">{(items) =>
      <ul className="shop-grid">{items.map((product) => <li key={product.sku} className="shop-card">
        <p className="shop-meta">{product.brand} · {product.category}</p>
        <h2>{product.name}</h2>
        <p>{product.sku}</p>
        <strong>{money.format(product.price)}</strong>
        <p>{product.available ? 'Có thể đặt hàng' : 'Tạm hết hàng'}</p>
        <button onClick={() => go('/shop/products/' + encodeURIComponent(product.sku))}>Xem chi tiết</button>
      </li>)}</ul>
    }</Remote>
    <div className="shop-actions">
      {filter.offset > 0 && <button onClick={() => setFilter({ ...filter, offset: filter.offset - 24 })}>Trang trước</button>}
      {load.data?.length === 24 && <button onClick={() => setFilter({ ...filter, offset: filter.offset + 24 })}>Trang tiếp</button>}
    </div>
  </section>
}

function ProductDetail({ sku, add, go }) {
  const load = useLoad('/catalog/' + sku)
  const [showSummary, setShowSummary] = useState(false)
  const summary = useLoad(showSummary ? '/catalog/' + sku + '/summary' : null)
  const [added, setAdded] = useState('')
  return <Remote load={load}>{(product) => <article className="shop-card shop-detail">
    <p className="shop-meta">{product.brand} · {product.category} · {product.sku}</p>
    <h1>{product.name}</h1>
    <p>{product.description}</p>
    <strong>{money.format(product.price)}</strong>
    <p>Bảo hành {product.warrantyMonths} tháng</p>
    <dl>{Object.entries(summary.data?.specifications ?? product.specifications).map(([key, value]) => <div key={key}>
      <dt>{{ screen_size: 'Kích thước màn hình', resolution: 'Độ phân giải', power: 'Công suất' }[key]}</dt>
      <dd>{value}</dd></div>)}</dl>
    {Object.keys(product.specifications).length === 0 && <p>Chưa có thông số công khai.</p>}
    {showSummary ? <Remote load={summary}>{(result) => <SpecSummaryContent data={result} />}</Remote> :
      <button type="button" onClick={() => setShowSummary(true)}>Xem tóm tắt thông số</button>}
    <div className="shop-actions">
      <button className="shop-primary" disabled={!product.available}
        onClick={() => setAdded(add(product) ? 'Đã thêm vào giỏ hàng.' : 'Giỏ hàng đã có tối đa 4 thiết bị.')}>
        {product.available ? 'Thêm vào giỏ' : 'Tạm hết hàng'}</button>
      <button onClick={() => go('/shop/cart')}>Xem giỏ</button>
    </div>
    {added && <p role="status">{added}</p>}
  </article>}</Remote>
}

function Checkout({ cart, session, completed }) {
  const [busy, setBusy] = useState(false)
  const [error, setError] = useState('')
  const submitted = useRef(null)
  const pending = useRef(false)
  const lifetime = useRef(null)
  useEffect(() => {
    const controller = new AbortController()
    lifetime.current = controller
    return () => controller.abort()
  }, [])
  async function submit(event) {
    event.preventDefault()
    if (pending.current) return
    const data = Object.fromEntries(new FormData(event.currentTarget))
    data.items = cart.map(({ sku, quantity }) => ({ sku, quantity }))
    const payload = JSON.stringify(data)
    if (submitted.current?.payload !== payload) submitted.current = { payload, key: crypto.randomUUID() }
    const { signal } = lifetime.current
    pending.current = true
    setBusy(true)
    setError('')
    try {
      const detail = await api('/orders', session, { method: 'POST', data, signal,
        headers: { 'Idempotency-Key': submitted.current.key } })
      if (!signal.aborted) completed(detail.order.id)
    } catch (error) { if (!signal.aborted) setError(errorLabel(error)) }
    finally { pending.current = false; if (!signal.aborted) setBusy(false) }
  }
  return <form className="shop-card shop-form" onSubmit={submit}>
    <h1>Thông tin nhận hàng</h1>
    <p>Thiết bị được giữ 30 phút khi đơn được xác nhận. Giá và tồn sẽ được kiểm tra lại.</p>
    <label>Tên người nhận<input name="recipient" required maxLength={100} autoComplete="shipping name" /></label>
    <label>Điện thoại<input name="phone" type="tel" required pattern="[+]?[0-9]{8,15}" autoComplete="shipping tel" /></label>
    <label>Địa chỉ giao hàng<textarea name="address" required minLength={5} maxLength={240}
      autoComplete="shipping street-address" /></label>
    {error && <p role="alert">{error}</p>}
    <button className="shop-primary" disabled={busy}>{busy ? 'Đang kiểm tra tồn…' : 'Xác nhận và giữ hàng'}</button>
  </form>
}

function Orders({ session, go }) {
  const [offset, setOffset] = useState(0)
  const load = useLoad('/orders?offset=' + offset, session)
  return <section>
    <h1>Đơn hàng của tôi</h1>
    <Remote load={load} empty="Bạn chưa đặt đơn hàng nào.">{(orders) =>
      <ul className="shop-orders">{orders.map((order) => <li className="shop-card" key={order.id}>
        <h2 className="shop-order-code">{order.code}</h2><p>{labels[order.status]} · {money.format(order.total)}</p>
        <button onClick={() => go('/shop/orders/' + order.id)}>Theo dõi đơn</button>
      </li>)}</ul>
    }</Remote>
    <div className="shop-actions">
      {offset > 0 && <button onClick={() => setOffset(offset - 24)}>Trang trước</button>}
      {load.data?.length === 24 && <button onClick={() => setOffset(offset + 24)}>Trang tiếp</button>}
    </div>
  </section>
}

function OrderDetail({ id, session }) {
  const path = '/orders/' + id
  const load = useLoad(path, session)
  const [method, setMethod] = useState('CARD')
  const [payment, setPayment] = useState()
  const [error, setError] = useState('')
  const [busy, setBusy] = useState(false)
  const [cancelTrigger, setCancelTrigger] = useState(null)
  async function action(actionPath, data) {
    setBusy(true)
    setError('')
    try {
      const response = await api(path + actionPath, session, { method: 'POST', data })
      setPayment(response || null)
      load.retry()
    } catch (error) { setError(errorLabel(error)) }
    finally { setBusy(false) }
  }
  return <section>
    <h1>Chi tiết đơn hàng</h1>
    {error && <p role="alert">{error}</p>}
    <Remote load={load}>{({ order, lines }) => <article className="shop-card shop-detail">
      <h2 className="shop-order-code">{order.code}</h2>
      <dl>
        <div><dt>Đơn hàng</dt><dd>{labels[order.status]}</dd></div>
        <div><dt>Thanh toán</dt><dd>{labels[order.paymentStatus]}</dd></div>
        <div><dt>Giao hàng</dt><dd>{labels[order.deliveryStatus]}</dd></div>
        {order.status === 'RESERVED' && <div><dt>Giữ hàng đến</dt><dd>{new Date(order.expiresAt).toLocaleString('vi-VN')}</dd></div>}
      </dl>
      <ul className="shop-lines">{lines.map((line) => <li key={line.sku}>{line.name} × {line.quantity}
        <strong>{money.format(line.unitPrice * line.quantity)}</strong></li>)}</ul>
      <p><strong>Tổng tiền {money.format(order.total)}</strong></p>
      {order.status === 'RESERVED' && <div className="shop-payment">
        <p>Thanh toán sandbox mô phỏng. Cập nhật đơn sau khi bộ mô phỏng gửi xác nhận.</p>
        {payment ? <p>Mã thanh toán <code>{payment.paymentId}</code></p> :
          <label>Phương thức <select value={method} onChange={(event) => setMethod(event.target.value)}>
            <option value="CARD">Thẻ mô phỏng</option><option value="BANK_TRANSFER">Chuyển khoản mô phỏng</option>
          </select></label>}
        <div className="shop-actions">
          {!payment && <button className="shop-primary" disabled={busy} onClick={() => action('/payments', { method })}>
            Tạo thanh toán sandbox</button>}
          <button disabled={busy} onClick={(event) => setCancelTrigger(event.currentTarget)}>Hủy đơn</button>
        </div>
      </div>}
      <button disabled={busy} onClick={load.retry}>Cập nhật trạng thái</button>
    </article>}</Remote>
    {cancelTrigger && <ModalOverlay className="shop-dialog" label="Xác nhận hủy đơn"
      returnFocus={cancelTrigger} onClose={() => setCancelTrigger(null)}>
      <section className="shop-card">
        <h2>Hủy đơn và giải phóng thiết bị đang giữ?</h2>
        <div className="shop-actions">
          <button data-initial-focus onClick={() => setCancelTrigger(null)}>Giữ đơn</button>
          <button onClick={() => { setCancelTrigger(null); action('/cancel') }}>Xác nhận hủy</button>
        </div>
      </section>
    </ModalOverlay>}
  </section>
}

export default function StorefrontApp() {
  const [path, setPath] = useState(window.location.pathname)
  const [cart, setCart] = useState(readPublicCart)
  const [session, setSession] = useState(null)
  const [message, setMessage] = useState('')
  const [ready, setReady] = useState(false)
  const [authBusy, setAuthBusy] = useState(false)
  const [idpDenied, setIdpDenied] = useState(false)
  const oidc = useRef()
  const requestScope = useRef()
  const initial = useRef()
  function go(next) {
    window.history.pushState(null, '', next)
    setPath(next)
    requestAnimationFrame(() => document.querySelector('#shop-main')?.focus())
  }
  useEffect(() => {
    function pop() { setPath(window.location.pathname) }
    window.addEventListener('popstate', pop)
    return () => window.removeEventListener('popstate', pop)
  }, [])
  useEffect(() => {
    try {
      if (!cart.length) window.sessionStorage.removeItem(CART_KEY)
      else window.sessionStorage.setItem(CART_KEY, JSON.stringify(cart.map(({ sku, name, price, quantity }) =>
        ({ sku, name, price, quantity }))))
    } catch { /* public cart remains available in memory */ }
  }, [cart])
  useEffect(() => {
    const scope = createEmployeeRequestScope(client, window.location.origin)
    const controller = new AbortController()
    requestScope.current = scope
    try {
      if (!oidc.current) {
        oidc.current = createEmployeeOidc({
          domain: 'customer', mode: env.MODE, issuer: env.VITE_CUSTOMER_OIDC_ISSUER, clientId: env.VITE_CUSTOMER_OIDC_CLIENT_ID,
          redirectUri: env.VITE_CUSTOMER_OIDC_REDIRECT_URI, logoutUri: env.VITE_CUSTOMER_OIDC_LOGOUT_URI,
        })
        initial.current = oidc.current.takeCallback()
        if (initial.current) setPath('/shop')
      }
      setReady(true)
      if (initial.current) {
        setAuthBusy(true)
        queueMicrotask(async () => {
          if (controller.signal.aborted) return
          try {
            const tokens = await oidc.current.complete(initial.current, controller.signal)
            controller.signal.throwIfAborted()
            scope.setToken(tokens.accessToken)
            const profile = await api('/session', tokens, { signal: controller.signal })
            controller.signal.throwIfAborted()
            setSession({ ...tokens, ...profile })
            go('/shop/account')
          } catch (error) {
            if (!controller.signal.aborted) {
              scope.clear()
              setIdpDenied([401,403].includes(error?.response?.status))
              setMessage(error?.response ? errorLabel(error) : 'Không xác minh được phiên đăng nhập khách hàng.')
              go('/shop/account')
            }
          } finally {
            if (!controller.signal.aborted) { initial.current = null; setAuthBusy(false) }
          }
        })
      }
    } catch {
      window.history.replaceState(null, '', '/shop')
      setPath('/shop/account')
      setMessage('Không xác minh được callback hoặc cấu hình đăng nhập khách hàng.')
    }
    return () => { controller.abort(); scope.dispose() }
  }, [])
  useEffect(() => {
    if (!session) return
    function expire() {
      requestScope.current.clear()
      setSession(null)
      setCart([])
      setMessage('Phiên đã hết hạn. Vui lòng đăng nhập lại.')
      go('/shop/account')
    }
    function check() { if (Date.now() >= session.expiresAt) expire() }
    const timer = setTimeout(expire, Math.max(0, session.expiresAt - Date.now()))
    window.addEventListener('focus', check)
    return () => { window.removeEventListener('focus', check); clearTimeout(timer) }
  }, [session])

  async function signIn() {
    setAuthBusy(true)
    setMessage('')
    try { await oidc.current.begin() }
    catch { setAuthBusy(false); setMessage('Không mở được hệ thống định danh khách hàng.') }
  }
  function logout() {
    requestScope.current.clear()
    setCart([])
    setSession(null)
    setMessage('')
    setIdpDenied(false)
    go('/shop/account')
    try { window.sessionStorage.removeItem(CART_KEY) } catch { /* cart is already cleared in memory */ }
    oidc.current?.end()
  }
  function add(product) {
    if (cart.reduce((sum, item) => sum + item.quantity, 0) >= 4) return false
    setCart((items) => items.some((item) => item.sku === product.sku) ?
      items.map((item) => item.sku === product.sku ? { ...item, quantity: item.quantity + 1 } : item) :
      [...items, { ...product, quantity: 1 }])
    return true
  }

  const account = <section className="shop-card shop-form"><h1>Tài khoản</h1>
    {message && <p role="alert">{message}</p>}
    {session ? <><p>{session.displayName}</p><button onClick={logout}>Đăng xuất</button></> :
      idpDenied ? <button className="shop-primary" onClick={logout}>Đăng xuất để đổi tài khoản</button> :
      <button className="shop-primary" disabled={!ready || authBusy} onClick={signIn}>
        {authBusy ? 'Đang xác minh phiên…' : 'Đăng nhập khách hàng'}</button>}
  </section>
  const product = /^\/shop\/products\/([^/]+)$/.exec(path)
  const order = /^\/shop\/orders\/([0-9a-f-]{36})$/i.exec(path)
  return <div className="shop">
    <a className="shop-skip" href="#shop-main">Đến nội dung</a>
    <header className="shop-header"><div className="shop-inner">
      <button className="shop-brand" onClick={() => go('/shop')}>Vendora</button>
      <nav aria-label="Cửa hàng">{[
        ['/shop/catalog', 'Sản phẩm'], ['/shop/cart', 'Giỏ hàng (' + cart.reduce((sum, item) => sum + item.quantity, 0) + ')'],
        ['/shop/orders', 'Đơn của tôi'], ['/shop/account', 'Tài khoản'],
      ].map(([route, label]) => <button key={route} aria-current={path === route ? 'page' : undefined}
        onClick={() => go(route)}>{label}</button>)}</nav>
    </div></header>
    <main className="shop-inner shop-main" id="shop-main" tabIndex={-1}>
      {path === '/shop' ? <section className="shop-hero">
        <h1>Điện máy cho ngôi nhà của bạn</h1>
        <p>Tìm thiết bị, đặt hàng và theo dõi lịch giao từ tài khoản Vendora.</p>
        <button className="shop-primary" onClick={() => go('/shop/catalog')}>Khám phá sản phẩm</button>
      </section> : path === '/shop/catalog' ? <ProductList go={go} /> :
        product ? <ProductDetail key={product[1]} sku={product[1]} add={add} go={go} /> :
        path === '/shop/cart' ? <section className="shop-card shop-detail"><h1>Giỏ hàng</h1>
          {cart.length ? <>
            <ul className="shop-lines">{cart.map((item) => <li key={item.sku}>
              <span>{item.name} × {item.quantity}</span><strong>{money.format(item.price * item.quantity)}</strong>
              <button aria-label={'Xóa ' + item.name} onClick={() => setCart(cart.filter((line) => line.sku !== item.sku))}>Xóa</button>
            </li>)}</ul>
            <p>Giỏ hàng chưa giữ thiết bị.</p>
            <button className="shop-primary" onClick={() => go('/shop/checkout')}>Tiếp tục đặt hàng</button>
          </> : <p>Giỏ hàng chưa có sản phẩm.</p>}
        </section> : path === '/shop/checkout' ? (session ? (cart.length ?
          <Checkout session={session} cart={cart} completed={(id) => { setCart([]); go('/shop/orders/' + id) }} />
          : <p>Giỏ hàng chưa có sản phẩm.</p>) : account) :
          path === '/shop/orders' ? (session ? <Orders session={session} go={go} /> : account) :
            order ? (session ? <OrderDetail key={order[1]} id={order[1]} session={session} /> : account) :
              path === '/shop/account' || authBusy ? account : <p>Không tìm thấy trang.</p>}
    </main>
  </div>
}
