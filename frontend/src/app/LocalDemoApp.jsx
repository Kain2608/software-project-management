import { useEffect, useRef, useState } from 'react'
import App from './App.jsx'
import { rejectUrlSuppliedCredentials } from './authContext.js'
import {
  AlertCircleIcon,
  CheckCircleIcon,
  EyeIcon,
  EyeOffIcon,
  LockIcon,
  SasmsLogoMark,
  ShieldCheckIcon,
  UserIcon,
} from '../shared/components/Icons.jsx'
import { RetailLoginIllustration } from '../shared/components/ProductArtwork.jsx'
import './localDemo.css'

export default function LocalDemoApp() {
  const [username, setUsername] = useState('cashier.demo')
  const [password, setPassword] = useState('')
  const [showPassword, setShowPassword] = useState(false)
  const [session, setSession] = useState(null)
  const [busy, setBusy] = useState(false)
  const [message, setMessage] = useState('')
  const epoch = useRef(0)
  const invalidUrl =
    rejectUrlSuppliedCredentials(window.location.search).rejected ||
    rejectUrlSuppliedCredentials(window.location.hash.replace(/^#/, '')).rejected

  function logout(nextMessage = '') {
    epoch.current += 1
    setSession(null)
    setPassword('')
    setShowPassword(false)
    setMessage(nextMessage)
    setBusy(false)
  }

  useEffect(() => {
    if (!session) return undefined
    const timer = window.setTimeout(
      () => logout('Phiên làm việc đã hết hạn. Vui lòng đăng nhập lại.'),
      Math.max(0, session.expiresAt - Date.now()),
    )
    return () => window.clearTimeout(timer)
  }, [session])

  async function login(event) {
    event.preventDefault()
    if (busy || invalidUrl) return
    const attempt = ++epoch.current
    setBusy(true)
    setMessage('')
    try {
      const response = await fetch('/api/v1/auth/login', {
        method: 'POST',
        headers: { 'Content-Type': 'application/json' },
        body: JSON.stringify({ username, password }),
        cache: 'no-store',
      })
      if (!response.ok) {
        throw new Error(
          response.status === 401
            ? 'Tài khoản hoặc mật khẩu chưa chính xác.'
            : response.status === 429
              ? 'Bạn đã thử đăng nhập quá nhiều lần. Vui lòng đợi một phút rồi thử lại.'
              : `Không thể đăng nhập vào lúc này (HTTP ${response.status}).`,
        )
      }
      const data = await response.json()
      if (typeof data.accessToken !== 'string' || !Number.isFinite(data.expiresIn)) {
        throw new Error('Phiên đăng nhập trả về không hợp lệ.')
      }
      const verified = await fetch('/api/v1/auth/me', {
        headers: { Authorization: `Bearer ${data.accessToken}` },
        cache: 'no-store',
      })
      if (!verified.ok) {
        throw new Error(`Hệ thống chưa xác minh được phiên làm việc (HTTP ${verified.status}).`)
      }
      const me = await verified.json()
      if (data.actorId !== me.actorId || !me.storeId || !me.warehouseId) {
        throw new Error('Phạm vi cửa hàng hoặc kho của tài khoản chưa hợp lệ.')
      }
      if (attempt === epoch.current) {
        setSession({
          ...me,
          accessToken: data.accessToken,
          expiresAt: Date.now() + Math.max(0, data.expiresIn - 5) * 1000,
        })
      }
    } catch (error) {
      if (attempt === epoch.current) {
        setMessage(error?.message || 'Không thể kết nối máy chủ xác thực.')
      }
    } finally {
      if (attempt === epoch.current) {
        setPassword('')
        setBusy(false)
      }
    }
  }

  async function verifyStock() {
    const current = epoch.current
    try {
      const result = await fetch(
        `/api/v1/inventory/stock?warehouse_id=${encodeURIComponent(session.warehouseId)}`,
        {
          headers: { Authorization: `Bearer ${session.accessToken}` },
          cache: 'no-store',
        },
      )
      if (current !== epoch.current) return
      if (result.status === 401) {
        logout('Phiên làm việc không còn hợp lệ. Vui lòng đăng nhập lại.')
      } else {
        setMessage(`Kết nối dữ liệu tồn kho phản hồi HTTP ${result.status}.`)
      }
    } catch {
      if (current === epoch.current) {
        setMessage('Không thể kết nối dịch vụ tồn kho.')
      }
    }
  }

  if (!session || invalidUrl) {
    return (
      <main className="login-page">
        <section className="login-hero" aria-labelledby="login-hero-title">
          <div className="login-hero__top">
            <div className="login-brand">
              <SasmsLogoMark size={36} />
              <div className="login-brand__text">
                <strong>SASMS</strong>
                <span>Smart Electronic Supermarket</span>
              </div>
            </div>
            <span className="login-hero__env-pill">Hệ thống nội bộ cửa hàng</span>
          </div>

          <div className="login-hero__content">
            <p className="login-hero__kicker">QUẢN LÝ SIÊU THỊ ĐIỆN MÁY</p>
            <h1 id="login-hero-title">
              Bán hàng tại quầy và kiểm soát Serial tập trung.
            </h1>
            <p className="login-hero__lead">
              Đồng bộ POS theo từng thiết bị, hóa đơn QR bảo hành và báo cáo vận hành cửa hàng.
            </p>

            <ul className="login-hero__highlights">
              <li>
                <CheckCircleIcon size={16} />
                <span>Gán Serial và giữ hàng nguyên tử tại quầy</span>
              </li>
              <li>
                <CheckCircleIcon size={16} />
                <span>Biên nhận 80mm tích hợp QR bảo hành</span>
              </li>
              <li>
                <CheckCircleIcon size={16} />
                <span>Phân quyền rõ giữa Thu ngân và Quản lý</span>
              </li>
            </ul>
          </div>

          <div className="login-hero__visual">
            <RetailLoginIllustration />
          </div>

          <footer className="login-hero__footer">
            <ShieldCheckIcon size={15} />
            <span>Môi trường trình diễn nội bộ · Không sử dụng dữ liệu khách hàng thật</span>
          </footer>
        </section>

        <section className="login-panel" aria-labelledby="login-form-title">
          <form className="login-card" onSubmit={login} noValidate={false}>
            <div className="login-card__header">
              <div className="login-card__env-tag" role="note">
                <span className="login-card__env-dot" aria-hidden="true" />
                Môi trường trình diễn nội bộ
              </div>
              <h2 id="login-form-title">Đăng nhập hệ thống</h2>
              <p>Chọn vai trò nhân sự và nhập mật khẩu để bắt đầu ca làm việc.</p>
            </div>

            <div className="login-field">
              <label htmlFor="demo-user">Tài khoản nhân viên</label>
              <div className="login-input-wrap">
                <span className="login-input-icon" aria-hidden="true">
                  <UserIcon size={17} />
                </span>
                <select
                  id="demo-user"
                  name="username"
                  autoComplete="username"
                  value={username}
                  onChange={(e) => setUsername(e.target.value)}
                  disabled={busy || invalidUrl}
                >
                  <option value="cashier.demo">cashier.demo — Thu ngân</option>
                  <option value="manager.demo">manager.demo — Quản lý</option>
                  <option value="warehouse.demo">warehouse.demo — Nhân viên kho</option>
                  <option value="catalog.demo">catalog.demo — Quản trị danh mục</option>
                  <option value="dispatcher.demo">dispatcher.demo — Điều phối</option>
                  <option value="technician.demo">technician.demo — Kỹ thuật viên</option>
                  <option value="cskh.demo">cskh.demo — Chăm sóc khách hàng</option>
                </select>
              </div>
            </div>

            <div className="login-field">
              <label htmlFor="demo-password">Mật khẩu</label>
              <div className="login-input-wrap login-input-wrap--password">
                <span className="login-input-icon" aria-hidden="true">
                  <LockIcon size={17} />
                </span>
                <input
                  id="demo-password"
                  name="password"
                  type={showPassword ? 'text' : 'password'}
                  autoComplete="current-password"
                  placeholder="Nhập mật khẩu tài khoản"
                  value={password}
                  onChange={(e) => setPassword(e.target.value)}
                  required
                  maxLength={72}
                  disabled={busy || invalidUrl}
                />
                <button
                  type="button"
                  className="login-password-toggle"
                  onClick={() => setShowPassword((prev) => !prev)}
                  aria-label={showPassword ? 'Ẩn mật khẩu' : 'Hiện mật khẩu'}
                  aria-pressed={showPassword}
                  disabled={busy || invalidUrl}
                >
                  {showPassword ? <EyeOffIcon size={17} /> : <EyeIcon size={17} />}
                </button>
              </div>
            </div>

            {(invalidUrl || message) && (
              <div className="login-alert" role="alert">
                <AlertCircleIcon size={17} />
                <span>
                  {invalidUrl
                    ? 'Liên kết truy cập chứa tham số xác thực không hợp lệ. Vui lòng mở lại trang gốc.'
                    : message}
                </span>
              </div>
            )}

            <button type="submit" className="login-submit" disabled={busy || invalidUrl}>
              {busy ? (
                <>
                  <span className="login-spinner" aria-hidden="true" />
                  <span>Đang xác thực…</span>
                </>
              ) : (
                <span>Đăng nhập vào hệ thống</span>
              )}
            </button>

            <div className="login-card__footer">
              <ShieldCheckIcon size={15} />
              <p>
                Phiên làm việc được xác thực trực tiếp với máy chủ cửa hàng và chỉ lưu tạm trong bộ nhớ cho tới khi bạn đăng xuất.
              </p>
            </div>
          </form>
        </section>
      </main>
    )
  }

  return (
    <App
      key={session.actorId}
      authSession={session}
      account={session}
      onLogout={() => logout()}
      onVerifyStock={session.role === 'CATALOG_MANAGER' ? undefined : verifyStock}
      diagnosticMessage={message}
      isDemoEnvironment
    />
  )
}
