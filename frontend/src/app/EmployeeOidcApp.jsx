import { useEffect, useRef, useState } from 'react'
import App from './App.jsx'
import { createEmployeeOidc } from './employeeOidc.js'
import { createEmployeeRequestScope } from './employeeRequestScope.js'
import { httpClient } from '../shared/api/httpClient.js'
import { SasmsLogoMark, LockIcon } from '../shared/components/Icons.jsx'
import './localDemo.css'

const env = import.meta.env
const messages = {
  callback: 'Không thể xác minh phản hồi đăng nhập. Vui lòng thử lại.',
  denied: 'Tài khoản chưa có quyền truy cập SASMS hoặc đã bị vô hiệu hóa.',
  expiry: 'Phiên làm việc đã hết hạn. Vui lòng đăng nhập lại.',
  config: 'Kết nối định danh nhân viên chưa được cấu hình.',
}
const scopeKey = (scope) => JSON.stringify([scope.role, scope.storeId, scope.warehouseId])
const businessPermissions = new Set([
  'sales.checkout', 'sales.read', 'catalog.write', 'inventory.read', 'inventory.receive',
  'reports.read', 'logistics.manage', 'logistics.execute', 'warranty.manage',
])

export default function EmployeeOidcApp() {
  const oidc = useRef(null)
  const startup = useRef(null)
  const requestScope = useRef(null)
  const operation = useRef(null)
  const generation = useRef(0)
  const [session, setSession] = useState(null)
  const [selected, setSelected] = useState('')
  const [busy, setBusy] = useState(true)
  const [message, setMessage] = useState('')
  const [configured, setConfigured] = useState(false)

  function cancel() {
    generation.current += 1
    operation.current?.abort()
    requestScope.current?.clear()
    setSession(null)
    setSelected('')
    setBusy(false)
  }

  async function bootstrap(tokens, signal) {
    if (tokens.expiresAt <= Date.now()) throw new Error('Expired token')
    const scope = requestScope.current
    scope.setToken(tokens.accessToken)
    try {
      const { data } = await httpClient.get('/v1/auth/employee-session', {
        signal,
        headers: { Authorization: 'Bearer ' + tokens.accessToken },
      })
      if (!data?.actorId || typeof data.name !== 'string' || !Array.isArray(data.scopes) || !data.scopes.length ||
          data.scopes.some((item) => typeof item?.role !== 'string' || !Array.isArray(item.permissions))) {
        throw new Error('Employee session has no assignment')
      }
      signal.throwIfAborted()
      return { ...tokens, actorId: data.actorId, name: data.name, scopes: data.scopes }
    } catch (error) {
      if (!signal.aborted) scope.clear()
      throw error
    }
  }

  useEffect(() => {
    const scope = createEmployeeRequestScope(httpClient, window.location.origin)
    requestScope.current = scope
    const controller = new AbortController()
    operation.current = controller
    try {
      if (!oidc.current) {
        oidc.current = createEmployeeOidc({
          mode: env.MODE, issuer: env.VITE_EMPLOYEE_OIDC_ISSUER, clientId: env.VITE_EMPLOYEE_OIDC_CLIENT_ID,
          redirectUri: env.VITE_EMPLOYEE_OIDC_REDIRECT_URI, logoutUri: env.VITE_EMPLOYEE_OIDC_LOGOUT_URI,
          refresh: env.VITE_EMPLOYEE_OIDC_REFRESH === 'true',
        })
        try { startup.current = { callback: oidc.current.takeCallback() } }
        catch { startup.current = { rejected: true } }
      }
      setConfigured(true)
      const initial = startup.current
      if (initial?.rejected) {
        setMessage(messages.callback)
        setBusy(false)
      } else if (initial?.callback) {
        const run = async () => {
          if (controller.signal.aborted) return
          try {
            const tokens = await oidc.current.complete(initial.callback, controller.signal)
            controller.signal.throwIfAborted()
            setSession(await bootstrap(tokens, controller.signal))
          } catch (error) {
            if (!controller.signal.aborted) {
              const status = error?.response?.status
              if (env.MODE === 'employee-oidc-lab') {
                // Only the lab gets a status category. Never log protocol payloads or error objects.
                const code = typeof error?.code === 'string' && /^(OAUTH|ERR)_[A-Z0-9_]{1,60}$/.test(error.code)
                  ? error.code : 'UNSPECIFIED'
                console.warn('Employee OIDC lab callback: ' + code + '/' + (Number.isInteger(status) ? status : 0))
              }
              setMessage(status === 401 || status === 403 ? messages.denied : messages.callback)
            }
          } finally {
            if (!controller.signal.aborted) {
              startup.current = null
              setBusy(false)
            }
          }
        }
        // React StrictMode's probe cleanup runs before the deferred callback consumes the code.
        queueMicrotask(run)
      } else {
        setBusy(false)
      }
    } catch {
      // Strip untrusted callback data even when deployment config is missing.
      if (window.location.pathname === '/auth/employee/callback' || window.location.search || window.location.hash) {
        window.history.replaceState(null, '', '/')
      }
      setMessage(messages.config)
      setBusy(false)
    }
    return () => {
      controller.abort()
      operation.current?.abort()
      scope.dispose()
    }
  }, [])

  useEffect(() => {
    if (!session) return undefined
    const controller = new AbortController()
    let renewing = false
    const expires = () => {
      cancel()
      setMessage(messages.expiry)
    }
    const hardTimer = window.setTimeout(expires, Math.max(0, session.expiresAt - Date.now()))
    function checkExpiry() {
      if (Date.now() >= session.expiresAt) expires()
    }
    window.addEventListener('focus', checkExpiry)
    const renewTimer = session.refreshToken && session.expiresAt - Date.now() > 15_000
      ? window.setTimeout(async () => {
          if (renewing || controller.signal.aborted) return
          renewing = true
          const version = generation.current
          operation.current = controller
          try {
            const tokens = await oidc.current.refresh(session, controller.signal)
            controller.signal.throwIfAborted()
            const next = await bootstrap(tokens, controller.signal)
            if (version !== generation.current || controller.signal.aborted) return
            if (next.actorId !== session.actorId) throw new Error('Employee actor changed')
            setSession(next)
          } catch {
            if (!controller.signal.aborted && version === generation.current) expires()
          }
        }, Math.max(0, session.expiresAt - Date.now() - 10_000))
      : null
    return () => {
      controller.abort()
      window.clearTimeout(hardTimer)
      window.clearTimeout(renewTimer)
      window.removeEventListener('focus', checkExpiry)
    }
  }, [session])

  async function login() {
    if (busy || !configured) return
    const controller = new AbortController()
    operation.current = controller
    setBusy(true)
    setMessage('')
    try {
      await oidc.current.begin(controller.signal)
    } catch {
      if (!controller.signal.aborted) {
        setMessage('Không thể mở trang đăng nhập nhân viên.')
        setBusy(false)
      }
    }
  }

  function logout() {
    cancel()
    setMessage('Phiên làm việc đã đăng xuất.')
    oidc.current?.end()
  }

  const active = session?.scopes.find((scope) => scopeKey(scope) === selected) ??
    (session?.scopes.length === 1 ? session.scopes[0] : null)
  if (active?.permissions.some((permission) => businessPermissions.has(permission))) {
    return (
      <App
        key={scopeKey(active) + ':' + session.expiresAt}
        authSession={{ accessToken: session.accessToken, storeId: active.storeId, warehouseId: active.warehouseId }}
        account={{ name: session.name, ...active }}
        onLogout={logout}
        onChangeScope={session.scopes.length > 1 ? () => {
          requestScope.current.setToken(session.accessToken)
          setSelected('')
        } : undefined}
      />
    )
  }
  return (
    <main className="login-page">
      <section className="login-hero" aria-labelledby="employee-title">
        <div className="login-hero__top">
          <div className="login-brand"><SasmsLogoMark /><strong>SASMS</strong></div>
        </div>
        <div className="login-hero__content">
          <h1 id="employee-title">Hệ thống quản lý cửa hàng</h1>
        </div>
      </section>
      <section className="login-panel" aria-labelledby="employee-login" aria-busy={busy}>
        <div className="login-card">
          <div className="login-card__header">
            <h2 id="employee-login">{session ? 'Phiên nhân viên' : 'Đăng nhập nhân viên'}</h2>
          </div>
          {message && <p className="login-alert" role="alert">{message}</p>}
          {session ? (
            <>
              <p>{session.name}</p>
              {!active ? (
                <div className="login-field">
                  <label htmlFor="employee-scope">Phạm vi làm việc</label>
                  <select id="employee-scope" value={selected} onChange={(event) => setSelected(event.target.value)}>
                    <option value="" disabled>Chọn vai trò và phạm vi</option>
                    {session.scopes.map((scope) => (
                      <option key={scopeKey(scope)} value={scopeKey(scope)}>
                        {[scope.role, scope.storeCode, scope.warehouseCode].filter(Boolean).join(' · ')}
                      </option>
                    ))}
                  </select>
                </div>
              ) : <p role="status">Vai trò {active.role} chưa có màn hình nghiệp vụ trong ứng dụng này.</p>}
              {session.scopes.length > 1 && active && <button type="button" onClick={() => setSelected('')}>Đổi phạm vi</button>}
              <button className="login-submit" type="button" onClick={logout}>Đăng xuất</button>
            </>
          ) : message === messages.denied ? (
            <button className="login-submit" type="button" onClick={logout}>Đăng xuất để đổi tài khoản</button>
          ) : (
            <button className="login-submit" type="button" disabled={busy || !configured} onClick={login}>
              <LockIcon size={16} />
              <span>{busy ? 'Đang xác minh phiên…' : 'Đăng nhập qua hệ thống định danh'}</span>
            </button>
          )}
        </div>
      </section>
    </main>
  )
}
