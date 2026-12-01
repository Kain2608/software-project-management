import React from 'react'
import ReactDOM from 'react-dom/client'
import './shared/styles/tokens.css'
import EmployeeOidcApp from './app/EmployeeOidcApp.jsx'
import LocalDemoApp from './app/LocalDemoApp.jsx'
import './app/app.css'

const isStorefront = import.meta.env.VITE_STOREFRONT_ENABLED === 'true' && import.meta.env.MODE !== 'local-demo' &&
  /^\/shop(?:\/|$)/.test(window.location.pathname)
const RootApp = isStorefront ? React.lazy(() => import('./features/storefront/StorefrontApp.jsx')) :
  import.meta.env.MODE === 'local-demo' ? LocalDemoApp : EmployeeOidcApp

ReactDOM.createRoot(document.getElementById('root')).render(
  <React.StrictMode>
    <React.Suspense fallback={<main role="status">Đang tải…</main>}>
      <RootApp />
    </React.Suspense>
  </React.StrictMode>,
)
